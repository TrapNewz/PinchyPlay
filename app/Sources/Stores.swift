// The lists behind the screens. The iPhone and the Apple TV app both use this.

import Observation
import SwiftUI

/// A list from YouTube, and everything that can happen while it loads.
@MainActor @Observable
final class ListModel {
    var feed = Feed()
    private(set) var isLoading = false
    private(set) var problem: String?
    @ObservationIgnored private var loading: Task<Void, Never>?
    /// The next part didn't come. It is only asked for again when someone wants it.
    private(set) var hasStopped = false
    /// The part that is on its way. Another list has another one, so it never waits for this.
    @ObservationIgnored private var coming: String?

    /// `keeps` leaves what is there until the new list has come.
    func load(keeps: Bool = false, _ work: @escaping () async throws -> Feed) {
        loading?.cancel()
        if !keeps { feed = Feed() }
        isLoading = true
        problem = nil
        hasStopped = false
        loading = Task {
            do {
                let new = try await work()
                try Task.checkCancellation()
                feed = new
                if new.isEmpty { problem = "Nothing here." }
            } catch is CancellationError {
                return
            } catch {
                // The next list is loading already, and this was the old one.
                guard !Task.isCancelled else { return }
                problem = error.localizedDescription
            }
            isLoading = false
        }
    }

    func wait() async { await loading?.value }

    /// The list came with the account, and so does the rest of it.
    @ObservationIgnored private var isMine = false

    /// Asked for without the account first. A private one is only there with it.
    func load(playlist id: String) {
        isMine = false
        let session = Account.shared.session
        load {
            let isPrivate = Item.isPrivate(id)
            if !isPrivate {
                do {
                    let feed = try await YouTube.shared.playlist(id)
                    if !feed.isEmpty { return feed }
                } catch Problem.offline {
                    throw Problem.offline
                } catch Problem.refused(let status) where status == 429 || status >= 500 {
                    // YouTube has trouble. That says nothing about the playlist.
                    throw Problem.refused(status)
                } catch {}
            }
            guard Account.shared.isSignedIn else {
                if isPrivate { throw Problem.signedOut }
                return try await YouTube.shared.playlist(id)
            }
            try Task.checkCancellation()
            self.isMine = true
            return try await YouTube.shared.ownPlaylist(id, key: session.key())
        }
    }

    func morePlaylist() { more(kind: isMine ? "minemore" : "browsemore", account: isMine) }

    /// Empty again, and whatever is on its way is not wanted anymore.
    func clear() {
        loading?.cancel()
        (feed, isLoading, problem, hasStopped) = (Feed(), false, nil, false)
    }

    func more(kind: String, account: Bool = false, change: @escaping (Feed) -> Feed = { $0 }) {
        guard let token = feed.more, coming != token else { return }
        coming = token
        hasStopped = false
        let session = Account.shared.session
        Task {
            defer { if coming == token { coming = nil } }
            let key = account ? try? await session.key() : nil
            let next = try? await YouTube.shared.more(token, kind: kind, key: key)
            guard feed.more == token else { return }
            if let next { feed.add(change(next)) } else { hasStopped = true }
        }
    }
}

// MARK: Home

@MainActor @Observable
final class HomeStore {
    static let shared = HomeStore()

    static let topics = ["Music", "Gaming", "News", "Technology", "Science", "Sports", "Cooking", "Comedy", "Animation", "Nature"]

    let list = ListModel()
    /// Nothing stands for the person's own recommendations.
    private(set) var topic: String?
    @ObservationIgnored private var hasBegun = false
    /// When YouTube was asked last.
    @ObservationIgnored private(set) var asked = Date.distantPast

    /// What was on the screen, the last one last. YouTube often sends the same videos again,
    /// and then the ones that nobody has seen yet come first.
    @ObservationIgnored private var seen: [String] = []

    /// Nothing for the anonymous profile.
    @ObservationIgnored private var file: URL?
    @ObservationIgnored private var seenFile: URL?

    private init() { open(Profiles.shared.drawer) }

    /// The page of another profile.
    func open(_ drawer: Drawer) {
        list.clear()
        (topic, hasBegun, asked, seen) = (nil, false, .distantPast, [])
        (file, seenFile) = (drawer.cache("home.json"), drawer.cache("seen.json"))
        guard let file, let seenFile else { return }
        // The last list is there at once, the new one follows.
        if let data = try? Data(contentsOf: file), let feed = try? JSONDecoder().decode(Feed.self, from: data) {
            list.feed = feed
        }
        if let data = try? Data(contentsOf: seenFile) { seen = (try? JSONDecoder().decode([String].self, from: data)) ?? [] }
    }

    static func forgetSaved() {
        shared.seen = []
        for file in [shared.file, shared.seenFile].compactMap({ $0 }) { try? FileManager.default.removeItem(at: file) }
        Logos.shared.forget()
    }

    /// Called when a card comes onto the screen.
    func saw(_ item: Item) {
        guard topic == nil, seen.last != item.id else { return }
        seen.removeAll { $0 == item.id }
        seen.append(item.id)
        if seen.count > 200 { seen.removeFirst() }
    }

    /// A second tap looks for something new.
    func choose(_ topic: String?) {
        if topic == self.topic { load(keeps: true) } else { open(topic) }
    }

    var hasOwn: Bool { Account.shared.isSignedIn || !Watched.all.isEmpty }

    func open(_ topic: String?) {
        guard topic != self.topic || list.feed.isEmpty else { return }
        self.topic = topic
        load()
    }

    /// Once for each start. Coming back from a channel must not throw away the place.
    func begin() {
        guard !hasBegun else { return }
        hasBegun = true
        load(keeps: true)
    }

    func load(keeps: Bool = false) {
        asked = Date()
        if topic == nil, !hasOwn { topic = Self.topics[0] }
        let topic = topic
        let session = Account.shared.session
        let (file, seenFile) = (file, seenFile)
        list.load(keeps: keeps) {
            if let topic { return try await YouTube.shared.search(said(topic)) }
            let key = Account.shared.isSignedIn ? try await session.key() : nil
            let first = if let key { try await YouTube.shared.mine("home", key: key) } else { try await YouTube.shared.basedOn(Watched.all) }
            let feed = try await self.fresh(first, key: key)
            if let file, let seenFile {
                Task.detached(priority: .utility) { [seen = self.seen] in
                    try? JSONEncoder().encode(feed).write(to: file, options: .completeFileProtection)
                    try? JSONEncoder().encode(seen).write(to: seenFile, options: .completeFileProtection)
                }
            }
            return feed
        }
    }

    /// New videos on top. When there are hardly any, the next parts of the list help out.
    private func fresh(_ first: Feed, key: String?) async throws -> Feed {
        var feed = first
        for part in 0..<3 {
            guard let sorted = await YouTube.shared.sorted(feed, seen: seen) else { break }
            feed = sorted.feed
            guard part < 2, sorted.new < 6, let token = feed.more,
                  let next = try? await YouTube.shared.more(token, kind: key == nil ? "watchmore" : "minemore", key: key)
            else { break }
            feed.add(key == nil ? next.videos(without: Watched.all) : next)
        }
        try Task.checkCancellation()
        return feed
    }

    func more() {
        guard topic == nil else { return list.more(kind: "searchmore") }
        if Account.shared.isSignedIn { return list.more(kind: "minemore", account: true) }
        list.more(kind: "watchmore") { $0.videos(without: Watched.all) }
    }
}

// MARK: The account's channels and playlists

/// The channels someone subscribed to, with their pictures.
@MainActor @Observable
final class Subscribed {
    static let shared = Subscribed()

    private(set) var channels: [Channel] = []
    /// What someone changed since the app started, by the channel's id.
    private(set) var told: [String: Bool] = [:]
    private(set) var isLoading = false
    @ObservationIgnored private var asked = Date.distantPast
    /// The account it was asked for, see `Account.round`.
    @ObservationIgnored private var round = -1

    func load(again: Bool = false) {
        let account = Account.shared
        guard account.isSignedIn else { return clear() }
        guard again || round != account.round || -asked.timeIntervalSinceNow > 1800 else { return }
        if round != account.round { channels = [] }
        (round, asked) = (account.round, Date())
        let mine = round
        let session = account.session
        isLoading = true
        Task {
            defer { if mine == round { isLoading = false } }
            do {
                var feed = try await YouTube.shared.mine("channels", key: session.key())
                // The first ones can be shown while the others come.
                if mine == round, channels.isEmpty { take(feed) }
                // The rest comes in parts. Nobody needs more than a few hundred in a row.
                var isWhole = true
                for _ in 0..<6 {
                    guard let more = feed.more else { break }
                    guard let next = try? await YouTube.shared.more(more, kind: "minemore", key: session.key()) else {
                        isWhole = false
                        break
                    }
                    feed.add(next)
                    if feed.more == more { break }
                }
                guard mine == round, account.isSignedIn else { return }
                // Half a list must not replace a whole one.
                if isWhole || channels.isEmpty { take(feed) } else { asked = .distantPast }
            } catch {
                // Asked again the next time.
                if mine == round { asked = .distantPast }
            }
        }
    }

    private func take(_ feed: Feed) {
        let new = feed.blocks.flatMap(\.items).filter { $0.kind == .channel }.compactMap(\.channel)
        if !new.isEmpty, new != channels { withAnimation(Motion.effect) { channels = new } }
    }

    /// Someone subscribed to a channel or left it. YouTube's own list takes a while to know.
    func changed(_ channel: Channel, isSubscribed: Bool) {
        if let id = channel.id { told[id] = isSubscribed }
        guard round == Account.shared.round else { return }
        withAnimation(Motion.effect) {
            channels.removeAll { $0.isSame(as: channel) }
            if isSubscribed { channels.insert(channel, at: 0) }
        }
    }

    func clear() { (channels, told, asked, round, isLoading) = ([], [:], .distantPast, -1, false) }

    #if DEBUG
    /// Channels anyone can see, as if someone was subscribed to them.
    func showDemo() {
        Account.shared.showDemo()
        (round, asked) = (Account.shared.round, Date())
        Task {
            for name in ["TED", "NASA", "Kurzgesagt", "Veritasium", "Numberphile", "Tom Scott", "SmarterEveryDay"] {
                let found = try? await YouTube.shared.search(name + " channel").blocks.flatMap(\.items).first { $0.kind == .channel }?.channel
                if let found, !channels.contains(found) { withAnimation(Motion.effect) { channels.append(found) } }
            }
        }
    }
    #endif

    /// Lists for televisions leave the picture out, and then it is known from here.
    func picture(of channel: Channel?) -> String? {
        guard let channel, !channels.isEmpty else { return nil }
        return channels.first { one in
            if let id = channel.id, let theirs = one.id { return id == theirs }
            return one.name == channel.name
        }?.avatar
    }
}

/// Pictures of channels that a list left out. YouTube's pages for televisions, so all those of
/// an account, never have them. Asked for without the account, for the cards on the screen.
@MainActor @Observable
final class Logos {
    static let shared = Logos()

    private struct Logo: Codable {
        var address: String
        var since = Date()
    }

    /// By the channel's id, or by its name where a list has nothing else.
    private var found: [String: Logo] = [:]
    @ObservationIgnored private var asking: Set<String> = []
    /// YouTube has none for these.
    @ObservationIgnored private var missing: Set<String> = []
    /// Grows when all of them are forgotten, so that late answers are dropped.
    @ObservationIgnored private var round = 0

    /// Which channels are in there tells a lot, so each profile has its own.
    @ObservationIgnored private var file: URL?

    private init() { open(Profiles.shared.drawer) }

    func open(_ drawer: Drawer) {
        round += 1
        (found, missing, file) = ([:], [], drawer.cache("logos.json"))
        guard let file, let data = try? Data(contentsOf: file), let saved = try? JSONDecoder().decode([String: Logo].self, from: data) else { return }
        // Now and then a channel gets another one.
        found = saved.filter { -$0.value.since.timeIntervalSinceNow < 30 * 86400 }
    }

    private static func key(_ channel: Channel) -> String { channel.id ?? channel.name }

    func picture(of channel: Channel?) -> String? { channel.flatMap { found[Self.key($0)]?.address } }

    func look(for channel: Channel, video: String?) async {
        let key = Self.key(channel)
        guard channel.id != nil || video != nil else { return }
        // Not for a card that only flies past, and again when the internet was gone.
        for wait in [0.25, 4, 15] {
            try? await Task.sleep(for: .seconds(wait))
            while !Task.isCancelled, asking.count >= 4 { try? await Task.sleep(for: .milliseconds(100)) }
            guard !Task.isCancelled, found[key] == nil, !missing.contains(key) else { return }
            // Another card asks for the same channel.
            guard asking.insert(key).inserted else { continue }
            // Goes on without the card: the next one may be of the same channel.
            await Task { await ask(key, channel.id, video) }.value
        }
    }

    private func ask(_ key: String, _ channel: String?, _ video: String?) async {
        defer { asking.remove(key) }
        let address: String?
        let mine = round
        do { address = try await YouTube.shared.logo(of: channel, video: video) } catch { return }
        guard mine == round else { return }
        guard let address else {
            missing.insert(key)
            return
        }
        if found.count >= 500, let oldest = found.min(by: { $0.value.since < $1.value.since }) { found[oldest.key] = nil }
        withAnimation(Motion.effect) { found[key] = Logo(address: address) }
        guard let file else { return }
        let all = found
        Task.detached(priority: .utility) { try? JSONEncoder().encode(all).write(to: file, options: .completeFileProtection) }
    }

    func forget() {
        round += 1
        (found, missing) = ([:], [])
        if let file { try? FileManager.default.removeItem(at: file) }
    }
}

extension Item {
    /// Every account has these two, and nobody else can see them.
    static let watchLater = Item(kind: .playlist, id: "WL", title: String(localized: "Watch later"), live: false)
    static let liked = Item(kind: .playlist, id: "LL", title: String(localized: "Liked videos"), live: false)

    static func isPrivate(_ id: String) -> Bool { id == "WL" || id == "LL" }
}

/// How fast a video can play. Up to twice every picture is shown. Beyond that Apple's player
/// only shows a few in a second, and the sound goes on whole.
enum Speeds {
    static let all: [Float] = [0.25, 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2, 2.5, 3, 4, 5]

    static func name(_ speed: Float) -> String { speed == 1 ? String(localized: "Normal") : "\(speed.formatted())×" }
}
