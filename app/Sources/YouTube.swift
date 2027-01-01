// Carries the core's questions to YouTube and the replies back.

import Foundation
import RustTubeCore
import VideoToolbox

/// A question for the core, see `Ask` in core/src/request.rs.
struct Ask: Encodable, Sendable {
    var ask: String
    var query: String?
    var filter: String?
    var token: String?
    var id: String?
    var params: String?
    var video: String?
    var text: String?
    var visitor: String?
    var page: String?
    var stamp: Int?
    var like: String?
    var channel: String?
    var on: Bool?
    var url: String?
    var app: String?
    var device: String?
    var secret: String?
    var code: String?
    var refresh: String?
    var key: String?
    var place = Place.here
}

struct Place: Encodable, Sendable {
    var language: String
    var country: String

    static var here: Place {
        // The person's own language: `current` only has the ones this app is translated into.
        let locale = Locale.preferredLanguages.first.map(Locale.init(identifier:)) ?? .current
        var language = locale.language.languageCode?.identifier ?? "en"
        // There are two of them for YouTube, and it refuses the bare "zh".
        if language == "zh" { language = locale.language.script == .hanTraditional ? "zh-TW" : "zh-CN" }
        return Place(language: language, country: Locale.current.region?.identifier ?? "US")
    }
}

enum Problem: LocalizedError {
    case offline
    case refused(Int)
    case unreadable
    case signedOut
    case youtube(String)
    /// YouTube wants to know who asks: for its bot check, or because of someone's age.
    case stranger(String)

    /// What a video gets while the app rests, see `Refusal`.
    static let bot = Problem.stranger("bot")

    static func isBot(_ error: Error) -> Bool {
        guard case .stranger(let words) = error as? Problem else { return false }
        return Refusal.isAboutBot(words)
    }

    var errorDescription: String? {
        switch self {
        case .offline: said("No connection to YouTube. Check your internet and try again.")
        case .refused(let status): String(localized: "YouTube did not answer the way it should (\(status)).")
        case .unreadable: said("YouTube sent something PinchyPlay can't read. There may be a new version of PinchyPlay.")
        case .signedOut: said("Sign in to see this.")
        case .youtube(let words): said(words)
        // Theirs says to sign in, and that doesn't help here.
        case .stranger(let words):
            Refusal.isAboutBot(words)
                ? said("YouTube refuses PinchyPlay on this connection. That happens a lot with a VPN: another server can help.")
                : words
        }
    }

    static func isGone(_ error: Error) -> Bool {
        if case .offline = error as? Problem { return true }
        return isOffline(error)
    }

    /// Whether only the internet is gone, whatever Apple's player wraps around it.
    static func isOffline(_ error: Error?) -> Bool {
        var next = error as NSError?
        while let now = next {
            let codes = [NSURLErrorNotConnectedToInternet, NSURLErrorNetworkConnectionLost, NSURLErrorTimedOut, NSURLErrorCannotConnectToHost, NSURLErrorCannotFindHost]
            if now.domain == NSURLErrorDomain, codes.contains(now.code) { return true }
            next = now.userInfo[NSUnderlyingErrorKey] as? NSError
        }
        return false
    }
}

/// What the phone gets for one video: the core's reading, and the reply itself
/// for building playlists from.
struct Loaded: Sendable {
    var player: Player
    var reply: Data
    /// The wish `player` was read with.
    var voice: String?

    struct Phone: Encodable {
        var av1 = YouTube.av1
        var voice: String?
        /// For the list of qualities, see `Wish` in core/src/hls.rs.
        var first: Int?
        var only: Int?
        var itag: Int?
        var reply: Int?
    }

    init?(_ reply: Data, voice: String?) {
        guard let player: Player = Core.value(rt_player, Core.joined(Phone(voice: voice), reply)) else { return nil }
        (self.player, self.reply, self.voice) = (player, reply, voice)
    }
}

actor YouTube {
    static let shared = YouTube()

    /// The chip can decode AV1, which needs less data for the same picture.
    static let av1 = VTIsHardwareDecodeSupported(kCMVideoCodecType_AV1)

    /// Keeps no cookies and writes nothing to the disk. YouTube cannot use them
    /// to recognize the phone.
    private let session: URLSession = {
        let setup = URLSessionConfiguration.ephemeral
        setup.httpCookieStorage = nil
        setup.httpShouldSetCookies = false
        setup.urlCache = nil
        setup.timeoutIntervalForRequest = 20
        setup.waitsForConnectivity = false
        setup.httpMaximumConnectionsPerHost = 6
        return URLSession(configuration: setup)
    }()

    private var visitor: String?
    private var visitorRequest: Task<String?, Never>?
    /// A code can be had alone, which is quick, or with the whole start page, as a browser gets
    /// it. Once a quick one was refused, only the other way is used.
    private var isQuick = true
    /// The code that YouTube's video servers were asked about, see `isWelcome`.
    private var welcome: String?
    private var refusal = Refusal()
    /// Counts the networks, so that a refusal on the last one doesn't hold on this one.
    private var networks = 0
    private var pages: [String: Kept<Watch>] = [:]
    private var players: [String: Kept<Loaded>] = [:]
    private var stamp: Int?
    /// Counts the profiles, so that a late answer for the last one is dropped.
    private var round = 0

    /// A reply on its way or here already, so that two parts of the app never
    /// ask for the same thing twice.
    private struct Kept<Value: Sendable> {
        var task: Task<Value, Error>
        var since = Date()
        var isFresh: Bool { -since.timeIntervalSinceNow < 3600 }
    }

    // MARK: Sending

    func send(_ ask: Ask, isAgain: Bool = false) async throws -> Data {
        guard let question = try? JSONEncoder().encode(ask),
              let request = Self.request(for: question)
        else { throw ask.key == nil && ask.page != nil ? Problem.signedOut : Problem.unreadable }
        do {
            return try await load(request)
        } catch Problem.refused(401) where ask.key != nil && !isAgain {
            var again = ask
            again.key = try await Account.shared.key(insteadOf: ask.key ?? "")
            return try await send(again, isAgain: true)
        }
    }

    private static func request(for question: Data) -> URLRequest? {
        struct Wire: Decodable {
            var url: String
            var headers: [String: String]
            var body: String?
        }
        guard let wire: Wire = Core.value(rt_request, question), let url = URL(string: wire.url) else { return nil }
        var request = URLRequest(url: url)
        wire.headers.forEach { request.setValue($1, forHTTPHeaderField: $0) }
        if let body = wire.body {
            request.httpMethod = "POST"
            request.httpBody = Data(body.utf8)
        }
        return request
    }

    private func load(_ request: URLRequest, anyStatus: Bool = false) async throws -> Data {
        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await session.data(for: request)
        } catch let error as URLError {
            if error.code == .cancelled { throw CancellationError() }
            throw Problem.offline
        }
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard anyStatus || (200..<300).contains(status) else { throw Problem.refused(status) }
        return data
    }

    /// Google answers "not yet" with an error status, and that is an answer, too.
    func signIn(_ ask: Ask) async throws -> Data {
        guard let question = try? JSONEncoder().encode(ask), let request = Self.request(for: question) else {
            throw Problem.unreadable
        }
        return try await load(request, anyStatus: true)
    }

    private var indexes: [String: Task<Data, Error>] = [:]

    /// A stream's table of contents. Asked for as soon as the video is known, so that
    /// it is there when the player wants it.
    func index(of stream: Stream) async throws -> Data { try await indexTask(stream).value }

    private func indexTask(_ stream: Stream) -> Task<Data, Error> {
        if let task = indexes[stream.url] { return task }
        let task = Task {
            guard stream.index.count == 2 else { throw Problem.unreadable }
            do {
                return try await bytes(of: stream.url, from: stream.index[0], to: stream.index[1])
            } catch {
                indexes[stream.url] = nil
                throw error
            }
        }
        if indexes.count > 40 { indexes = [:] }
        indexes[stream.url] = task
        return task
    }

    /// The two a video starts with.
    private func loadIndexes(of player: Player) {
        guard !player.live else { return }
        if let video = Quality.first(of: player) { _ = indexTask(video) }
        if let sound = player.audio { _ = indexTask(sound) }
    }

    /// Part of a file.
    func bytes(of address: String, from first: Int, to last: Int) async throws -> Data {
        guard let url = URL(string: address) else { throw Problem.unreadable }
        var request = URLRequest(url: url)
        request.setValue(Self.agent, forHTTPHeaderField: "User-Agent")
        request.setValue("bytes=\(first)-\(last)", forHTTPHeaderField: "Range")
        return try await load(request)
    }

    /// Belongs to the streams, see `PLAYER_AGENT` in core/src/request.rs.
    static let agent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"

    // MARK: Lists

    func search(_ query: String) async throws -> Feed { try await feed(Ask(ask: "search", query: query)) }

    func channel(_ id: String) async throws -> Feed {
        // The code opens the tab with the newest videos.
        try await feed(Ask(ask: "browse", id: id, params: "EgZ2aWRlb3PyBgQKAjoA"))
    }

    func playlist(_ id: String) async throws -> Feed { try await feed(Ask(ask: "browse", id: "VL" + id)) }

    /// The address of a channel's picture, or nothing where YouTube has none.
    func logo(of channel: String?, video: String?) async throws -> String? {
        let reply = try await send(Ask(ask: "logo", video: channel == nil ? video : nil, channel: channel))
        return Core.text(rt_logo, reply)
    }

    /// `kind` is `searchmore`, `browsemore`, `watchmore` or `minemore`.
    func more(_ token: String, kind: String, key: String? = nil) async throws -> Feed {
        let ask = Ask(ask: kind, token: token, key: key)
        guard let before = held.first(where: { $0.token == token }) else { return try await feed(ask) }
        let feed = try await newest(ask, after: before.items)
        // Not earlier: without internet the same part is asked for again.
        held.removeAll { $0.token == token }
        return feed
    }

    func mine(_ page: String, key: String) async throws -> Feed {
        let ask = Ask(ask: "mine", page: page, key: key)
        return page == "subscriptions" && Self.isNewestFirst ? try await newest(ask, after: []) : try await feed(ask)
    }

    /// The subscriptions by age. Turned off, they stay the way YouTube sorts them.
    static var isNewestFirst: Bool { UserDefaults.standard.object(forKey: "newestFirst") as? Bool ?? true }

    /// Videos older than the part they came with, and the token of the next one. Also when
    /// there are none: that is how the next one knows that it has to be sorted.
    private var held: [(token: String, items: [Item])] = []

    /// What of a list still waits for its place.
    func waiting(for token: String?) -> [Item] { held.first { $0.token == token }?.items ?? [] }

    private func newest(_ ask: Ask, after before: [Item]) async throws -> Feed {
        struct Newest: Decodable {
            var feed: Feed
            var held: [Item]
        }
        let mine = round
        let reply = try await send(ask)
        guard let new: Newest = Core.value(rt_newest, Core.joined(["held": before], reply)) else { throw Problem.unreadable }
        if let more = new.feed.more, mine == round {
            held.removeAll { $0.token == more }
            held.append((more, new.held))
        }
        // Lists that nobody read to the end
        if held.count > 30 { held.removeFirst() }
        await Places.shared.hear(new.feed, with: ask.key)
        return new.feed
    }

    /// The person's own playlists and the ones they saved.
    func playlists(key: String) async throws -> Feed {
        var feed = (try? await mine("playlists", key: key))?.playlists ?? Feed()
        try Task.checkCancellation()
        if feed.isEmpty { feed = try await mine("library", key: key).playlists }
        // The first parts can hold only other things.
        for _ in 0..<5 where feed.isEmpty {
            guard let token = feed.more else { break }
            feed.add(try await more(token, kind: "minemore", key: key).playlists)
        }
        return feed
    }

    /// A playlist only the person can see, like "Watch later".
    func ownPlaylist(_ id: String, key: String) async throws -> Feed { try await feed(Ask(ask: "minelist", id: id, key: key)) }

    func shorts(_ token: String?, after video: String?, key: String?) async throws -> Feed {
        let reply = try await send(Ask(ask: "shorts", token: token, video: video, key: key))
        guard let feed: Feed = Core.value(rt_shorts, reply) else { throw Problem.unreadable }
        return feed
    }

    private func feed(_ ask: Ask) async throws -> Feed {
        let mine = round
        let reply = try await send(ask)
        if ask.key == nil, visitor == nil, mine == round { visitor = Core.text(rt_visitor, reply) }
        let read: Feed? = ask.key == nil ? Core.value(rt_feed, reply) : Core.value(rt_mine, reply)
        guard let feed = read else { throw Problem.unreadable }
        if ask.key != nil { await Places.shared.hear(feed, with: ask.key) }
        return feed
    }

    func suggestions(for query: String) async -> [String] {
        guard let reply = try? await send(Ask(ask: "suggest", query: query)) else { return [] }
        return Core.value(rt_suggestions, reply) ?? []
    }

    /// Recommendations without an account: what YouTube would play after the
    /// last few videos, worked out on the phone.
    func basedOn(_ watched: [String]) async throws -> Feed {
        struct Wish: Encodable {
            var watched: [String]
            var chance = UInt64.random(in: 0...UInt64.max)
        }
        let starts: [String] = (try? JSONEncoder().encode(Wish(watched: watched))).flatMap { Core.value(rt_starts, $0) } ?? []
        let replies = await withTaskGroup(of: (Int, Data?).self) { group in
            for (place, video) in starts.enumerated() {
                group.addTask { (place, try? await self.send(Ask(ask: "watch", video: video))) }
            }
            // The list goes on with the first one, whichever came first.
            return await group.reduce(into: [(Int, Data?)]()) { $0.append($1) }.sorted { $0.0 < $1.0 }.compactMap { $0.1 }
        }
        // Something else was wanted meanwhile. That is no missing connection.
        try Task.checkCancellation()
        guard let list = try? JSONEncoder().encode(watched), !replies.isEmpty else { throw Problem.offline }
        var input = Data()
        for part in [list] + replies {
            withUnsafeBytes(of: UInt32(part.count).bigEndian) { input.append(contentsOf: $0) }
            input.append(part)
        }
        guard let feed: Feed = Core.value(rt_mix, input) else { throw Problem.unreadable }
        return feed
    }

    struct Sorted: Decodable, Sendable {
        var feed: Feed
        /// How many of them nobody has seen yet.
        var new: Int
    }

    /// What was on the screen already goes behind the others.
    func sorted(_ feed: Feed, seen: [String]) -> Sorted? {
        struct Shown: Encodable {
            var feed: Feed
            var seen: [String]
        }
        return (try? JSONEncoder().encode(Shown(feed: feed, seen: seen))).flatMap { Core.value(rt_fresh, $0) }
    }

    // MARK: Videos

    /// Starts loading before anyone asks for it, the moment a finger touches a
    /// card. By the time it is lifted, part of the wait is over.
    func prepare(_ video: String) {
        if !isResting { _ = playerTask(video) }
        _ = pageTask(video)
    }

    /// For a card somebody may tap next. Only the video: the page is quick, and four times as large.
    func lookAhead(_ video: String) {
        if !isResting { _ = playerTask(video) }
    }

    func page(_ video: String) async throws -> Watch {
        do {
            return try await pageTask(video).value
        } catch {
            pages[video] = nil
            throw error
        }
    }

    /// YouTube took the app for a bot a moment ago, so it isn't asked for videos.
    var isResting: Bool { refusal.isResting() }

    #if DEBUG
    /// For tests: as if YouTube had taken the app for a bot.
    func pretendRefused() { refusal.refused() }
    #endif

    /// Someone tapped "Try again". The visitor stays.
    func askAgain() { refusal.askAgain() }

    /// The refusal was about the old network, and so are the addresses of streams. The visitor stays.
    func networkChanged() {
        networks += 1
        refusal.askAgain()
        players = [:]
    }

    func player(_ video: String) async throws -> Loaded {
        // What was loaded before still plays.
        if isResting, players[video]?.isFresh != true { throw Problem.bot }
        let network = networks
        do {
            return try await playerTask(video).value
        } catch {
            // A question from the old network says nothing about this one.
            if network != networks, !(error is CancellationError) { return try await playerTask(video).value }
            players[video] = nil
            throw error
        }
    }

    /// Another profile is open. YouTube gets a new visitor, and nothing the last one had loaded is
    /// left. The rest after a refusal goes on: it is about the connection, and changing profiles
    /// must not be a way around it.
    func changeProfile() {
        round += 1
        (visitor, visitorRequest, welcome) = (nil, nil, nil)
        (pages, players, indexes, held) = ([:], [:], [:], [])
    }

    /// The video servers refuse this visitor. The same one would only be refused again, and what
    /// was asked for already belongs to it, too. A refusal as a bot stays: another visitor would
    /// only be a way around it.
    func changeVisitor() {
        (visitor, visitorRequest, welcome, isQuick) = (nil, nil, nil, false)
        players = [:]
    }

    /// Some visitors only get about a megabyte of a video, and then "403" in the middle of it.
    /// None of them may ask for more than that at once, so one question without an answer to
    /// load shows it before anyone notices. Nothing means that this video can't tell.
    /// Learned from Opaline.
    private func isWelcome(_ loaded: Loaded) async -> Bool? {
        let all = [loaded.player.audio].compactMap { $0 } + loaded.player.video
        let much = 2_100_000
        guard let stream = all.first(where: { $0.index.count == 2 && $0.index[1] + 1 + much < $0.bytes }), let url = URL(string: stream.url) else { return nil }
        var request = URLRequest(url: url, timeoutInterval: 5)
        request.httpMethod = "HEAD"
        request.setValue(Self.agent, forHTTPHeaderField: "User-Agent")
        request.setValue("bytes=\(stream.index[1] + 1)-\(stream.index[1] + 1 + much)", forHTTPHeaderField: "Range")
        // A bad connection says nothing about the visitor.
        guard let (_, response) = try? await session.data(for: request), let status = (response as? HTTPURLResponse)?.statusCode else { return nil }
        return status != 403
    }

    /// Addresses of streams run out, so a second try has to ask again.
    func forget(_ video: String) { players[video] = nil }

    /// Another language is wanted from now on.
    func forgetPlayers() { players = [:] }

    private func pageTask(_ video: String) -> Task<Watch, Error> {
        if let kept = pages[video], kept.isFresh { return kept.task }
        let task = Task {
            do {
                let reply = try await send(Ask(ask: "watch", video: video))
                guard let page: Watch = Core.value(rt_watch, reply) else { throw Problem.unreadable }
                return page
            } catch {
                // Kept, it would still fail when the internet is back.
                pages[video] = nil
                throw error
            }
        }
        pages = pages.filter { $0.value.isFresh }
        pages[video] = Kept(task: task)
        return task
    }

    private func playerTask(_ video: String) -> Task<Loaded, Error> {
        if let kept = players[video], kept.isFresh { return kept.task }
        let task = Task {
            let loaded: Loaded
            do {
                loaded = try await find(video)
            } catch {
                players[video] = nil
                throw error
            }
            loadIndexes(of: loaded.player)
            return loaded
        }
        players = players.filter { $0.value.isFresh }
        players[video] = Kept(task: task)
        return task
    }

    /// Asks as another visitor when the video servers cut the first one off. Only about a third of
    /// them are welcome everywhere. When YouTube takes the app for a bot, it ends at once.
    private func find(_ video: String) async throws -> Loaded {
        let network = networks
        var refusals = 0
        /// Better than nothing: it plays for a while.
        var last: Loaded?
        while true {
            let code = await visitorCode()
            // Another video was refused meanwhile.
            if isResting {
                if let last { return last }
                throw Problem.bot
            }
            do {
                let loaded = try await ask(for: video, as: code)
                if network == networks { refusal.worked() }
                // While the servers are asked about the visitor, and not after it.
                loadIndexes(of: loaded.player)
                if loaded.player.live || code != nil && code == welcome || refusals >= 5 { return loaded }
                guard let isWelcome = await isWelcome(loaded) else { return loaded }
                if isWelcome {
                    welcome = code
                    return loaded
                }
                last = loaded
            } catch Problem.stranger(let words) {
                // About the connection or about someone's age. Nobody else is sent to ask again.
                if network == networks, Refusal.isAboutBot(words) { refusal.refused() }
                if let last { return last }
                throw Problem.stranger(words)
            }
            refusals += 1
            isQuick = false
            // Another video may have changed it already.
            if visitor == code { (visitor, visitorRequest) = (nil, nil) }
        }
    }

    private func ask(for video: String, as code: String?) async throws -> Loaded {
        let reply = try await send(Ask(ask: "player", video: video, visitor: code))
        guard let new = Loaded(reply, voice: Voice.wish) else { throw Problem.unreadable }
        if let problem = new.player.problem { throw new.player.wants_sign_in ? Problem.stranger(problem) : Problem.youtube(problem) }
        return new
    }

    /// YouTube hands every visitor a code. PinchyPlay asks for a new one each time
    /// it starts and never with the account.
    func visitorCode() async -> String? {
        if let visitor { return visitor }
        let request = visitorRequest ?? Task { [isQuick] in
            // A few hundred bytes. The whole start page also has one, if this ever goes away.
            if isQuick, let reply = try? await send(Ask(ask: "visitor")), let code = Core.text(rt_visitor, reply) { return code }
            guard let reply = try? await send(Ask(ask: "browse", id: "FEwhat_to_watch")) else { return nil }
            return Core.text(rt_visitor, reply)
        }
        visitorRequest = request
        let code = await request.value
        // Dropped meanwhile, for example because this is another network.
        guard visitorRequest == request else { return visitor ?? code }
        visitor = visitor ?? code
        if code == nil { visitorRequest = nil }
        return visitor
    }

    // MARK: Around a video

    private func get(_ address: String) async throws -> Data {
        guard let url = URL(string: address) else { throw Problem.unreadable }
        return try await load(URLRequest(url: url))
    }

    func votes(_ video: String) async -> Votes? {
        guard let reply = try? await get("https://returnyoutubedislikeapi.com/votes?videoId=\(video)") else { return nil }
        return Core.value(rt_votes, reply)
    }

    func lines(_ caption: Caption) async -> [Line] {
        guard let reply = try? await get(caption.url + "&fmt=json3") else { return [] }
        return Core.value(rt_captions, reply) ?? []
    }

    // MARK: With an account

    /// Without the video only the channel is named.
    func standing(_ video: String?, channel: String?, key: String) async -> Standing? {
        guard let reply = try? await send(Ask(ask: "standing", video: video, channel: channel, key: key)) else { return nil }
        return Core.value(rt_standing, reply)
    }

    func like(_ video: String, _ like: String, key: String) async throws {
        _ = try await send(Ask(ask: "like", video: video, like: like, key: key))
    }

    func subscribe(to channel: String, _ on: Bool, key: String) async throws {
        _ = try await send(Ask(ask: "subscribe", channel: channel, on: on, key: key))
    }

    /// The playlists of the account, and whether the video is in them.
    func saves(of video: String, key: String) async throws -> [Save] {
        let reply = try await send(Ask(ask: "saves", video: video, key: key))
        guard let all: [Save] = Core.value(rt_saves, reply) else { throw Problem.unreadable }
        return all
    }

    func save(_ video: String, in playlist: String, _ on: Bool, key: String) async throws {
        let reply = try await send(Ask(ask: "save", id: playlist, video: video, on: on, key: key))
        guard Core.value(rt_saved, reply) == true else { throw Problem.youtube("YouTube didn't change the playlist.") }
    }

    /// Asked for without the account, like the page of the video.
    func comments(_ token: String) async throws -> Comments {
        let reply = try await send(Ask(ask: "watchmore", token: token))
        guard let comments: Comments = Core.value(rt_comments, reply) else { throw Problem.unreadable }
        return comments
    }

    /// Public, with the name of the account.
    func comment(on video: String, _ text: String, key: String) async throws {
        let reply = try await send(Ask(ask: "comment", video: video, text: text, key: key))
        guard Core.value(rt_written, reply) == true else { throw Problem.youtube("YouTube didn't take the comment.") }
    }

    func historyAddresses(_ video: String, key: String) async -> HistoryAddresses? {
        if stamp == nil, let front = try? await send(Ask(ask: "front")) {
            stamp = Core.text(rt_stamp, front).flatMap { Int($0) }
        }
        guard let stamp, let reply = try? await send(Ask(ask: "history", video: video, stamp: stamp, key: key)) else {
            return nil
        }
        return Core.value(rt_history, reply)
    }

    /// One of the two reports that put a video into the account's history.
    func report(_ address: String, play: String, from: Double, seconds: Double, started: Bool, key: String) async {
        struct Report: Encodable {
            var address: String
            var play: String
            var from: Double
            var seconds: Double
            var started: Bool
        }
        let report = Report(address: address, play: play, from: from, seconds: seconds, started: started)
        guard let input = try? JSONEncoder().encode(report),
              let url = Core.text(rt_report, input).flatMap({ URL(string: $0) })
        else { return }
        var request = URLRequest(url: url)
        request.setValue("Bearer \(key)", forHTTPHeaderField: "Authorization")
        _ = try? await load(request)
    }
}
