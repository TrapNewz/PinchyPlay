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
        didSet { UserDefaults.standard.set(keepsHistory, forKey: "keepsHistory") }
    }

    private struct Saved: Codable {
        var app: SignInApp
        var refresh: String
        var access: String
        var until: Date
    }

    private var saved: Saved?
    private var signingIn: Task<Void, Never>?
    private var refreshing: Task<String, Error>?

    private init() {
        UserDefaults.standard.register(defaults: ["keepsHistory": true])
        keepsHistory = UserDefaults.standard.bool(forKey: "keepsHistory")
        let found = Keychain.read().flatMap { try? JSONDecoder().decode(Saved.self, from: $0) }
        saved = found
        state = found == nil ? .signedOut : .signedIn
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
                state = .failed(error.localizedDescription)
            }
        }
    }

    func stopSigningIn() {
        signingIn?.cancel()
        if !isSignedIn { state = .signedOut }
    }

    private func askForCode() async throws {
        let youtube = YouTube.shared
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
                keep(Saved(app: app, refresh: refresh, access: access, until: Self.end(of: key)))
                round += 1
                withAnimation(Motion.spatial) { state = .signedIn }
                return
            }
        }
        throw Problem.youtube("The code ran out. Try again for a new one.")
    }

    func signOut() {
        if let refresh = saved?.refresh {
            // Google then throws the key away as well.
            Task { _ = try? await YouTube.shared.signIn(Ask(ask: "revoke", refresh: refresh)) }
        }
        forget()
    }

    /// Everything of the account goes, whoever ended it.
    private func forget() {
        // A new key on its way must not bring the account back.
        refreshing?.cancel()
        refreshing = nil
        saved = nil
        Keychain.delete()
        HomeStore.forgetSaved()
        Places.shared.forgetAccount()
        Subscribed.shared.clear()
        Task { await Pictures.shared.forget() }
        round += 1
        withAnimation(Motion.spatial) { state = .signedOut }
    }

    // MARK: The key

    /// A key that works right now. It only lasts about an hour, so a new one is
    /// fetched when needed.
    func key() async throws -> String {
        guard let saved else { throw Problem.signedOut }
        if saved.until > Date() { return saved.access }
        if let refreshing { return try await refreshing.value }
        let task = Task { try await refresh(saved) }
        refreshing = task
        defer { if refreshing == task { refreshing = nil } }
        return try await task.value
    }

    #if DEBUG
    /// For pictures of the pages that need an account. YouTube is never asked with it.
    func showDemo() {
        state = .signedIn
        round += 1
    }
    #endif

    /// YouTube refused a key that should still work, so another one is needed.
    func key(insteadOf old: String) async throws -> String {
        if saved?.access == old { saved?.until = .distantPast }
        return try await key()
    }

    private func refresh(_ old: Saved) async throws -> String {
        let ask = Ask(ask: "refresh", app: old.app.id, secret: old.app.secret, refresh: old.refresh)
        let reply = try await YouTube.shared.signIn(ask)
        // Signed out meanwhile, or in with another account
        guard saved?.refresh == old.refresh else { throw Problem.signedOut }
        guard let key: SignInKey = Core.value(rt_key, reply) else { throw Problem.unreadable }
        guard key.is == .ready, let access = key.access else {
            // Google can also be out of order for a moment. That is no reason to sign out.
            guard key.is == .gone else { throw Problem.unreadable }
            forget()
            throw Problem.signedOut
        }
        keep(Saved(app: old.app, refresh: key.refresh ?? old.refresh, access: access, until: Self.end(of: key)))
        return access
    }

    private static func end(of key: SignInKey) -> Date { Date(timeIntervalSinceNow: (key.seconds ?? 3600) - 120) }

    private func keep(_ new: Saved) {
        saved = new
        if let data = try? JSONEncoder().encode(new) { Keychain.write(data) }
    }
}

/// The key lies where iOS keeps passwords and never leaves this phone, not even
/// in a backup.
private enum Keychain {
    private static let place: [CFString: Any] = [
        kSecClass: kSecClassGenericPassword,
        kSecAttrService: "RustTube",
        kSecAttrAccount: "YouTube",
    ]

    /// Some tools sign an app in a way that iOS keeps the keychain from it. Then the key
    /// lies in a file only this app can read, and not in backups either.
    private static let spare = URL.own.appending(path: "account")

    static func read() -> Data? {
        var found: CFTypeRef?
        let query = place.merging([kSecReturnData: true]) { $1 }
        if SecItemCopyMatching(query as CFDictionary, &found) == errSecSuccess { return found as? Data }
        return try? Data(contentsOf: spare)
    }

    static func write(_ data: Data) {
        // Changed in place and never deleted first: if something goes wrong, the old key is still there.
        let new: [CFString: Any] = [kSecValueData: data, kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]
        var status = SecItemUpdate(place as CFDictionary, new as CFDictionary)
        if status == errSecItemNotFound { status = SecItemAdd(place.merging(new) { $1 } as CFDictionary, nil) }
        if status == errSecSuccess {
            try? FileManager.default.removeItem(at: spare)
            return
        }
        try? FileManager.default.createDirectory(at: URL.own, withIntermediateDirectories: true)
        try? data.write(to: spare, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        var file = spare
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? file.setResourceValues(values)
    }

    static func delete() {
        SecItemDelete(place as CFDictionary)
        try? FileManager.default.removeItem(at: spare)
    }
}
