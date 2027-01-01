// Plays videos, also in the background.

import AVKit
import Combine
import MediaPlayer
import Observation
import RustTubeCore
import SwiftUI
import Translation
import VideoToolbox

@MainActor @Observable
final class PlayerModel: NSObject {
    static let shared = PlayerModel()

    private(set) var item: Item?
    private(set) var page: Watch?
    private(set) var pageProblem: String?
    private(set) var problem: String?
    private(set) var isPlaying = false
    /// Nothing to see yet, or the internet cannot keep up.
    private(set) var isWaiting = false
    private(set) var hasEnded = false
    /// The first picture of the video is there.
    private(set) var hasPicture = false
    /// It was there before. Then the illustration must not come back, it would look frozen.
    private(set) var hadPicture = false
    private(set) var seconds = 0.0
    private(set) var length = 0.0
    /// What the video comes in, tallest first.
    private(set) var heights: [Int] = []
    private(set) var isLive = false
    /// The large player is open, not the small one at the bottom.
    var isOpen = false
    /// Quality, speed and the rest are on the screen.
    var hasPanel = false
    /// The panel opens with the chapters and not with everything.
    var opensChapters = false
    /// On a large screen the video only fills it when someone wants that.
    var fillsScreen = false

    /// The tallest picture that may be loaded. Nothing lets the phone choose.
    private(set) var limit: Int?
    /// Chosen for this video, and not only the limit from the settings.
    private(set) var isByHand = false
    /// The chosen height needs more than the internet has.
    private(set) var isTooSlow = false
    @ObservationIgnored private let sharpness = Sharpness()
    /// Nothing but that height is loaded, see `insist`.
    @ObservationIgnored private var insists = false
    var speed: Float = 1 {
        didSet {
            player.defaultRate = speed
            isQuiet = false
            if isPlaying { player.rate = speed }
            updateLockScreen()
        }
    }

    private(set) var votes: Votes?
    /// Nothing until YouTube has told.
    private(set) var standing: Standing?
    private(set) var captions: [Caption] = []
    private(set) var caption: Caption?
    private(set) var voices: [Voice] = []
    private(set) var voice: Voice?
    private var lines: [Line] = []
    /// The same in another language, see `Features.second`.
    private var secondLines: [Line] = []
    /// What iOS should translate, for `Translating`.
    private(set) var translation: TranslationSession.Configuration?
    private(set) var toTranslate: [Line] = []
    /// The translation didn't work out.
    private(set) var secondFailed = false
    @ObservationIgnored private var pauses: [Pause] = []
    /// Nobody talks right now, so it plays faster.
    private(set) var isQuiet = false
    /// Where a video went on that was left some time ago.
    private(set) var resumed: Double?
    /// Someone has only so much time: after the queue nothing else starts.
    private(set) var endsWithQueue = false
    @ObservationIgnored private var hasHabits = false

    var queue: [Item] = []
    var loops = false
    private(set) var sleep = Sleep.never
    /// When the sleep timer stops the video.
    private(set) var sleepsAt: Date?
    /// The next video and when it starts.
    private(set) var upNext: Item?
    private(set) var isHeld = false

    @ObservationIgnored private var before: [Item] = []
    @ObservationIgnored private var sleeping: Task<Void, Never>?
    @ObservationIgnored private var starting: Task<Void, Never>?

    @ObservationIgnored let surface = PlayerSurface()
    @ObservationIgnored let player = AVPlayer()
    @ObservationIgnored private var playlists: Playlists?
    @ObservationIgnored private var loadedVideo: Loaded?
    /// Fresh addresses, asked for because the server refused the old ones, and when that was.
    @ObservationIgnored private var renewing: (task: Task<Loaded, Error>, since: Date)?
    /// Brings a video back that broke off.
    @ObservationIgnored private var repairing: Task<Void, Never>?
    @ObservationIgnored private var recovery = Recovery()
    /// The item in the player got as far as playing.
    @ObservationIgnored private var wasReady = false
    @ObservationIgnored private var ways: [Way] = []
    @ObservationIgnored private var opening: Task<Void, Never>?
    @ObservationIgnored private var watching: Set<AnyCancellable> = []
    @ObservationIgnored private var watchingItem: Set<AnyCancellable> = []
    @ObservationIgnored private var history: History?
    /// Asks the account about the video that was just opened.
    @ObservationIgnored private var asking: Task<HistoryAddresses?, Never>?
    /// Where the video should be once it is there, or nothing.
    @ObservationIgnored private var startAt: Double?
    /// To the second, because someone was watching right there. Otherwise a bit earlier is nice.
    @ObservationIgnored private var isExact = false
    /// Someone paused it, so it must not start by itself after loading again.
    @ObservationIgnored private var staysPaused = false
    /// When the sound stopped, by whomever.
    @ObservationIgnored private var pausedAt: Date?
    /// A call or an alarm stopped it, not a person.
    @ObservationIgnored private var wasInterrupted = false
    /// Keeps the app awake between two videos, when there is no sound that does.
    @ObservationIgnored private let awake = Awake()
    /// "Where was I?", kept here because the page is made anew when the phone turns.
    var recap: String?
    var isRecapClosed = false
    /// Plays from where it should, so that jumps count from here on.
    var isSettled: Bool { startAt == nil && player.currentItem?.status == .readyToPlay }
    /// While it jumps, the player still tells the old time.
    @ObservationIgnored private var isJumping = false
    /// The second that was saved last.
    @ObservationIgnored private var savedAt = 0.0
    @ObservationIgnored private var jumps = 0
    @ObservationIgnored private var opened = Date()
    /// The next video that is already asked for.
    @ObservationIgnored private var prepared: String?
    @ObservationIgnored private var early: String?

    /// The first seconds of a video somebody may tap next. They wait in the player while nothing else is in it.
    private struct Held {
        var id: String
        var loaded: Loaded
        var playlists: Playlists
        var item: AVPlayerItem
        var startAt: Double?
        var since = Date()
    }
    @ObservationIgnored private var held: Held?

    /// The ways to play one video, best first. If one fails, the next is tried.
    private enum Way {
        /// Our own playlist from YouTube's single streams: quick, and up to 4K.
        case streams
        /// A playlist YouTube made. Live videos only have this one.
        case youtubes(URL)
        /// One file with sound and a small picture.
        case simple(URL)
    }

    /// What the account's history needs to know, see `report` in request.rs.
    private struct History {
        var addresses: HistoryAddresses
        var play: String
        /// Everything up to here was reported already.
        var from: Double
        var last = Date()
    }

    /// For as long as the app runs, not only for one video.
    @ObservationIgnored private var outside: Set<AnyCancellable> = []

    private override init() {
        super.init()
        surface.playerLayer.player = player
        surface.resized = { [weak self] in self?.fitToScreen() }
        sharpness.note = { [weak self] in self?.note($0) }
        sharpness.missed = { [weak self] in self?.insist() }
        sharpness.isTooSlow = { [weak self] isTooSlow in
            guard let self, isTooSlow != self.isTooSlow else { return }
            self.isTooSlow = isTooSlow
        }
        player.allowsExternalPlayback = true
        // Left to itself it would take the language of the phone, and so a dub.
        player.appliesMediaSelectionCriteriaAutomatically = false
        player.audiovisualBackgroundPlaybackPolicy = .continuesIfPossible
        // A television shows more than the phone.
        player.publisher(for: \.isExternalPlaybackActive).removeDuplicates().receive(on: DispatchQueue.main).sink { [weak self] _ in
            self?.fitToScreen()
        }.store(in: &outside)
        watch()
        listenToLockScreen()
    }

    // MARK: Opening and closing

    func open(_ new: Item) {
        guard new.id != item?.id else {
            isOpen = true
            return
        }
        if let item { before = Array((before + [item]).suffix(30)) }
        // Whoever takes one out of the mix still has only so much time.
        if !queue.contains(where: { $0.id == new.id }) { endsWithQueue = false }
        start(new, isOpen: true)
    }

    /// Plays all of them and then stops.
    func play(mix: [Item]) {
        guard let first = mix.first else { return }
        let isThere = first.id == item?.id
        open(first)
        queue = Array(mix.dropFirst())
        (endsWithQueue, loops) = (true, false)
        if isThere, !isPlaying, !isWaiting { toggle() }
    }

    private func start(_ new: Item, isOpen: Bool) {
        leave(for: new.id)
        Smooth.shared.keep()
        opened = Date()
        item = new
        hadPicture = hasPicture && held != nil
        queue.removeAll { $0.id == new.id }
        self.isOpen = isOpen
        startAt = Places.shared.start(of: new)
        resumed = startAt.flatMap { $0 > 120 ? $0 : nil }
        (staysPaused, loops, isExact) = (false, false, false)
        askAccount(new.id)
        (limit, isByHand, insists, isTooSlow) = (Watching.shared.usualLimit, false, false, false)
        speed = Float(Features.shared.habit(for: new.channel)?.speed ?? Watching.shared.usualSpeed)
        Sponsor.shared.open(new.live ? nil : new.id)
        load(new)
        if Watching.shared.showsDislikes {
            Task {
                let votes = await YouTube.shared.votes(new.id)
                if item?.id == new.id { self.votes = votes }
            }
        }
        Task {
            guard let address = new.thumbnail, let picture = await Pictures.shared.picture(address, width: 320) else { return }
            if item?.id == new.id {
                ThemeStore.shared.follow(picture)
                Ambient.shared.begin(with: picture)
                if !Features.shared.isSecret(new) { show(picture) }
            }
        }
    }

    func retry() {
        guard let item else { return }
        if startAt == nil, seconds > 0, !isLive { (startAt, isExact) = (seconds, true) }
        staysPaused = false
        stopRepairing()
        recovery = Recovery()
        Task {
            await YouTube.shared.askAgain()
            // The addresses may have run out. After a refusal there are none.
            await YouTube.shared.forget(item.id)
            // Another one was opened meanwhile.
            guard self.item?.id == item.id else { return }
            load(item)
        }
    }

    /// The phone is on another network, and there YouTube may answer. Only for a video that shows
    /// a problem: one that plays stays as it is.
    func networkChanged() {
        if item == nil { return drop() }
        if problem != nil, isOpen { retry() }
    }

    func close() {
        Smooth.shared.keep()
        PiP.shared.close()
        leave()
        item = nil
        isOpen = false
        (queue, before, endsWithQueue) = ([], [], false)
        Sponsor.shared.open(nil)
        set(.never)
        letGo()
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        // Other apps may play again. iOS can take half a second for this, so nobody waits
        // for it, and a video that was opened meanwhile keeps its sound.
        Task {
            try? await Task.sleep(for: .milliseconds(600))
            guard item == nil, !ShortsModel.shared.isSounding else { return }
            Task.detached(priority: .utility) { try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) }
        }
    }

    /// Another profile is open. The queue, the videos before and what is loaded ahead were the old one's.
    func leaveProfile() {
        close()
        drop()
        (prepared, early) = (nil, nil)
        (hasPanel, opensChapters, fillsScreen) = (false, false, false)
    }

    /// Finishes with the current video.
    private func leave(for next: String? = nil) {
        report(isLast: true)
        keepPlace(isLeaving: true)
        opening?.cancel()
        starting?.cancel()
        stopRepairing()
        (votes, upNext, standing) = (nil, nil, nil)
        (captions, caption, lines, isHeld) = ([], nil, [], false)
        (secondLines, toTranslate, translation, secondFailed) = ([], [], nil, false)
        (pauses, isQuiet, resumed, hasHabits) = ([], false, nil, false)
        (recap, isRecapClosed) = (nil, false)
        chapter = nil
        asking = nil
        watchingItem = []
        sharpness.stop()
        surface.keep(nil)
        if held == nil || held?.id != next {
            held = nil
            player.replaceCurrentItem(with: nil)
        }
        (page, pageProblem, problem, history, playlists) = (nil, nil, nil, nil, nil)
        (voices, voice, loadedVideo) = ([], nil, nil)
        (recovery, hadPicture) = (Recovery(), false)
        (seconds, length, startAt, heights, ways) = (0, 0, nil, [], [])
        (isPlaying, isWaiting, hasEnded, isLive) = (false, false, false, false)
        (pausedAt, wasInterrupted) = (nil, false)
    }

    private func load(_ item: Item) {
        opening?.cancel()
        problem = nil
        pageProblem = nil
        isWaiting = true
        // Before the page is drawn, which takes a tenth of a second. Its addresses are good for some hours.
        if let held, held.id == item.id, -held.since.timeIntervalSinceNow < 3000 {
            play(held.loaded)
            opening = Task { await loadPage(item.id) }
            return
        }
        opening = Task {
            // Both at once, and each shows up as soon as it is there.
            async let video: Void = loadVideo(item.id)
            async let page: Void = loadPage(item.id)
            _ = await (video, page)
        }
    }

    /// Only with a history: without one YouTube doesn't get to know what is open.
    private func askAccount(_ id: String) {
        guard Account.shared.isSignedIn, Account.shared.keepsHistory else { return }
        let session = Account.shared.session
        let asking = Task { () -> HistoryAddresses? in
            guard let key = try? await session.key() else { return nil }
            return await YouTube.shared.historyAddresses(id, key: key)
        }
        self.asking = asking
        let before = jumps
        Task {
            guard let place = await asking.value?.start, item?.id == id, before == jumps, session === Account.shared.session else { return }
            follow(to: place)
        }
    }

    /// YouTube knows to the second where the account stopped, maybe in another app.
    private func follow(to place: Double) {
        let here = max(startAt ?? 0, seconds)
        guard let item, Watching.shared.goesOn, !isLive, place > 15, abs(place - here) > 10,
              place > here || !Places.shared.isFresh(item.id), length == 0 || place < length * 0.95,
              // Later it would only be a surprise.
              -opened.timeIntervalSinceNow < 10
        else { return }
        note("YouTube goes on at \(place)")
        if place > 120 { resumed = place }
        if held == nil, player.currentItem?.status == .readyToPlay, startAt == nil { seek(to: place) } else { startAt = place }
    }

    private func loadVideo(_ id: String) async {
        do {
            let new = try await YouTube.shared.player(id)
            guard !Task.isCancelled, item?.id == id else { return }
            // "Try again" stays in the language that was chosen for this video.
            play(loadedVideo?.voice.flatMap { Loaded(new.reply, voice: $0) } ?? new)
        } catch {
            guard !Task.isCancelled, item?.id == id else { return }
            isWaiting = false
            problem = error.localizedDescription
            letGo()
        }
    }

    private func loadPage(_ id: String) async {
        do {
            let page = try await YouTube.shared.page(id)
            guard !Task.isCancelled, item?.id == id else { return }
            withAnimation(Motion.effect) { self.page = page }
            fill(id, from: page)
        } catch {
            if !Task.isCancelled, item?.id == id { pageProblem = error.localizedDescription }
        }
    }

    func retryPage() {
        guard let id = item?.id else { return }
        pageProblem = nil
        Task { await loadPage(id) }
    }

    /// A video from a short list arrives without a channel. The page knows it.
    private func fill(_ id: String, from page: Watch) {
        guard item?.id == id else { return }
        let wasKnown = item?.channel != nil
        if item?.channel?.id == nil || item?.channel?.avatar == nil { item?.channel = page.channel ?? item?.channel }
        // Some lists don't say whose video it is. Then this is the first moment to know.
        if !wasKnown {
            if let own = Features.shared.habit(for: item?.channel)?.speed, Double(speed) == Watching.shared.usualSpeed { speed = Float(own) }
            hasHabits = false
            followHabits()
        }
        learnStanding(id)
        updateLockScreen()
    }

    /// Someone signed in or out while the video is open.
    func accountChanged() {
        (standing, history, asking) = (nil, nil, nil)
        guard let item, Account.shared.isSignedIn else { return }
        askAccount(item.id)
        if page != nil { learnStanding(item.id) }
        if isPlaying { startHistory() }
    }

    /// The page itself is asked for without the account, so it doesn't know this.
    private func learnStanding(_ id: String) {
        guard Account.shared.isSignedIn, standing?.subscribed == nil else { return }
        let channel = item?.channel?.id
        let session = Account.shared.session
        Task {
            var found: Standing?
            if let key = try? await session.key() {
                // Without a history YouTube doesn't get to know which video is open.
                found = await YouTube.shared.standing(Account.shared.keepsHistory ? id : nil, channel: channel, key: key)
            }
            guard item?.id == id, standing?.subscribed == nil, session === Account.shared.session else { return }
            // Someone may have liked it already.
            withAnimation(Motion.effect) { standing = Standing(subscribed: found?.subscribed, opinion: standing?.opinion ?? found?.opinion) }
        }
    }

    func subscribe(_ on: Bool) {
        guard let channel = item?.channel?.id else { return }
        let subscribedTo = item?.channel
        let before = standing
        standing = Standing(subscribed: on, opinion: before?.opinion)
        let session = Account.shared.session
        Task {
            do {
                try await YouTube.shared.subscribe(to: channel, on, key: session.key())
                guard session === Account.shared.session else { return }
                if let subscribedTo { Subscribed.shared.changed(subscribedTo, isSubscribed: on) }
                ShortsModel.shared.heard(channel, isSubscribed: on)
            } catch {
                if item?.channel?.id == channel, session === Account.shared.session { standing = before }
            }
        }
    }

    /// The channel page changed it.
    func heard(_ channel: String, isSubscribed: Bool) {
        if item?.channel?.id == channel, standing != nil { standing?.subscribed = isSubscribed }
    }

    func think(_ opinion: String) {
        guard let id = item?.id else { return }
        let before = standing
        standing = Standing(subscribed: before?.subscribed, opinion: opinion)
        let session = Account.shared.session
        Task {
            do {
                try await YouTube.shared.like(id, opinion, key: session.key())
            } catch {
                if item?.id == id, session === Account.shared.session { standing = before }
            }
        }
    }

    private func play(_ loaded: Loaded) {
        let video = loaded.player
        note("knows the video")
        problem = nil
        isLive = video.live
        length = video.seconds
        heights = video.video.map(\.size).reduce(into: []) { if !$0.contains($1) { $0.append($1) } }
        captions = video.captions
        (voices, voice, loadedVideo) = (video.voices, video.voice, loaded)
        // New addresses, but the same captions
        if let old = caption, let same = captions.first(where: { $0.language == old.language && $0.automatic == old.automatic && $0.name == old.name }), same != old {
            if lines.isEmpty { show(same) } else { caption = same }
        }
        followHabits()
        findPauses()
        note("reply: \(Self.shape(of: loaded.reply))")
        note("speaks \(video.voice?.id ?? "?") of \(video.voices.map { "\($0.id) \($0.name)" })")
        let theirs = video.hls.flatMap { URL(string: $0) }.map(Way.youtubes)
        let simple = video.simple.flatMap { URL(string: $0) }.map(Way.simple)
        let ours: Way? = video.live || video.video.isEmpty || video.audio == nil ? nil : .streams
        ways = [ours, theirs, simple].compactMap { $0 }
        if recovery.avoidsStreams, ours != nil, ways.count > 1 { ways.append(ways.removeFirst()) }
        // Only where it goes on at the same place, with the same addresses.
        if let held, held.loaded.reply != loaded.reply || held.startAt != startAt || insists || held.item.status == .failed || Recovery.isRefused(held.item) { drop() }
        let new = held?.playlists ?? Playlists(loaded)
        playlists = new
        new.only = insists ? limit : nil
        let mark = ObjectIdentifier(new)
        new.refused = { Task { @MainActor in
            // An old one doesn't matter anymore.
            if PlayerModel.shared.playlists.map(ObjectIdentifier.init) == mark { PlayerModel.shared.renew() }
        } }
        tryNextWay()
    }

    #if DEBUG
    /// Plays any address, for pictures of the player.
    func showDemo(_ demo: Item, _ address: String) {
        leave()
        item = demo
        isOpen = true
        page = Watch(
            title: demo.title, views: demo.views, date: demo.age, likes: "20M",
            description: "What the person who made the video wrote about it. It can be long, so only the start is shown.",
            channel: demo.channel, subscribers: "6.8M subscribers",
            next: Feed(blocks: [Block(title: nil, layout: .list, items: (0..<6).map { place in
                Item(
                    kind: .video, id: "demo\(place)", title: "Another video that fits to this one, number \(place + 1)", thumbnail: nil,
                    channel: demo.channel, views: "\(place + 2)M views", age: "2 days ago", length: "12:3\(place)", live: false
                )
            })])
        )
        heights = [1080, 720, 480, 360]
        isWaiting = true
        ways = [.youtubes(URL(string: address)!)]
        tryNextWay()
    }
    #endif

    private func tryNextWay() {
        guard !ways.isEmpty else {
            isWaiting = false
            problem = problem ?? "This video can't be played right now."
            letGo()
            return
        }
        var isOurs = false
        let next: AVPlayerItem
        // It is in the player already.
        var isThere = false
        switch ways.removeFirst() {
        case .streams:
            isOurs = true
            isThere = held != nil
            next = held?.item ?? Self.item(of: playlists)
        case .youtubes(let url), .simple(let url):
            // The video servers want to see the same agent that asked for the video.
            next = AVPlayerItem(asset: AVURLAsset(url: url, options: [AVURLAssetHTTPUserAgentKey: YouTube.agent]))
        }
        held = nil
        if !player.allowsExternalPlayback { player.allowsExternalPlayback = true }
        next.audioTimePitchAlgorithm = .spectral
        speak(next)
        let wish = sharpnessWish()
        if let video = loadedVideo?.player { playlists?.first = isByHand ? limit : Quality.first(of: video, most: wish.most)?.size }
        sharpness.follow(next, in: player, loadedVideo?.player, isOurs: isOurs, wish: wish)
        watch(next)
        (isJumping, wasReady) = (false, false)
        let isRestart = isExact
        if !isThere {
            if let startAt, startAt > 0 { Self.begin(next, at: startAt, isExact: isExact) }
            player.replaceCurrentItem(with: next)
        }
        note(isThere ? "was ready, with a picture: \(hasPicture)" : "opens another way, \(ways.count) left, from \(startAt ?? 0)")
        // It loads meanwhile: iOS can take a while for this.
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
        try? AVAudioSession.sharedInstance().setActive(true)
        if staysPaused { player.pause() } else { go(patiently: isRestart) }
    }

    private static func item(of playlists: Playlists?) -> AVPlayerItem {
        // The video servers want to see the same agent that asked for the video.
        let asset = AVURLAsset(url: URL(string: "rusttube://stream/master.m3u8")!, options: [AVURLAssetHTTPUserAgentKey: YouTube.agent])
        asset.resourceLoader.setDelegate(playlists, queue: .global(qos: .userInitiated))
        let item = AVPlayerItem(asset: asset)
        // Its index is there already. Left to itself iOS takes another one, and has to wait for that.
        item.startsOnFirstEligibleVariant = true
        return item
    }

    /// Before it loads anything, so that it doesn't load the start of the video for nothing.
    /// Rather a bit earlier than missing something.
    private static func begin(_ item: AVPlayerItem, at place: Double, isExact: Bool) {
        let early = CMTime(seconds: isExact ? 0 : 8, preferredTimescale: 600)
        item.seek(to: CMTime(seconds: place, preferredTimescale: 600), toleranceBefore: early, toleranceAfter: .zero, completionHandler: nil)
    }

    /// Loads the first seconds of a video that isn't open. Only while there is no other one.
    func preload(_ new: Item, _ loaded: Loaded) {
        let video = loaded.player
        guard item == nil, held?.id != new.id || held?.loaded.reply != loaded.reply, !video.live, !video.video.isEmpty, video.audio != nil,
              UIApplication.shared.applicationState == .active, surface.playerLayer.player != nil else { return }
        let playlists = Playlists(loaded)
        let first = Quality.first(of: video, most: Watching.shared.usualLimit)?.size
        playlists.first = first
        let next = Self.item(of: playlists)
        let side = Quality.side(first ?? 0, video.video)
        // The rest and more pixels are loaded when it plays.
        (next.preferredForwardBufferDuration, next.preferredMaximumResolution) = (3, CGSize(width: side, height: side))
        let place = Places.shared.start(of: new)
        if let place, place > 0 { Self.begin(next, at: place, isExact: false) }
        player.pause()
        // Not on a television.
        player.allowsExternalPlayback = false
        player.replaceCurrentItem(with: next)
        note("loads the start of a card at \(first ?? 0)p")
        held = Held(id: new.id, loaded: loaded, playlists: playlists, item: next, startAt: place)
    }

    private func drop() {
        guard held != nil else { return }
        (held, hadPicture) = (nil, false)
        player.replaceCurrentItem(with: nil)
    }

    /// Plays at the chosen speed. Every way to start goes through here. `patiently` loads
    /// enough first: a video that just broke off must not stop again after a second.
    private func go(patiently: Bool = false) {
        (isQuiet, staysPaused) = (false, false)
        // A live video goes on now, and not where it was minutes ago.
        if isLive, let pausedAt, -pausedAt.timeIntervalSinceNow > 30, player.currentItem?.status == .readyToPlay { player.seek(to: .positiveInfinity) }
        pausedAt = nil
        if patiently { player.play() } else { player.playImmediately(atRate: isHeld ? heldSpeed : speed) }
    }

    /// The screen, or what someone wants, is another one.
    func fitToScreen() { if player.currentItem != nil { sharpness.change(sharpnessWish()) } }

    /// Nobody can see more pixels than the screen has, and a 4K picture in a small video costs
    /// four times the data for nothing. Only for "Automatic": what someone chose is what they get.
    private func sharpnessWish() -> Sharpness.Wish {
        let isUnseen = surface.playerLayer.player == nil && !PiP.shared.isActive
        // Loaded ahead, in seconds. Whoever leaves a video leaves that behind.
        let ahead: Double = !Watching.shared.fitsScreen ? 0 : isUnseen ? 40 : Watching.shared.isMobile ? 30 : 60
        if isByHand, let limit { return Sharpness.Wish(chosen: limit, ahead: ahead) }
        let streams = loadedVideo?.player.video ?? []
        var most = limit ?? 0
        if most == 0, Watching.shared.fitsScreen, !player.isExternalPlaybackActive, !streams.isEmpty {
            let sorted = streams.sorted { $0.size < $1.size }
            let best: Stream?
            if isUnseen {
                best = sorted.last { max($0.width, $0.height) <= 860 } ?? sorted.first
            } else {
                // The small player and PiP count as the video in the page: it can be opened at any
                // moment, and must be sharp then.
                let screen = Turning.screen
                let small = min(screen.bounds.width, screen.bounds.height)
                let box = surface.bounds.size
                // The black strips beside it are no picture.
                let shape = streams.map { Double($0.width) / Double(max($0.height, 1)) }.first ?? 16 / 9
                let wide = min(box.width, box.height * shape)
                let shown = max(wide, wide / max(shape, 0.1), small) * screen.scale
                // A tenth less is still not to be seen.
                best = sorted.first { Double(max($0.width, $0.height)) >= shown * 0.9 } ?? sorted.last
            }
            most = best?.size ?? 0
        }
        return Sharpness.Wish(most: most, ahead: ahead, saves: Watching.shared.isMobile && Watching.shared.fitsScreen)
    }

    // MARK: Controls

    func toggle() {
        if problem != nil {
            retry()
        } else if hasEnded {
            seek(to: 0)
            go()
        } else if player.timeControlStatus == .paused {
            go()
        } else {
            pause()
        }
    }

    /// Shorts wants to be heard. Also while this one is only being loaded.
    func makeRoom() {
        if item != nil, !staysPaused || upNext != nil { pause() }
    }

    func pause() {
        // Whoever pauses now doesn't want the next video either.
        if upNext != nil { stayHere() }
        staysPaused = true
        player.pause()
    }

    func seek(to time: Double) {
        // A live video has no length, so this would end at its start.
        guard !isLive else { return }
        // Whoever goes back doesn't want the next video yet.
        if upNext != nil { stayHere() }
        // Still loading: it goes there as soon as it can.
        guard held == nil, player.currentItem?.status == .readyToPlay else {
            let time = length > 0 ? min(max(time, 0), max(length - 0.2, 0)) : max(time, 0)
            (startAt, seconds, hasEnded, isExact) = (time, time, false, true)
            jumps += 1
            return
        }
        startAt = nil
        let time = min(max(time, 0), max(length - 0.2, 0))
        seconds = time
        hasEnded = false
        isJumping = true
        jumps += 1
        let mine = jumps
        note("jumps to \(time)")
        // The nearest picture that is quick to reach is good enough.
        let slack = CMTime(seconds: 0.5, preferredTimescale: 600)
        player.seek(to: CMTime(seconds: time, preferredTimescale: 600), toleranceBefore: slack, toleranceAfter: slack) { arrived in
            Task { @MainActor in
                self.note("jump \(mine) arrived: \(arrived)")
                if mine == self.jumps { self.isJumping = false }
                self.updateLockScreen()
            }
        }
    }

    func skip(_ by: Double) { seek(to: seconds + by) }

    /// Changes while it plays, nothing is loaded again.
    func choose(_ height: Int?) {
        guard height != limit || isByHand != (height != nil) else { return }
        (limit, isByHand, isTooSlow) = (height, height != nil, false)
        note("\(height.map { "\($0)p" } ?? "automatic") was chosen")
        guard insists else { return fitToScreen() }
        // The list of this one has nothing else.
        insists = false
        startAgain()
    }

    /// Apple's player finds the internet too slow for the height that was chosen. Then the video
    /// starts again with nothing else to choose from, from the same second.
    private func insist() {
        // Not while new addresses are on their way, and not for a picture nobody sees or that is
        // on a television. It is asked again after some seconds.
        guard isByHand, !insists, repairing == nil, renewing == nil, !player.isExternalPlaybackActive,
              surface.playerLayer.player != nil || PiP.shared.isActive
        else { return }
        insists = true
        startAgain()
    }

    private func startAgain() {
        guard let loadedVideo, let old = player.currentItem else { return }
        let output = AVPlayerItemVideoOutput(pixelBufferAttributes: nil)
        old.add(output)
        Task {
            // The output needs a moment for its first picture, and the video plays on meanwhile.
            try? await Task.sleep(for: .milliseconds(200))
            guard player.currentItem === old else { return }
            surface.keep(output.copyPixelBuffer(forItemTime: old.currentTime(), itemTimeForDisplay: nil))
            reload()
            play(loadedVideo)
        }
    }

    /// Goes on in another language, only for this video.
    func choose(_ voice: Voice) {
        guard voice != self.voice, let loadedVideo, let other = Loaded(loadedVideo.reply, voice: voice.id) else { return }
        reload()
        play(other)
    }

    /// The same video comes again, from here on, and paused if it was.
    private func reload() {
        // A video that broke off is paused, too, but nobody wanted that.
        let isBroken = repairing != nil
        stopRepairing()
        if startAt == nil, seconds > 0 { (startAt, isExact) = (seconds, true) }
        if !isBroken, player.currentItem?.status == .readyToPlay { staysPaused = player.timeControlStatus == .paused }
    }

    /// A playlist YouTube made can have several languages, too.
    private func speak(_ new: AVPlayerItem) {
        guard let voice, !voice.language.isEmpty || !voice.name.isEmpty else { return }
        Task {
            guard let group = try? await new.asset.loadMediaSelectionGroup(for: .audible), group.options.count > 1 else { return }
            let main = { (language: String) in language.split(separator: "-").first.map(String.init) ?? "" }
            let fits = group.options.filter { main($0.extendedLanguageTag ?? "") == main(voice.language) }
            if let option = fits.first(where: { $0.extendedLanguageTag == voice.language }) ?? fits.first { new.select(option, in: group) }
        }
    }

    /// How much is loaded, from 0 to 1.
    var loaded: Double {
        guard length > 0, let range = player.currentItem?.loadedTimeRanges.last?.timeRangeValue else { return 0 }
        return min(range.end.seconds / length, 1)
    }

    // MARK: Watching the player

    private func watch() {
        player.publisher(for: \.timeControlStatus).receive(on: DispatchQueue.main).sink { [weak self] status in
            guard let self, item != nil else { return }
            isPlaying = status != .paused
            note("is \(status.rawValue), waits for \(player.reasonForWaitingToPlay?.rawValue ?? "nothing"), at \(seconds)")
            if player.currentItem != nil { isWaiting = status == .waitingToPlayAtSpecifiedRate || repairing != nil && !staysPaused }
            if status == .playing {
                hasEnded = false
                startHistory()
            }
            if status == .playing { letGo() }
            if status == .paused {
                if pausedAt == nil { pausedAt = Date() }
                keepPlace(isLeaving: false)
                // Whoever pauses here may go on in another app.
                report(isLast: true)
            }
            updateLockScreen()
        }.store(in: &watching)

        Sponsor.shared.seek = { [weak self] in self?.seek(to: $0) }
        player.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 4), queue: .main) { [weak self] time in
            MainActor.assumeIsolated {
                guard let self, self.item != nil, self.player.currentItem != nil, time.isNumeric, !self.isJumping, self.startAt == nil else { return }
                self.seconds = time.seconds
                self.passQuickly()
                Sponsor.shared.pass(self.seconds)
                let chapter = self.page?.chapters.last { $0.start <= time.seconds + 0.5 }
                if chapter != self.chapter { self.chapter = chapter }
                self.prepareNext()
                if abs(self.seconds - self.savedAt) >= 5 { self.keepPlace(isLeaving: false) }
                self.report(isLast: false)
            }
        }

        surface.playerLayer.publisher(for: \.isReadyForDisplay).receive(on: DispatchQueue.main).sink { [weak self] isReady in
            guard let self, isReady != hasPicture else { return }
            if isReady, item != nil {
                note("shows the first picture")
                hadPicture = true
                surface.keep(nil)
            }
            withAnimation(Motion.effect) { self.hasPicture = isReady }
        }.store(in: &watching)

        let center = NotificationCenter.default
        center.publisher(for: AVAudioSession.interruptionNotification).receive(on: DispatchQueue.main).sink { [weak self] message in
            self?.wasDisturbed(message.userInfo ?? [:])
        }.store(in: &watching)
        center.publisher(for: AVAudioSession.routeChangeNotification).receive(on: DispatchQueue.main).sink { [weak self] message in
            // Headphones were pulled out, and iOS paused. It must not go on aloud by itself.
            let reason = message.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt
            if reason == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue, self?.item != nil { self?.staysPaused = true }
        }.store(in: &watching)
        center.publisher(for: UIApplication.didEnterBackgroundNotification).sink { [weak self] _ in
            guard let self else { return }
            if item == nil { drop() }
            // Nobody turns a phone they don't look at, and the sensors need power.
            Turning.follow(false)
            report(isLast: true)
            keepPlace(isLeaving: true)
            // iOS stops a video nobody can see. Without a picture it is only
            // sound, and that goes on. PiP still shows it.
            guard PiP.shared.keepsPicture else {
                surface.playerLayer.player = nil
                return fitToScreen()
            }
            // It doesn't always open, for example when the phone is locked.
            Task {
                try? await Task.sleep(for: .seconds(1.5))
                guard UIApplication.shared.applicationState == .background, !PiP.shared.isActive else { return }
                self.surface.playerLayer.player = nil
                self.fitToScreen()
            }
        }.store(in: &watching)
        center.publisher(for: UIApplication.willEnterForegroundNotification).sink { [weak self] _ in
            guard let self else { return }
            surface.playerLayer.player = player
            fitToScreen()
            Turning.follow(item != nil && isOpen)
            Places.shared.askYouTube()
        }.store(in: &watching)
    }

    /// A call, an alarm or Siri. iOS pauses for it, but going on is up to the app.
    private func wasDisturbed(_ info: [AnyHashable: Any]) {
        guard item != nil, let kind = info[AVAudioSessionInterruptionTypeKey] as? UInt else { return }
        if kind == AVAudioSession.InterruptionType.began.rawValue {
            // The pause can be told before or after this.
            let hasJustStopped = pausedAt.map { -$0.timeIntervalSinceNow < 1 } ?? false
            wasInterrupted = !staysPaused && !hasEnded && (isPlaying || hasJustStopped)
            staysPaused = true
        } else {
            let options = AVAudioSession.InterruptionOptions(rawValue: info[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0)
            if wasInterrupted, options.contains(.shouldResume) { go() }
            wasInterrupted = false
        }
    }

    private func stayAwake() { awake.hold() }
    private func letGo() { awake.letGo() }

    private func watch(_ new: AVPlayerItem) {
        watchingItem = []
        new.publisher(for: \.status).receive(on: DispatchQueue.main).sink { [weak self] status in
            guard let self, player.currentItem === new else { return }
            switch status {
            case .failed:
                note("failed: \(new.error.map(String.init(describing:)) ?? "?")")
                goOn(after: new.error)
            case .readyToPlay:
                wasReady = true
                let duration = new.duration.seconds
                if duration.isFinite, duration > 0 { length = duration }
                // A paused one doesn't say so by itself.
                if staysPaused { isWaiting = false }
                if let place = startAt {
                    startAt = nil
                    note("is ready at \(new.currentTime().seconds), wants \(place)")
                    if abs(new.currentTime().seconds - place) > (isExact ? 0.7 : 10) { seek(to: place) }
                    isExact = false
                }
                updateLockScreen()
            default: break
            }
        }.store(in: &watchingItem)
        NotificationCenter.default.publisher(for: AVPlayerItem.didPlayToEndTimeNotification, object: new)
            .receive(on: DispatchQueue.main)
            .sink { [weak self] _ in
                self?.finish()
            }
            .store(in: &watchingItem)
        NotificationCenter.default.publisher(for: AVPlayerItem.failedToPlayToEndTimeNotification, object: new)
            .receive(on: DispatchQueue.main)
            .sink { [weak self] message in
                self?.note("broke off: \(message.userInfo ?? [:])")
                self?.goOn(after: message.userInfo?[AVPlayerItemFailedToPlayToEndTimeErrorKey] as? Error)
            }
            .store(in: &watchingItem)
        for sign in Recovery.signs {
            NotificationCenter.default.publisher(for: sign, object: new).receive(on: DispatchQueue.main).sink { [weak self] _ in
                guard let self, player.currentItem === new, !isLive, Recovery.isRefused(new) else { return }
                // Known long before the loaded part has been played.
                renew()
                if wasReady, player.timeControlStatus == .waitingToPlayAtSpecifiedRate || sign == AVPlayerItem.playbackStalledNotification { takeOver(new) }
            }.store(in: &watchingItem)
        }
        #if DEBUG
        for name in [AVPlayerItem.newErrorLogEntryNotification, AVPlayerItem.newAccessLogEntryNotification, AVPlayerItem.playbackStalledNotification] {
            NotificationCenter.default.publisher(for: name, object: new).receive(on: DispatchQueue.main).sink { [weak self] _ in
                let error = new.errorLog()?.events.last
                let access = new.accessLog()?.events.last
                self?.note(
                    "\(name.rawValue): error \(error?.errorStatusCode ?? 0) \(error?.errorDomain ?? "") \(error?.errorComment ?? ""),"
                        + " loads \(Int(access?.observedBitrate ?? 0)) of \(Int(access?.indicatedBitrate ?? 0)), stalls \(access?.numberOfStalls ?? 0), \(access?.uri.flatMap { URL(string: $0)?.lastPathComponent } ?? "") \(access?.numberOfBytesTransferred ?? 0) in \(access?.transferDuration ?? 0)"
                )
            }.store(in: &watchingItem)
        }
        #endif
    }

    /// Nothing is left to play, and the next part was refused. Before Apple's player goes back.
    private func takeOver(_ dry: AVPlayerItem) {
        let now = dry.currentTime().seconds
        if startAt == nil, !isJumping, now.isFinite { seconds = max(seconds, now) }
        note("ran dry after a refusal, at \(seconds)")
        player.pause()
        goOn(after: nil)
    }

    /// The server refused something. New addresses are asked for at once, while there is still
    /// something to play.
    private func renew() {
        guard let id = item?.id, problem == nil, repairing == nil, renewing.map({ -$0.since.timeIntervalSinceNow > Recovery.patience }) ?? true else { return }
        note("was refused, asks for new addresses")
        renewing = (fresh(id, asSomeoneElse: true), Date())
    }

    private func fresh(_ id: String, asSomeoneElse: Bool) -> Task<Loaded, Error> {
        let chosen = voice?.id
        return Task {
            if asSomeoneElse { await YouTube.shared.changeVisitor() } else { await YouTube.shared.forget(id) }
            let fresh = try await YouTube.shared.player(id)
            // Stays in the language that was chosen for this video.
            return chosen.flatMap { Loaded(fresh.reply, voice: $0) } ?? fresh
        }
    }

    private func stopRepairing() {
        repairing?.cancel()
        (repairing, renewing) = (nil, nil)
    }

    /// Plays on from the same second, with new addresses or in another way.
    private func goOn(after error: Error?) {
        // One failure can be told twice.
        watchingItem = []
        // It was over already, and must not start again.
        if hasEnded { staysPaused = true }
        // To the second: someone was watching right there.
        if startAt == nil, seconds > 0, !isLive { (startAt, isExact) = (seconds, true) }
        // Without the internet no other way helps, and the good one must not be used up. Often
        // it is back a moment later.
        let isOffline = Problem.isOffline(error)
        let isRefusal = Recovery.isRefusal(error) || renewing != nil
        // It never played, and new addresses would be just as bad.
        guard isOffline || isRefusal || wasReady, let id = item?.id else { return tryNextWay() }
        guard recovery.next(isOffline: isOffline) == .again else {
            stopRepairing()
            return isOffline ? sayOffline() : giveUp()
        }
        isWaiting = true
        let hasNewVisitor = renewing != nil
        // Old ones may be refused by now.
        let ready = renewing.flatMap { -$0.since.timeIntervalSinceNow < Recovery.patience ? $0.task : nil }
        renewing = nil
        let failed = player.currentItem
        repairing?.cancel()
        // Without sound iOS would freeze an app in the background, until `letGo`.
        stayAwake()
        repairing = Task {
            for turn in 0..<6 {
                if isOffline || turn > 0 { try? await Task.sleep(for: .seconds(turn == 0 ? 1 : 2.5)) }
                guard !Task.isCancelled else { return }
                let task = (turn == 0 ? ready : nil) ?? fresh(id, asSomeoneElse: isRefusal && !(turn == 0 && hasNewVisitor))
                let answer = await task.result
                guard !Task.isCancelled else { return }
                if case .failure(let error) = answer, Problem.isGone(error), turn < 5 { continue }
                repairing = nil
                // Something else was chosen meanwhile, and that plays already.
                guard item?.id == id, player.currentItem === failed else { return }
                // Someone jumped in the video that broke off.
                if startAt == nil, seconds > 0, !isLive { (startAt, isExact) = (seconds, true) }
                switch answer {
                case .success(let loaded): play(loaded)
                case .failure(let error) where Problem.isGone(error): sayOffline()
                case .failure(let error):
                    // What YouTube says helps more than our own words.
                    if ways.isEmpty { problem = error.localizedDescription }
                    tryNextWay()
                }
                return
            }
        }
    }

    private func giveUp() {
        ways = []
        tryNextWay()
    }

    private func sayOffline() {
        isWaiting = false
        problem = Problem.offline.localizedDescription
        letGo()
    }

    /// Only names, no values: what is special about a video that breaks off.
    private static func shape(of reply: Data) -> String {
        guard let all = try? JSONSerialization.jsonObject(with: reply) as? [String: Any] else { return "?" }
        let names = { (key: String) in ((all[key] as? [String: Any])?.keys.sorted() ?? []).joined(separator: ",") }
        let streams = (all["streamingData"] as? [String: Any])?["adaptiveFormats"] as? [[String: Any]]
        let address = (streams?.first?["url"] as? String).flatMap { URLComponents(string: $0) }
        return "status \(names("playabilityStatus")) | streams \(names("streamingData")) | address "
            + (address?.queryItems?.map(\.name).joined(separator: ",") ?? "none")
    }

    /// The last things the player did, for "Copy the player's log". Never leaves the phone by
    /// itself, and has no titles and no addresses.
    @ObservationIgnored private(set) var diary: [String] = []

    func note(_ words: @autoclosure () -> String) {
        let line = "+\(Int(Date().timeIntervalSince(opened) * 1000)) ms: \(words())"
        diary = diary.suffix(299) + [line.replacing(#/(https?|rusttube)://[^\s"'>,]+/#, with: "(address)")]
        #if DEBUG
        FileHandle.standardError.write(Data("[player] \(line)\n".utf8))
        #endif
    }

    /// Saved every few seconds and not only at the end: iOS and people end apps without
    /// a warning.
    private func keepPlace(isLeaving: Bool) {
        // When it broke off, `startAt` knows where.
        guard let item, length > 0, !isLive, startAt == nil || isLeaving else { return }
        savedAt = seconds
        Places.shared.keep(item, at: hasEnded ? length : startAt ?? seconds, of: length, isLeaving: isLeaving)
    }

    // MARK: What comes next

    /// What was put in the queue comes first, then what YouTube suggests.
    var next: Item? {
        if let first = queue.first { return first }
        return endsWithQueue ? nil : page?.next.blocks.flatMap(\.items).first { new in
            // YouTube likes to suggest the last one again, and then two videos would take turns.
            new.kind == .video && !Features.shared.hides(new) && !before.contains { $0.id == new.id }
        }
    }

    private func finish() {
        report(isLast: true)
        if loops, sleep != .end {
            seek(to: 0)
            go()
            return
        }
        hasEnded = true
        if sleep == .end {
            set(.never)
        } else if let next, !queue.isEmpty || Watching.shared.autoplays {
            withAnimation(Motion.spatial) { upNext = next }
            // Nobody can press a button while the screen is off.
            let wait = UIApplication.shared.applicationState == .active ? 5.0 : 0.5
            stayAwake()
            starting = Task {
                try? await Task.sleep(for: .seconds(wait))
                if !Task.isCancelled { playNext() }
            }
        }
    }

    /// Asked for shortly before the end, so that it starts without a wait.
    private func prepareNext() {
        // Once somebody stays with a video: the first one below it is what they most likely tap.
        if hasPicture, isOpen, -opened.timeIntervalSinceNow > 3, Ahead.isAllowed, let next, !next.live, early != next.id {
            early = next.id
            guard Ahead.shared.mayAsk(for: next.id) else { return }
            Task { await YouTube.shared.lookAhead(next.id) }
        }
        guard length > 40, length - seconds < 25, let next, prepared != next.id,
              !queue.isEmpty || Watching.shared.autoplays, !loops, sleep != .end else { return }
        prepared = next.id
        Task { await YouTube.shared.prepare(next.id) }
    }

    func playNext() {
        guard let next, let item else { return stayHere() }
        before = Array((before + [item]).suffix(30))
        start(next, isOpen: isOpen)
    }

    func playPrevious() {
        guard seconds <= 5, let last = before.popLast() else { return seek(to: 0) }
        let current = item
        start(last, isOpen: isOpen)
        // It comes next again.
        if let current, endsWithQueue || !queue.isEmpty { queue.insert(current, at: 0) }
    }

    func stayHere() {
        starting?.cancel()
        letGo()
        withAnimation(Motion.effect) { upNext = nil }
    }

    func add(_ item: Item, first: Bool) {
        guard item.id != self.item?.id else { return }
        queue.removeAll { $0.id == item.id }
        queue.insert(item, at: first ? 0 : queue.count)
        if self.item == nil { start(queue.removeFirst(), isOpen: false) }
    }

    // MARK: Sleep, captions, holding

    func set(_ sleep: Sleep) {
        self.sleep = sleep
        sleeping?.cancel()
        sleepsAt = nil
        guard case .minutes(let minutes) = sleep else { return }
        sleepsAt = Date().addingTimeInterval(Double(minutes) * 60)
        sleeping = Task {
            try? await Task.sleep(for: .seconds(minutes * 60))
            // Gets quieter first, so that the silence doesn't wake anyone.
            for step in stride(from: 1.0, through: 0, by: -0.05) where !Task.isCancelled {
                player.volume = Float(step)
                try? await Task.sleep(for: .milliseconds(200))
            }
            if !Task.isCancelled {
                pause()
                self.sleep = .never
                sleepsAt = nil
            }
            player.volume = 1
        }
    }

    /// Chosen by hand, so the channel keeps it.
    func choose(speed: Float) {
        self.speed = speed
        Features.shared.remember(item?.channel) { $0.speed = Double(speed) }
    }

    func choose(_ caption: Caption?) {
        show(caption)
        Features.shared.remember(item?.channel) { $0.captions = caption?.language ?? "" }
    }

    private func show(_ caption: Caption?) {
        self.caption = caption
        lines = []
        loadSecond()
        guard let caption else { return }
        Task {
            let lines = await YouTube.shared.lines(caption)
            guard self.caption == caption else { return }
            self.lines = lines
            // A track of its own is on its way already.
            if track(in: Features.shared.second) == nil { loadSecond() }
        }
    }

    /// Once for each video: what someone chose for this channel before.
    private func followHabits() {
        guard !hasHabits, caption == nil, !captions.isEmpty, let wish = Features.shared.habit(for: item?.channel)?.captions else { return }
        hasHabits = true
        if !wish.isEmpty, let fits = track(in: wish) { show(fits) }
    }

    private func main(_ language: String) -> String { language.split(separator: "-").first.map(String.init) ?? "" }

    /// Written by a person rather than by a computer.
    private func track(in language: String) -> Caption? {
        let fits = captions.filter { main($0.language) == main(language) }
        return fits.first { $0.language == language && !$0.automatic } ?? fits.first { !$0.automatic } ?? fits.first
    }

    /// The captions that fit best to what is spoken.
    private var spoken: Caption? { caption ?? track(in: language) ?? captions.first }

    /// What is spoken. The captions a computer wrote know it best.
    private var language: String { captions.first { $0.automatic }?.language ?? voice?.language ?? "" }

    /// The own languages and the spoken one first: some videos have fifty.
    var captionChoices: [Caption] {
        let near = Set((Locale.preferredLanguages + [language, Features.shared.second]).map(main).filter { !$0.isEmpty })
        return captions.filter { near.contains(main($0.language)) } + captions.filter { !near.contains(main($0.language)) }
    }

    /// What is on the screen right now, like 1080. With "Automatic" that changes with the internet.
    var shownHeight: Int? {
        guard let size = player.currentItem?.presentationSize, size.height > 0 else { return nil }
        return heights.min { abs($0 - Int(min(size.width, size.height))) < abs($1 - Int(min(size.width, size.height))) }
    }

    /// How much data a minute takes in megabytes, with the sound, and how many pictures a second has.
    func cost(of height: Int) -> (megabytes: Int, fps: Int)? {
        guard let video = loadedVideo?.player, let stream = video.video.first(where: { $0.size == height }) else { return nil }
        return (max((stream.bitrate + (video.audio?.bitrate ?? 0)) * 60 / 8_000_000, 1), stream.fps)
    }

    /// Everything that is said, for searching and the recap.
    func talk() async -> [Line] {
        if caption != nil, !lines.isEmpty { return lines }
        // The captions are only known once the video is.
        for _ in 0..<20 where captions.isEmpty && isWaiting { try? await Task.sleep(for: .milliseconds(250)) }
        guard let spoken else { return [] }
        return await YouTube.shared.lines(spoken)
    }

    func loadSecond() {
        (secondLines, toTranslate, translation, secondFailed) = ([], [], nil, false)
        let wish = Features.shared.second
        guard !wish.isEmpty, let caption, main(caption.language) != wish else { return }
        if let own = track(in: wish) {
            Task {
                let lines = await YouTube.shared.lines(own)
                if self.caption == caption, Features.shared.second == wish { secondLines = lines }
            }
        } else if !lines.isEmpty {
            // What comes next first, and what was said before after that
            let here = startAt ?? seconds
            let cut = lines.firstIndex { $0.end > here } ?? 0
            toTranslate = Array(lines[cut...] + lines[..<cut])
            translation = TranslationSession.Configuration(
                source: Locale.Language(identifier: caption.language), target: Locale.Language(identifier: wish)
            )
        }
    }

    func hear(translated line: Line) {
        // An answer for a video that is gone
        guard toTranslate.contains(where: { $0.start == line.start }), !secondLines.contains(where: { $0.start == line.start }) else { return }
        secondLines.append(line)
    }

    func failTranslating() { secondFailed = true }

    var line: Line? { lines.last { $0.start <= seconds }.flatMap { seconds < $0.end ? $0 : nil } }
    var secondLine: Line? { secondLines.filter { $0.start <= seconds && seconds < $0.end }.max { $0.start < $1.start } }

    // MARK: Silence

    func findPauses() {
        pauses = []
        // Those a computer wrote say when every word ends.
        guard Features.shared.skipsSilence, !isLive, let id = item?.id, let track = captions.first(where: \.automatic) ?? spoken else { return }
        Task {
            let lines = await YouTube.shared.lines(track)
            guard item?.id == id, Features.shared.skipsSilence, let input = try? JSONEncoder().encode(lines) else { return }
            pauses = Core.value(rt_pauses, input) ?? []
            note("found \(pauses.count) pauses")
        }
    }

    private func passQuickly() {
        let isQuiet = !isHeld && speed < 2 && pauses.contains { $0.start <= seconds && seconds < $0.end }
        guard isQuiet != self.isQuiet else { return }
        self.isQuiet = isQuiet
        guard isPlaying, !isHeld else { return }
        player.rate = isQuiet ? 2 : speed
        updateLockScreen()
    }

    /// Kept instead of worked out: what shows it is only made again when it changes.
    private(set) var chapter: Chapter?

    /// Holding never makes it slower.
    var heldSpeed: Float { max(Float(Watching.shared.holdSpeed), speed) }

    /// Faster while a finger rests on the video.
    func hold(_ isHeld: Bool) {
        guard isHeld != self.isHeld, isPlaying || !isHeld else { return }
        withAnimation(Motion.spatialFast) { self.isHeld = isHeld }
        if isPlaying { player.rate = isHeld ? heldSpeed : speed }
        updateLockScreen()
    }

    // MARK: History

    private func startHistory() {
        guard let item, history == nil else { return }
        // With an account YouTube keeps that, if it is wanted.
        if !Account.shared.isSignedIn { Watched.add(item.id) }
        guard let asking else { return }
        let play = String((0..<16).map { _ in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_".randomElement()! })
        let session = Account.shared.session
        Task {
            guard let addresses = await asking.value, let key = try? await session.key(),
                  self.item?.id == item.id, history == nil, Account.shared.keepsHistory, session === Account.shared.session
            else { return }
            history = History(addresses: addresses, play: play, from: seconds)
            await YouTube.shared.report(addresses.started, play: play, from: seconds, seconds: seconds, started: true, key: key)
        }
    }

    /// Once a minute is enough for YouTube to know where to go on.
    private func report(isLast: Bool) {
        guard let history, Account.shared.keepsHistory, isLast || -history.last.timeIntervalSinceNow > 60, seconds > 1 else { return }
        // Said already
        guard abs(seconds - history.from) > 1 else { return }
        self.history?.last = Date()
        self.history?.from = seconds
        let seconds = seconds
        // iOS freezes an app that was left. This asks for the moment the report needs.
        let time = UIApplication.shared.beginBackgroundTask()
        // The last report is on its way when another profile is open already.
        let session = Account.shared.session
        Task {
            if let key = try? await session.key() {
                await YouTube.shared.report(history.addresses.progress, play: history.play, from: history.from, seconds: seconds, started: false, key: key)
            }
            if time != .invalid { UIApplication.shared.endBackgroundTask(time) }
        }
    }

    // MARK: Lock screen

    private func listenToLockScreen() {
        let center = MPRemoteCommandCenter.shared()
        func on(_ command: MPRemoteCommand, _ action: @escaping @MainActor (PlayerModel, MPRemoteCommandEvent) -> Void) {
            command.addTarget { [weak self] event in
                MainActor.assumeIsolated {
                    guard let self, self.item != nil else { return .noActionableNowPlayingItem }
                    action(self, event)
                    return .success
                }
            }
        }
        on(center.playCommand) { model, _ in if model.hasEnded || model.problem != nil { model.toggle() } else { model.go() } }
        on(center.pauseCommand) { model, _ in model.pause() }
        on(center.togglePlayPauseCommand) { model, _ in model.toggle() }
        center.skipForwardCommand.preferredIntervals = [10]
        center.skipBackwardCommand.preferredIntervals = [10]
        on(center.skipForwardCommand) { model, _ in model.skip(10) }
        on(center.skipBackwardCommand) { model, _ in model.skip(-10) }
        on(center.nextTrackCommand) { model, _ in model.playNext() }
        on(center.previousTrackCommand) { model, _ in model.playPrevious() }
        on(center.changePlaybackPositionCommand) { model, event in
            if let event = event as? MPChangePlaybackPositionCommandEvent { model.seek(to: event.positionTime) }
        }
    }

    func updateLockScreen() {
        guard let item else { return }
        // The length can tell how a match ends.
        let isSecret = Features.shared.isSecret(item)
        var info = MPNowPlayingInfoCenter.default().nowPlayingInfo ?? [:]
        info[MPMediaItemPropertyTitle] = Features.shared.title(of: item)
        info[MPMediaItemPropertyArtist] = item.channel?.name
        info[MPMediaItemPropertyPlaybackDuration] = isLive || isSecret ? nil : length
        if isSecret { info[MPMediaItemPropertyArtwork] = nil }
        info[MPNowPlayingInfoPropertyIsLiveStream] = isLive
        info[MPNowPlayingInfoPropertyElapsedPlaybackTime] = seconds
        // While it waits for more, the clock on the lock screen has to wait, too.
        info[MPNowPlayingInfoPropertyPlaybackRate] = player.timeControlStatus == .playing ? Double(player.rate) : 0
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    private func show(_ picture: UIImage) {
        var info = MPNowPlayingInfoCenter.default().nowPlayingInfo ?? [:]
        // iOS asks for the picture on a thread of its own.
        info[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize: picture.size) { @Sendable _ in picture }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }
}

final class PlayerSurface: UIView {
    override class var layerClass: AnyClass { AVPlayerLayer.self }
    var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }
    /// The last picture of a video that starts again, until the new one has its own.
    private var still: CALayer?

    func keep(_ picture: CVPixelBuffer?) {
        still?.removeFromSuperlayer()
        still = nil
        var image: CGImage?
        guard let picture, VTCreateCGImageFromCVPixelBuffer(picture, options: nil, imageOut: &image) == noErr, let image else { return }
        let new = CALayer()
        (new.contents, new.contentsGravity, new.frame) = (image, .resizeAspect, bounds)
        layer.addSublayer(new)
        still = new
    }

    /// It has another size.
    var resized: () -> Void = {}

    override func layoutSubviews() {
        super.layoutSubviews()
        still?.frame = bounds
        resized()
    }
}

struct PlayerPicture: UIViewRepresentable {
    func makeUIView(context: Context) -> PlayerSurface { PlayerModel.shared.surface }
    func updateUIView(_ view: PlayerSurface, context: Context) {}
}
