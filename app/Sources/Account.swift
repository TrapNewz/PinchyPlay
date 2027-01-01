// The person's YouTube account. Signing in happens on Google's own page: PinchyPlay
// shows a code to type in there and never sees the password.

import Foundation
import Observation
import RustTubeCore
import Security
import SwiftUI

@MainActor @Observable
final class Account {
    static let shared = Account()

    enum State: Equatable {
        case signedOut
        case asking
        case code(SignInCode)
        case signedIn
        case failed(String)
    }

    private(set) var state: State
    var isSignedIn: Bool { state == .signedIn }
    /// Grows when an account comes or goes: the next one can be another.
    private(set) var round = 0

    /// Videos count for the recommendations and appear in the account's history,
    /// as in YouTube's own app.
    var keepsHistory: Bool {
        didSet { session.drawer.set(keepsHistory, "keepsHistory") }
    }

    /// The sign-in of the profile that is open. Whoever wants something from YouTube takes this one
    /// at once, before waiting for anything: the answer may come when another profile is open.
    @ObservationIgnored private(set) var session: Session
    /// One for each profile that was open, so that signing out also ends what still waits.
    @ObservationIgnored private var sessions: [String: Session]
    private var signingIn: Task<Void, Never>?

    private init() {
        let drawer = Profiles.shared.drawer
        let session = Session(drawer)
        self.session = session
        sessions = [drawer.id: session]
        keepsHistory = drawer.bool("keepsHistory", usual: true)
        state = session.isThere ? .signedIn : .signedOut
    }

    // MARK: Profiles

    /// Another profile with its own sign-in. The old session can still finish what it began.
    func open(_ drawer: Drawer) {
        signingIn?.cancel()
        session = session(of: drawer)
        keepsHistory = drawer.bool("keepsHistory", usual: true)
        round += 1
        state = session.isThere ? .signedIn : .signedOut
    }

    private func session(of drawer: Drawer) -> Session {
        if let old = sessions[drawer.id] { return old }
        let new = Session(drawer)
        sessions[drawer.id] = new
        return new
    }

    /// Whether a profile has an account, also one that isn't open.
    func isSignedIn(in profile: Profile) -> Bool {
        profile.id == session.drawer.id ? isSignedIn : session(of: Drawer(id: profile.id)).isThere
    }

    /// The profile is gone, and Google throws its key away.
    func remove(_ drawer: Drawer) {
        let old = session(of: drawer)
        old.revoke()
        old.forget()
    }

    // MARK: Signing in and out

    func signIn() {
        signingIn?.cancel()
        state = .asking
        signingIn = Task {
            do {
                try await askForCode()
            } catch is CancellationError {
                return
            } catch {
                if !Task.isCancelled { state = .failed(error.localizedDescription) }
            }
        }
    }

    func stopSigningIn() {
        signingIn?.cancel()
        if !isSignedIn { state = .signedOut }
    }

    private func askForCode() async throws {
        let youtube = YouTube.shared
        let session = session
        // Nobody signs in there.
        guard session.drawer.isKept else { throw Problem.signedOut }
        let page = try await youtube.send(Ask(ask: "television"))
        guard let address = Core.text(rt_script, page) else { throw Problem.unreadable }
        let script = try await youtube.send(Ask(ask: "script", url: address))
        guard let app: SignInApp = Core.value(rt_app, script) else { throw Problem.unreadable }
        let reply = try await youtube.signIn(Ask(ask: "code", app: app.id, device: UUID().uuidString))
        guard let code: SignInCode = Core.value(rt_code, reply) else { throw Problem.unreadable }
        state = .code(code)

        var wait = code.wait
        let end = Date(timeIntervalSinceNow: code.expires)
        while Date() < end {
            try await Task.sleep(for: .seconds(wait))
            // The phone is offline for a moment when the person switches to the browser and back.
            guard let reply = try? await youtube.signIn(Ask(ask: "key", app: app.id, secret: app.secret, code: code.device)),
                  let key: SignInKey = Core.value(rt_key, reply)
            else { continue }
            switch key.is {
            case .waiting: continue
            case .slower: wait += 5
            case .over, .gone: throw Problem.youtube("Google did not accept the code. Try again.")
            case .ready:
                guard let access = key.access, let refresh = key.refresh else { throw Problem.unreadable }
                // Another profile was opened just now, and this account isn't its.
                guard session === self.session else { throw CancellationError() }
                session.keep(Saved(app: app, refresh: refresh, access: access, until: Saved.end(of: key)))
                round += 1
                withAnimation(Motion.spatial) { state = .signedIn }
                return
            }
        }
        throw Problem.youtube("The code ran out. Try again for a new one.")
    }

    func signOut() {
        session.revoke()
        forget()
    }

    /// Everything of the account goes, whoever ended it.
    fileprivate func forget() {
        session.forget()
        HomeStore.forgetSaved()
        Places.shared.forgetAccount()
        Subscribed.shared.clear()
        Task { await Pictures.shared.forget() }
        round += 1
        withAnimation(Motion.spatial) { state = .signedOut }
    }

    // MARK: The key

    #if DEBUG
    /// For pictures of the pages that need an account. YouTube is never asked with it.
    func showDemo() {
        state = .signedIn
        round += 1
    }
    #endif

    /// YouTube refused a key that should still work, so another one is needed. A key of another
    /// profile gets none: what was asked with it must never be asked again with this account.
    func key(insteadOf old: String) async throws -> String {
        guard session.gave(old) else { throw Problem.signedOut }
        return try await session.key(insteadOf: old)
    }
}

/// What a sign-in is made of.
struct Saved: Codable {
    var app: SignInApp
    var refresh: String
    var access: String
    var until: Date

    static func end(of key: SignInKey) -> Date { Date(timeIntervalSinceNow: (key.seconds ?? 3600) - 120) }
}

/// The sign-in of one profile, for as long as something needs it.
@MainActor
final class Session {
    let drawer: Drawer
    private var saved: Saved?
    private var refreshing: Task<String, Error>?
    /// Every key somebody got from here, for telling whose an answer is.
    private var given: Set<String> = []
    /// Signed out or removed. A key that is still on its way must not bring it back.
    private var isOver = false

    init(_ drawer: Drawer) {
        self.drawer = drawer
        saved = Keychain.read(drawer).flatMap { try? JSONDecoder().decode(Saved.self, from: $0) }
    }

    var isThere: Bool { saved != nil }

    func gave(_ key: String?) -> Bool { key.map { given.contains($0) } ?? false }

    /// A key that works right now. It only lasts about an hour, so a new one is
    /// fetched when needed.
    func key() async throws -> String {
        guard let saved else { throw Problem.signedOut }
        if saved.until > Date() { return give(saved.access) }
        if let refreshing { return try await refreshing.value }
        let task = Task { give(try await refresh(saved)) }
        refreshing = task
        defer { if refreshing == task { refreshing = nil } }
        return try await task.value
    }

    func key(insteadOf old: String) async throws -> String {
        if saved?.access == old { saved?.until = .distantPast }
        return try await key()
    }

    private func give(_ key: String) -> String {
        given.insert(key)
        return key
    }

    private func refresh(_ old: Saved) async throws -> String {
        let ask = Ask(ask: "refresh", app: old.app.id, secret: old.app.secret, refresh: old.refresh)
        let reply = try await YouTube.shared.signIn(ask)
        // Signed out meanwhile, or in with another account
        guard !isOver, saved?.refresh == old.refresh else { throw Problem.signedOut }
        guard let key: SignInKey = Core.value(rt_key, reply) else { throw Problem.unreadable }
        guard key.is == .ready, let access = key.access else {
            // Google can also be out of order for a moment. That is no reason to sign out.
            guard key.is == .gone else { throw Problem.unreadable }
            if Account.shared.session === self { Account.shared.forget() } else { forget() }
            throw Problem.signedOut
        }
        keep(Saved(app: old.app, refresh: key.refresh ?? old.refresh, access: access, until: Saved.end(of: key)))
        return access
    }

    func keep(_ new: Saved) {
        guard drawer.isKept else { return }
        (saved, isOver) = (new, false)
        if let data = try? JSONEncoder().encode(new) { Keychain.write(data, drawer) }
    }

    /// Google then throws the key away as well.
    func revoke() {
        guard let refresh = saved?.refresh else { return }
        Task { _ = try? await YouTube.shared.signIn(Ask(ask: "revoke", refresh: refresh)) }
    }

    func forget() {
        refreshing?.cancel()
        (refreshing, saved, isOver) = (nil, nil, true)
        Keychain.delete(drawer)
    }
}

/// The key lies where iOS keeps passwords and never leaves this phone, not even
/// in a backup. Each profile has a place of its own.
enum Keychain {
    private static func place(_ name: String) -> [CFString: Any] {
        [kSecClass: kSecClassGenericPassword, kSecAttrService: "RustTube", kSecAttrAccount: name]
    }

    /// The first profile's is where the only account was before there were profiles.
    private static func name(_ drawer: Drawer) -> String { drawer.id == Profile.first ? "YouTube" : "YouTube.\(drawer.id)" }

    /// Some tools sign an app in a way that iOS keeps the keychain from it. Then the key
    /// lies in a file only this app can read, and not in backups either.
    private static func spare(_ drawer: Drawer) -> URL? { drawer.file("account") }

    static func read(_ name: String) -> Data? {
        var found: CFTypeRef?
        let query = place(name).merging([kSecReturnData: true]) { $1 }
        return SecItemCopyMatching(query as CFDictionary, &found) == errSecSuccess ? found as? Data : nil
    }

    static func read(_ drawer: Drawer) -> Data? {
        guard drawer.isKept else { return nil }
        return read(name(drawer)) ?? spare(drawer).flatMap { try? Data(contentsOf: $0) }
    }

    static func write(_ data: Data, _ name: String) -> Bool {
        // Changed in place and never deleted first: if something goes wrong, the old key is still there.
        let new: [CFString: Any] = [kSecValueData: data, kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]
        var status = SecItemUpdate(place(name) as CFDictionary, new as CFDictionary)
        if status == errSecItemNotFound { status = SecItemAdd(place(name).merging(new) { $1 } as CFDictionary, nil) }
        return status == errSecSuccess
    }

    static func write(_ data: Data, _ drawer: Drawer) {
        guard var spare = spare(drawer) else { return }
        if write(data, name(drawer)) {
            try? FileManager.default.removeItem(at: spare)
            return
        }
        try? data.write(to: spare, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? spare.setResourceValues(values)
    }

    static func delete(_ drawer: Drawer) {
        guard drawer.isKept else { return }
        SecItemDelete(place(name(drawer)) as CFDictionary)
        if let spare = spare(drawer) { try? FileManager.default.removeItem(at: spare) }
    }
}
