// Who is watching. Each profile has its own sign-in, its own history and its own lists, and
// one of them saves nothing at all. The iPhone and the Apple TV app both use this; what
// belongs to their screens is in `leaveScreens` and `openScreens`, which each app has itself.

import Foundation
import Observation
import SwiftUI

struct Profile: Codable, Hashable, Identifiable {
    var id: String
    var name: String
    /// A place in `colors`.
    var color: Int

    /// What was in the app before there were profiles.
    static let first = "first"
    /// Always there, and never in the list that is saved.
    static let anonymous = Profile(id: "anonymous", name: "Anonymous", color: 0)

    var isAnonymous: Bool { id == Self.anonymous.id }
    /// The name someone typed in stays as it is.
    var title: String { isAnonymous ? said("Anonymous") : name }
    var letter: String { name.trimmingCharacters(in: .whitespaces).first.map { String($0).uppercased() } ?? "?" }

    /// White letters can be read on all of them.
    static let colors = ["#c2185b", "#7b1fa2", "#3949ab", "#0277bd", "#00796b", "#558b2f", "#c75300", "#6d4c41"]
    var paint: Color { isAnonymous ? Color(hex: "#3c4043") : Color(hex: Self.colors[abs(color) % Self.colors.count]) }
}

/// Where a profile keeps its things. This is the only place that knows it, and for the
/// anonymous one the answer is always: nowhere.
struct Drawer: Hashable, Sendable {
    let id: String

    var isKept: Bool { id != Profile.anonymous.id }
    /// It keeps everything where the app had it before, so nothing has to be moved and nothing
    /// can get lost on the way.
    private var isFirst: Bool { id == Profile.first }

    /// The names of everything in UserDefaults that belongs to a profile.
    private static let names = ["keepsHistory", "keepsWatched", "watched", "keepsSearches", "searches", "folders", "secretChannels", "habits", "hiddenWords"]
    private static let files = ["places.json", "place.json", "account"]
    private static let caches = ["home.json", "seen.json", "logos.json"]

    private func key(_ name: String) -> String { isFirst ? name : "\(id).\(name)" }

    func value(_ name: String) -> Any? { isKept ? UserDefaults.standard.object(forKey: key(name)) : nil }

    /// `usual` is for a profile that hasn't chosen yet, and the anonymous one never keeps anything.
    func bool(_ name: String, usual: Bool) -> Bool {
        guard isKept else { return false }
        return value(name) == nil ? usual : UserDefaults.standard.bool(forKey: key(name))
    }

    func set(_ value: Any?, _ name: String) {
        guard isKept else { return }
        if let value { UserDefaults.standard.set(value, forKey: key(name)) } else { UserDefaults.standard.removeObject(forKey: key(name)) }
    }

    func file(_ name: String) -> URL? { place(name, in: .own) }
    func cache(_ name: String) -> URL? { place(name, in: .cachesDirectory) }

    private func place(_ name: String, in folder: URL) -> URL? {
        guard isKept else { return nil }
        let mine = isFirst ? folder : folder.appending(path: "profiles/\(id)", directoryHint: .isDirectory)
        try? FileManager.default.createDirectory(at: mine, withIntermediateDirectories: true)
        return mine.appending(path: name)
    }

    /// Everything but the sign-in, which `Account` takes back first.
    func empty() {
        guard isKept else { return }
        for name in Self.names { set(nil, name) }
        for file in Self.files.compactMap(file) + Self.caches.compactMap(cache) { try? FileManager.default.removeItem(at: file) }
        guard !isFirst else { return }
        for folder in [URL.own, .cachesDirectory] { try? FileManager.default.removeItem(at: folder.appending(path: "profiles/\(id)")) }
    }

    /// Only where videos were left.
    func forgetPlaces() { for file in ["places.json", "place.json"].compactMap(file) { try? FileManager.default.removeItem(at: file) } }
}

@MainActor @Observable
final class Profiles {
    static let shared = Profiles()

    /// What the app does when it starts. Coming back to it is no start.
    enum Start: String, CaseIterable { case last, ask }

    /// Without the anonymous one. Never empty.
    private(set) var all: [Profile]
    private(set) var current: Profile
    /// The app just started and waits for an answer. Nothing is loaded for anybody until then.
    private(set) var isAsking: Bool
    /// One profile is on its way out and the next one isn't there yet.
    private(set) var isChanging = false
    /// Grows with every change, so that all screens are built anew and none keeps something.
    private(set) var round = 0

    var start: Start { didSet { UserDefaults.standard.set(start.rawValue, forKey: "profileStart") } }
    /// Turned off, the profiles are out of the way. What is in them stays.
    var isShown: Bool { didSet { UserDefaults.standard.set(isShown, forKey: "showsProfiles") } }

    var drawer: Drawer { Drawer(id: current.id) }

    static let most = 12

    /// Only `shared` is used. A test makes others, to see how the app would start.
    init() {
        let saved = UserDefaults.standard
        let all = Self.read()
        let start = saved.string(forKey: "profileStart").flatMap(Start.init) ?? .last
        let isShown = saved.object(forKey: "showsProfiles") == nil || saved.bool(forKey: "showsProfiles")
        let last = saved.string(forKey: "profile")
        self.all = all
        self.start = start
        self.isShown = isShown
        // Also the anonymous one: iOS ends apps without a word, and somebody who comes back must
        // not leave something in their account by mistake.
        current = last == Profile.anonymous.id ? .anonymous : all.first { $0.id == last } ?? all[0]
        isAsking = isShown && start == .ask
    }

    #if DEBUG
    /// For pictures. None of it is saved.
    func pretend(_ names: [String], isAnonymous: Bool, isAsking: Bool) {
        for (color, name) in names.enumerated() where color > 0 { all.append(Profile(id: "demo\(color)", name: name, color: color)) }
        if isAnonymous { current = .anonymous }
        if isAsking { self.isAsking = true }
    }

    /// For tests: the first one again, after it was removed.
    func bringBackFirst() {
        all.insert(Profile(id: Profile.first, name: said("Me"), color: 0), at: 0)
        write()
    }
    #endif

    // MARK: Changing over

    /// Ends everything of this profile and opens another one.
    func choose(_ new: Profile) {
        guard !isChanging else { return }
        // Asked at the start, and it is the one that is open already.
        guard new.id != current.id else {
            if isAsking { Places.shared.askYouTube() }
            return isAsking = false
        }
        isChanging = true
        Task {
            // The screens go first, or they would show the new profile's things for a moment,
            // and load for it what the old one had open.
            try? await Task.sleep(for: .milliseconds(40))
            await change(to: new)
        }
    }

    func change(to new: Profile) async {
        isChanging = true
        // Where the video was left still belongs to the old one.
        leaveScreens()
        if !current.isAnonymous { UserDefaults.standard.set(current.id, forKey: "profileBefore") }
        current = new
        UserDefaults.standard.set(new.id, forKey: "profile")
        let drawer = drawer
        Account.shared.open(drawer)
        Places.shared.open(drawer)
        Subscribed.shared.clear()
        Logos.shared.open(drawer)
        HomeStore.shared.open(drawer)
        Searches.shared.open(drawer)
        ThemeStore.shared.forgetVideo()
        await Pictures.shared.changeProfile(isKept: drawer.isKept)
        // YouTube must not see the two as one visitor.
        await YouTube.shared.changeProfile()
        openScreens()
        round += 1
        (isAsking, isChanging) = (false, false)
        Places.shared.askYouTube()
    }

    /// The one to go back to from the anonymous one.
    var before: Profile {
        let last = UserDefaults.standard.string(forKey: "profileBefore")
        return all.first { $0.id == last } ?? all[0]
    }

    // MARK: Making and removing

    /// A name of its own, for whoever doesn't want to think of one.
    var freeName: String {
        let names = Set(all.map(\.name))
        return (2...100).lazy.map { String(localized: "Profile \($0)") }.first { !names.contains($0) } ?? ""
    }

    var freeColor: Int { (0..<Profile.colors.count).first { color in !all.contains { $0.color == color } } ?? all.count % Profile.colors.count }

    func add(_ name: String, color: Int) -> Profile {
        let new = Profile(id: UUID().uuidString.lowercased(), name: name, color: color)
        all.append(new)
        write()
        return new
    }

    func change(_ profile: Profile) {
        guard let place = all.firstIndex(where: { $0.id == profile.id }) else { return }
        all[place] = profile
        if current.id == profile.id { current = profile }
        write()
    }

    /// Somebody has to be there.
    func canRemove(_ profile: Profile) -> Bool { !profile.isAnonymous && all.count > 1 }

    /// The sign-in and everything it had here. What is in the YouTube account stays there.
    func remove(_ profile: Profile) {
        guard canRemove(profile), !isChanging else { return }
        isChanging = profile.id == current.id
        Task {
            if profile.id == current.id, let next = all.first(where: { $0.id != profile.id }) {
                try? await Task.sleep(for: .milliseconds(40))
                await change(to: next)
            }
            all.removeAll { $0.id == profile.id }
            write()
            if UserDefaults.standard.string(forKey: "profileBefore") == profile.id {
                UserDefaults.standard.removeObject(forKey: "profileBefore")
            }
            let drawer = Drawer(id: profile.id)
            Account.shared.remove(drawer)
            drawer.empty()
            // Among the pictures are the ones of its videos.
            await Pictures.shared.forget()
        }
    }

    /// Somebody turned off going on where a video was left, and that is for all of them.
    func forgetPlaces() {
        Places.shared.forget()
        for profile in all { Drawer(id: profile.id).forgetPlaces() }
    }

    // MARK: The list

    /// It lies beside the sign-ins, too: those stay when the app is deleted, and without the list
    /// nobody could reach them anymore.
    private static func read() -> [Profile] {
        for data in [UserDefaults.standard.data(forKey: "profiles"), Keychain.read("Profiles")] {
            if let data, let all = try? JSONDecoder().decode([Profile].self, from: data), !all.isEmpty { return all }
        }
        return [Profile(id: Profile.first, name: said("Me"), color: 0)]
    }

    private func write() {
        guard let data = try? JSONEncoder().encode(all) else { return }
        UserDefaults.standard.set(data, forKey: "profiles")
        _ = Keychain.write(data, "Profiles")
    }
}

/// The last searches of a profile, on this device only.
@MainActor @Observable
final class Searches {
    static let shared = Searches()

    private(set) var all: [String] = []
    private var keeps = true
    @ObservationIgnored private var drawer: Drawer

    private init() {
        drawer = Profiles.shared.drawer
        read()
    }

    func open(_ drawer: Drawer) {
        self.drawer = drawer
        read()
    }

    private func read() {
        keeps = drawer.bool("keepsSearches", usual: true)
        all = (drawer.value("searches") as? String ?? "").split(separator: "\n").map(String.init)
    }

    var isKept: Bool {
        get { keeps }
        set {
            keeps = newValue && drawer.isKept
            drawer.set(newValue, "keepsSearches")
            if !newValue { clear() }
        }
    }

    func add(_ query: String) {
        guard keeps else { return }
        all = Array(([query] + all.filter { $0 != query }).prefix(12))
        drawer.set(all.joined(separator: "\n"), "searches")
    }

    func clear() {
        all = []
        drawer.set(nil, "searches")
    }
}
