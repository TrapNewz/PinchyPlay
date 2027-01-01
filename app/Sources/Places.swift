// Where videos were left. The iPhone and the Apple TV app both use this.

import Observation
import SwiftUI

extension URL {
    /// Where the app's own files go. An Apple TV only lets it write among the caches, and
    /// can throw them away when it needs the room.
    static var own: URL {
        #if os(tvOS)
        return .cachesDirectory
        #else
        return .applicationSupportDirectory
        #endif
    }
}

/// Where each video was left: on this phone, and in other apps with the same account.
@MainActor @Observable
final class Places {
    static let shared = Places()

    struct Place: Codable {
        var item: Item
        var seconds: Double
        var length: Double
        var when = Date()

        var share: Double { length > 0 ? min(seconds / length, 1) : 0 }
        var isDone: Bool { share >= 0.95 }
    }

    /// What the lists show. It changes when a video is left, not while it plays, so
    /// that the lists have nothing to do meanwhile.
    private(set) var all: [String: Place] = [:]

    /// What the lists of the account say. Only in percent, and not kept on the disk.
    private struct Told {
        var share: Double
        var when = Date()
    }

    private var told: [String: Told] = [:]
    private var history: [Item] = []
    @ObservationIgnored private var asked = Date.distantPast

    /// Nothing for the anonymous profile.
    @ObservationIgnored private var file: URL?
    /// Only the video that plays: quick to write every few seconds, and still there when
    /// the app is ended without a warning.
    @ObservationIgnored private var current: URL?

    private init() { open(Profiles.shared.drawer) }

    /// The places of another profile.
    func open(_ drawer: Drawer) {
        (file, current) = (drawer.file("places.json"), drawer.file("place.json"))
        all = [:]
        forgetAccount()
        guard let file, let current else { return }
        let reader = JSONDecoder()
        if let data = try? Data(contentsOf: file) { all = (try? reader.decode([String: Place].self, from: data)) ?? [:] }
        if let data = try? Data(contentsOf: current), let place = try? reader.decode(Place.self, from: data) {
            all[place.item.id] = place
            write()
        }
    }

    /// Reads the account's history, so that a video goes on where YouTube's own app
    /// stopped.
    func askYouTube() {
        guard Account.shared.isSignedIn, Watching.shared.goesOn, -asked.timeIntervalSinceNow > 30 else { return }
        asked = Date()
        let session = Account.shared.session
        Task {
            guard let key = try? await session.key(), let feed = try? await YouTube.shared.mine("history", key: key) else {
                if session === Account.shared.session { asked = .distantPast }
                return
            }
            guard Account.shared.isSignedIn, session === Account.shared.session else { return }
            history = feed.blocks.flatMap(\.items).filter { $0.kind == .video && !$0.live }
        }
    }

    /// `key` tells whose list it is: it can come when another profile is open already.
    func hear(_ feed: Feed, with key: String?) {
        guard Watching.shared.goesOn, Account.shared.isSignedIn, Account.shared.session.gave(key) else { return }
        var new = told
        for item in feed.blocks.flatMap(\.items) {
            if let watched = item.watched { new[item.id] = Told(share: Double(watched) / 100) }
        }
        if !new.isEmpty { told = new }
    }

    /// It takes YouTube a moment to hear from this phone. Until then the phone knows better.
    func isFresh(_ video: String) -> Bool { all[video].map { abs($0.when.timeIntervalSinceNow) < 300 } ?? false }

    /// What YouTube says, if it is news.
    private func news(of video: String) -> Told? {
        guard let told = told[video] else { return nil }
        guard let mine = all[video] else { return told }
        guard told.when > mine.when else { return nil }
        // Further than here can only come from another app. Less can also be old.
        let change = told.share - mine.share
        // Without a history YouTube never heard how far it got here.
        return change > 0.02 || (change < -0.02 && Account.shared.keepsHistory && told.when > mine.when.addingTimeInterval(300)) ? told : nil
    }

    /// How far it was watched, from 0 to 1.
    func share(of video: String) -> Double? { news(of: video)?.share ?? all[video]?.share }

    /// Where to go on, or nothing when it was finished or hardly begun.
    func start(of item: Item) -> Double? {
        guard Watching.shared.goesOn else { return nil }
        if let news = news(of: item.id) {
            guard news.share < 0.95, let length = all[item.id]?.length ?? item.seconds else { return nil }
            return news.share * length > 15 ? news.share * length : nil
        }
        guard let place = all[item.id], !place.isDone else { return nil }
        return place.seconds
    }

    /// Not finished yet, the last one first. After those from here come the ones that
    /// were only watched elsewhere.
    var unfinished: [Item] {
        let mine = all.values.sorted { $0.when > $1.when }.map(\.item)
        let others = history.filter { all[$0.id] == nil && share(of: $0.id) ?? 0 > 0.02 }
        return Array((mine + others).filter { share(of: $0.id) ?? 1 < 0.95 }.prefix(12))
    }

    /// The first seconds never count. Opening a video for a moment must not throw away
    /// the place it was left at.
    func keep(_ item: Item, at seconds: Double, of length: Double, isLeaving: Bool) {
        guard let current, Watching.shared.goesOn, length > 60, seconds > 15 else { return }
        let place = Place(item: item, seconds: seconds, length: length)
        guard isLeaving else {
            try? JSONEncoder().encode(place).write(to: current, options: .atomic)
            return
        }
        all[item.id] = place
        if all.count > 100, let oldest = all.min(by: { $0.value.when < $1.value.when }) { all[oldest.key] = nil }
        write()
    }

    func forget() {
        all = [:]
        forgetAccount()
        write()
    }

    /// What came from the account goes with it.
    func forgetAccount() {
        (told, history, asked) = ([:], [], .distantPast)
    }

    private func write() {
        guard let file, let current else { return }
        try? JSONEncoder().encode(all).write(to: file, options: .atomic)
        try? FileManager.default.removeItem(at: current)
    }
}
