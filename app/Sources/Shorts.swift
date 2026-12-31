// The Shorts tab: one short fills the screen, a swipe brings the next. It is only there
// for people who turned it on.

import AVFoundation
import Combine
import Observation
import SwiftUI

@MainActor @Observable
final class ShortsModel {
    static let shared = ShortsModel()

    private(set) var items: [Item] = []
    private(set) var problem: String?
    /// The one that plays, and why it does not.
    private(set) var item: Item?
    private(set) var itemProblem: String?
    private(set) var pages: [String: Watch] = [:]
    /// What the account thinks of each short and its channel.
    private(set) var standings: [String: Standing] = [:]
    private(set) var hasPicture = false
    private(set) var isPaused = false
    /// How far it is, from 0 to 1.
    private(set) var share = 0.0

    @ObservationIgnored private(set) var surface = PlayerSurface()
    /// Behind it, with the first picture of the next one.
    @ObservationIgnored private var spareSurface = PlayerSurface()
    /// Both of them. It moves into the page that is open.
    @ObservationIgnored let stage = UIView()
    /// One plays, the other one has the next short ready.
    @ObservationIgnored private var player = AVPlayer()
    @ObservationIgnored private var spare = AVPlayer()
    @ObservationIgnored private var buffered: Buffered?
    @ObservationIgnored private var buffering: Task<Void, Never>?
    @ObservationIgnored private var opened: Opened?
    @ObservationIgnored private let sharpness = Sharpness()
    @ObservationIgnored private var loaded: Loaded?
    /// Nothing but the chosen height is loaded, see `insist`.
    @ObservationIgnored private var insists = false
    /// Every quality this short has.
    private(set) var streams: [Stream] = []
    /// What is on the screen right now, like 1080.
    private(set) var shownHeight: Int?
    @ObservationIgnored private var opening: Task<Void, Never>?
    @ObservationIgnored private var asking: Task<HistoryAddresses?, Never>?
    @ObservationIgnored private var play = ""
    @ObservationIgnored private var token: String?
    @ObservationIgnored private var isLoading = false
    @ObservationIgnored private var isActive = false
    /// The screen that shows it. There can be two, the tab and one opened from a list.
    @ObservationIgnored private var owner: UUID?
    /// Grows when the list starts anew, so that late answers are dropped.
    @ObservationIgnored private var round = 0
    @ObservationIgnored private var watching: Set<AnyCancellable> = []
    @ObservationIgnored private var failing: Set<AnyCancellable> = []
    /// How often this one broke off already, and the work to bring it back.
    @ObservationIgnored private var recovery = Recovery()
    @ObservationIgnored private var repairing: Task<Void, Never>?
    /// New addresses, asked for as soon as the server refuses the old ones. What is loaded
    /// already plays on meanwhile.
    @ObservationIgnored private var renewing: (task: Task<Loaded, Error>, since: Date)?
    /// Where it really was, also after it failed.
    @ObservationIgnored private var seconds = 0.0
    /// When it was swiped to, for the times in the log.
    @ObservationIgnored private var openedAt = Date()
    /// The last picture of a short that broke off, until it goes on.
    private(set) var still: CGImage?
    var isSounding: Bool { player.timeControlStatus != .paused }

    /// The next short, with its start loaded in `spare`.
    private struct Buffered {
        var id: String
        var opened: Opened
        var loaded: Loaded
        /// The height that was chosen then, 0 for automatic.
        var chosen: Int
    }

    private func time(_ words: String) { PlayerModel.shared.note("short, \(Int(-openedAt.timeIntervalSinceNow * 1000)) ms: \(words)") }

    private init() {
        for (one, its) in [(surface, player), (spareSurface, spare)] {
            one.playerLayer.player = its
            one.playerLayer.videoGravity = .resizeAspect
            one.frame = stage.bounds
            one.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            stage.addSubview(one)
            one.resized = { [weak self, weak one] in
                guard let self, one === surface else { return }
                fit()
                fitToLimit()
            }
            one.playerLayer.publisher(for: \.isReadyForDisplay).receive(on: RunLoop.main).sink { [weak self, weak one] isReady in
                guard let self, one === surface else { return }
                shows(isReady)
            }.store(in: &watching)
        }
        spareSurface.isHidden = true
        sharpness.note = { PlayerModel.shared.note("short " + $0) }
        sharpness.missed = { [weak self] in self?.insist() }
        watch(player)
        watch(spare)
        NotificationCenter.default.publisher(for: AVPlayerItem.didPlayToEndTimeNotification).receive(on: RunLoop.main).sink { [weak self] message in
            // Again from the start, as people know it from Shorts.
            guard let self, message.object as? AVPlayerItem === player.currentItem, player.currentItem != nil else { return }
            seconds = 0
            player.seek(to: .zero, toleranceBefore: .zero, toleranceAfter: .zero)
            if isActive, !isPaused { player.play() }
        }.store(in: &watching)
    }

    private func shows(_ isReady: Bool) {
        guard isReady != hasPicture else { return }
        if isReady {
            fit()
            time("shows the first picture")
        }
        withAnimation(Motion.effect) { hasPicture = isReady }
        guard isReady else { return }
        still = nil
        bufferNext()
    }

    private func measured(_ size: CGSize?) {
        let lines = size.map { Int(min($0.width, $0.height)) } ?? 0
        let height = lines > 0 ? streams.map(\.size).min { abs($0 - lines) < abs($1 - lines) } : nil
        if height != shownHeight { withAnimation(Motion.effect) { shownHeight = height } }
    }

    /// What it tells only counts while it is the one that plays.
    private func watch(_ one: AVPlayer) {
        one.publisher(for: \.currentItem?.presentationSize).receive(on: RunLoop.main).sink { [weak self, weak one] size in
            guard let self, one === player else { return }
            measured(size)
        }.store(in: &watching)
        one.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 4), queue: .main) { [weak self, weak one] time in
            MainActor.assumeIsolated {
                guard let self, one === self.player, let item = self.player.currentItem, item.status == .readyToPlay else { return }
                if time.seconds > 0 { self.seconds = time.seconds }
                let length = item.duration.seconds
                guard length.isFinite, length > 0 else { return }
                self.share = min(time.seconds / length, 1)
            }
        }
    }

    /// A tall one fills a tall screen. Where too much would be cut off it is shown whole.
    private func fit() {
        guard let size = player.currentItem?.presentationSize, size.height > 0 else { return }
        let room = surface.bounds.size
        let ratio = size.width / size.height
        let fills = ratio < 0.65 && room.height > 0 && ratio / (room.width / room.height) > 0.8
        surface.playerLayer.videoGravity = fills ? .resizeAspectFill : .resizeAspect
    }

    // MARK: The list

    /// The first call gets one short, and everything after it follows from that one.
    func more() {
        guard !isLoading else { return }
        isLoading = true
        problem = nil
        let mine = round
        let session = Account.shared.session
        Task {
            defer { if mine == round { isLoading = false } }
            do {
                var added = 0
                for _ in 0..<3 where added < 3 {
                    let key = Account.shared.isSignedIn ? try? await session.key() : nil
                    let feed = try await YouTube.shared.shorts(token, after: token == nil ? items.last?.id : nil, key: key)
                    guard mine == round else { return }
                    let known = Set(items.map(\.id))
                    let new = feed.blocks.flatMap(\.items).filter { !known.contains($0.id) }
                    token = feed.more
                    items += new
                    added += new.count
                    if new.isEmpty, token == nil { break }
                }
                if items.isEmpty { problem = "YouTube has no Shorts right now." }
                bufferNext()
            } catch {
                if mine == round, items.isEmpty { problem = error.localizedDescription }
            }
        }
    }

    /// After signing in or out other Shorts fit.
    func startAnew() {
        round += 1
        leave()
        dropBuffered()
        (items, item, token, isLoading, standings) = ([], nil, nil, false, [:])
    }

    /// Another profile is open.
    func leaveProfile() {
        startAnew()
        (pages, problem) = ([:], nil)
    }

    /// Starts with one from a list, and goes on with what fits to it.
    func begin(with first: Item) {
        startAnew()
        items = [first]
        more()
    }

    // MARK: Playing

    func open(_ id: String?) {
        guard let id, id != item?.id, let place = items.firstIndex(where: { $0.id == id }) else { return }
        let isSwipe = item != nil
        leave()
        item = items[place]
        openedAt = Date()
        isPaused = false
        if isSwipe { ShortsBreak.shared.swiped() }
        opening = Task {
            async let page: Void = learn(id)
            do {
                let loaded = try await YouTube.shared.player(id)
                guard !Task.isCancelled, item?.id == id else { return }
                time("knows the video")
                start(loaded)
            } catch {
                guard !Task.isCancelled, item?.id == id else { return }
                time("got no video")
                itemProblem = error.localizedDescription
            }
            await page
        }
        // The next two are ready before the finger moves.
        for next in items.dropFirst(place + 1).prefix(2) { Task { await YouTube.shared.prepare(next.id) } }
        if place >= items.count - 4 { more() }
    }

    private func learn(_ id: String) async {
        let session = Account.shared.session
        if pages[id] == nil, let page = try? await YouTube.shared.page(id), session === Account.shared.session { withAnimation(Motion.effect) { pages[id] = page } }
        guard session === Account.shared.session, Account.shared.isSignedIn, standings[id]?.subscribed == nil, let key = try? await session.key() else { return }
        // Without a history YouTube doesn't get to know which one is open.
        let found = await YouTube.shared.standing(Account.shared.keepsHistory ? id : nil, channel: pages[id]?.channel?.id, key: key)
        // Someone can have liked it before the answer came.
        guard let found, session === Account.shared.session else { return }
        let mine = standings[id]
        withAnimation(Motion.effect) { standings[id] = Standing(subscribed: mine?.subscribed ?? found.subscribed, opinion: mine?.opinion ?? found.opinion) }
    }

    /// The height that is chosen, or the next smaller one this short has. Nothing for automatic.
    var chosenHeight: Int? { chosen(of: streams) }

    private func chosen(of streams: [Stream]) -> Int? {
        let wanted = Watching.shared.shortsHeight
        guard wanted > 0 else { return nil }
        return streams.map(\.size).filter { $0 <= wanted }.max() ?? streams.map(\.size).min()
    }

    /// The screen, or what someone wants, is another one. It changes while the short plays.
    func fitToLimit() {
        guard player.currentItem != nil else { return }
        let new = wish()
        guard insists, new.chosen != sharpness.wish.chosen else { return sharpness.change(new) }
        // The list of this one has nothing else.
        insists = false
        startAgain()
    }

    /// The internet looks too slow for the height that was chosen, see `PlayerModel.insist`.
    private func insist() {
        guard !insists, repairing == nil, renewing == nil else { return }
        insists = true
        startAgain()
    }

    private func startAgain() {
        guard let loaded, repairing == nil else { return }
        still = opened?.still() ?? still
        // iOS pauses it for a call, or when the headphones are gone. Then it must not go on aloud.
        let hasStopped = player.timeControlStatus == .paused
        start(loaded, at: seconds)
        if hasStopped { player.pause() }
    }

    /// The start of the next one, as soon as this one plays. YouTube isn't asked for more: the
    /// addresses are there already.
    private func bufferNext() {
        guard hasPicture, Watching.shared.startsSooner, !Watching.shared.isSaving, isActive, let id = item?.id,
              let place = items.firstIndex(where: { $0.id == id }), items.indices.contains(place + 1) else { return }
        let next = items[place + 1].id
        guard buffered?.id != next else { return }
        buffering?.cancel()
        buffering = Task {
            guard !(await YouTube.shared.isResting), let loaded = try? await YouTube.shared.player(next) else { return }
            guard !Task.isCancelled, isActive, item?.id == id, !loaded.player.live else { return }
            let wish = self.wish(for: loaded.player.video)
            let first = self.first(of: loaded, wish)
            guard let new = Opened(loaded, first: first), new.isOurs else { return }
            // Only the start. The rest is loaded when it plays.
            new.item.preferredForwardBufferDuration = 3
            let side = Quality.side(wish.chosen > 0 ? wish.chosen : wish.most, loaded.player.video)
            new.item.preferredMaximumResolution = CGSize(width: side, height: side)
            // It must not play by itself.
            spare.pause()
            spare.replaceCurrentItem(with: new.item)
            buffered = Buffered(id: next, opened: new, loaded: loaded, chosen: wish.chosen)
        }
    }

    private func dropBuffered() {
        buffering?.cancel()
        guard buffered != nil else { return }
        spare.replaceCurrentItem(with: nil)
        buffered = nil
    }

    private func first(of loaded: Loaded, _ wish: Sharpness.Wish) -> Int? {
        wish.chosen > 0 ? wish.chosen : Quality.first(of: loaded.player, most: wish.most)?.size
    }

    private func wish() -> Sharpness.Wish { wish(for: streams) }

    private func wish(for streams: [Stream]) -> Sharpness.Wish {
        // A short is over soon, and most of them are left before that.
        let ahead = Watching.shared.fitsScreen ? 20.0 : 0
        if let chosenHeight = chosen(of: streams) { return Sharpness.Wish(chosen: chosenHeight, ahead: ahead) }
        // Mobile data can have a limit for everything.
        var most = Watching.shared.usualLimit ?? 0
        if Watching.shared.fitsScreen, !streams.isEmpty {
            // It fills the screen, so its short side is as wide as that. A tenth less isn't seen.
            let screen = Turning.screen
            let wide = min(screen.bounds.width, screen.bounds.height) * screen.scale
            let sizes = streams.map(\.size).sorted()
            let useful = sizes.first { Double($0) >= wide * 0.9 } ?? sizes[sizes.count - 1]
            most = most > 0 ? min(most, useful) : useful
        }
        return Sharpness.Wish(most: most, ahead: ahead, saves: Watching.shared.isMobile && Watching.shared.fitsScreen)
    }

    private func start(_ loaded: Loaded, at place: Double = 0) {
        self.loaded = loaded
        streams = loaded.player.video
        let wish = self.wish()
        let first = self.first(of: loaded, wish)
        // Not after it broke off, and only with the same addresses.
        let ready = buffered.flatMap { ready in
            ready.id == item?.id && ready.chosen == wish.chosen && ready.loaded.reply == loaded.reply && place == 0 && !insists
                && ready.opened.item.status != .failed && !Recovery.isRefused(ready.opened.item) ? ready.opened : nil
        }
        guard let new = ready ?? Opened(loaded, first: first, only: insists && wish.chosen > 0 ? wish.chosen : nil) else {
            itemProblem = "This short can't be played right now."
            return
        }
        opened = new
        if ready != nil {
            time("was ready")
            buffered = nil
            (player, spare) = (spare, player)
            (surface, spareSurface) = (spareSurface, surface)
        } else {
            dropBuffered()
        }
        // A failed one has no time that goes on, so nobody else would notice.
        failing = []
        new.item.publisher(for: \.status).receive(on: DispatchQueue.main).sink { [weak self] status in
            if status == .failed { self?.repair(new.item, after: new.item.error) }
        }.store(in: &failing)
        for sign in Recovery.signs {
            NotificationCenter.default.publisher(for: sign, object: new.item).receive(on: DispatchQueue.main).sink { [weak self] _ in
                guard let self, player.currentItem === new.item, Recovery.isRefused(new.item) else { return }
                renew(new.item)
                let isDry = player.timeControlStatus == .waitingToPlayAtSpecifiedRate || sign == AVPlayerItem.playbackStalledNotification
                guard isDry, new.item.status == .readyToPlay else { return }
                // Before Apple's player goes back.
                player.pause()
                repair(new.item, after: nil)
            }.store(in: &failing)
        }
        NotificationCenter.default.publisher(for: AVPlayerItem.failedToPlayToEndTimeNotification, object: new.item)
            .receive(on: DispatchQueue.main).sink { [weak self] message in
                self?.repair(new.item, after: message.userInfo?[AVPlayerItemFailedToPlayToEndTimeErrorKey] as? Error)
            }.store(in: &failing)
        // To the exact picture. Left to itself iOS takes one it can start with more easily, and
        // that is some seconds earlier.
        if place > 0.1 { new.item.seek(to: CMTime(seconds: place, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero, completionHandler: nil) }
        sharpness.follow(new.item, in: player, loaded.player, isOurs: new.isOurs, wish: wish)
        if ready != nil {
            (surface.isHidden, spareSurface.isHidden) = (false, true)
            measured(new.item.presentationSize)
            // The layer doesn't tell again what it knows already.
            shows(surface.playerLayer.isReadyForDisplay)
        } else {
            player.replaceCurrentItem(with: new.item)
        }
        if asking == nil { askAccount() }
        if isActive { go() }
    }

    private func fresh(_ id: String, asSomeoneElse: Bool) -> Task<Loaded, Error> {
        Task {
            if asSomeoneElse { await YouTube.shared.changeVisitor() } else { await YouTube.shared.forget(id) }
            return try await YouTube.shared.player(id)
        }
    }

    private func renew(_ broken: AVPlayerItem) {
        guard player.currentItem === broken, let id = item?.id, repairing == nil, renewing == nil else { return }
        PlayerModel.shared.note("short was refused, asks for new addresses")
        renewing = (fresh(id, asSomeoneElse: true), Date())
    }

    /// It broke off in the middle. It goes on at the same picture, with new addresses.
    private func repair(_ broken: AVPlayerItem, after error: Error?) {
        guard player.currentItem === broken, repairing == nil, let id = item?.id else { return }
        // One failure can be told twice.
        failing = []
        let isOffline = Problem.isOffline(error)
        let ready = renewing.flatMap { -$0.since.timeIntervalSinceNow < Recovery.patience ? $0.task : nil }
        renewing = nil
        let now = broken.currentTime().seconds
        let place = now.isFinite && now > 0 ? now : seconds
        PlayerModel.shared.note("short broke off at \(place)")
        guard recovery.next(isOffline: isOffline) == .again else {
            itemProblem = isOffline ? Problem.offline.localizedDescription : "This short can't be played right now."
            return
        }
        still = opened?.still() ?? still
        repairing = Task {
            for turn in 0..<4 {
                if isOffline || turn > 0 { try? await Task.sleep(for: .seconds(turn == 0 ? 1 : 2.5)) }
                guard !Task.isCancelled else { return }
                let answer = await ((turn == 0 ? ready : nil) ?? fresh(id, asSomeoneElse: !isOffline)).result
                guard !Task.isCancelled, item?.id == id else { return }
                switch answer {
                case .success(let loaded):
                    repairing = nil
                    PlayerModel.shared.note("short goes on at \(place)")
                    start(loaded, at: place)
                    return
                case .failure(let error):
                    // After taking the app for a bot YouTube isn't asked again.
                    if !Problem.isBot(error), Problem.isGone(error) || turn == 0, turn < 3 { continue }
                    repairing = nil
                    itemProblem = error.localizedDescription
                    return
                }
            }
        }
    }

    private func go() {
        guard !isPaused, !ShortsBreak.shared.isInTheWay, player.currentItem != nil else { return }
        // Two sounds at once help nobody.
        PlayerModel.shared.makeRoom()
        try? AVAudioSession.sharedInstance().setActive(true)
        player.play()
    }

    /// Only plays while someone can see it.
    func set(active: Bool, by screen: UUID) {
        guard active || owner == screen else { return }
        owner = active ? screen : nil
        guard active != isActive else { return }
        isActive = active
        guard !active else {
            go()
            bufferNext()
            return
        }
        player.pause()
        dropBuffered()
        // The music of another app may go on.
        Task {
            try? await Task.sleep(for: .milliseconds(600))
            guard !isActive, PlayerModel.shared.item == nil else { return }
            Task.detached(priority: .utility) { try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) }
        }
    }

    /// After the question about a break.
    func goOn() {
        isPaused = false
        if isActive { go() }
    }

    /// Somebody else wants to be heard.
    func giveWay() {
        guard !isPaused else { return }
        withAnimation(Motion.spatialFast) { isPaused = true }
        player.pause()
    }

    func toggle() {
        if itemProblem != nil { return retry() }
        // iOS paused it, for example because the headphones were pulled out.
        let hasStopped = !isPaused && player.currentItem != nil && player.timeControlStatus == .paused
        if hasStopped { return go() }
        withAnimation(Motion.spatialFast) { isPaused.toggle() }
        if isPaused { player.pause() } else { go() }
    }

    func retry() {
        guard let id = item?.id else { return }
        Task {
            await YouTube.shared.askAgain()
            await YouTube.shared.forget(id)
            guard item?.id == id else { return }
            leave()
            item = nil
            open(id)
        }
    }

    /// The phone is on another network, and there YouTube may answer. A short that plays stays as it is.
    func networkChanged() {
        dropBuffered()
        // Paused means that the small player is heard.
        if isActive, itemProblem != nil, !isPaused { return retry() }
        bufferNext()
    }

    private func leave() {
        report()
        opening?.cancel()
        repairing?.cancel()
        (repairing, renewing, recovery, seconds, still) = (nil, nil, Recovery(), 0, nil)
        failing = []
        sharpness.stop()
        player.pause()
        player.replaceCurrentItem(with: nil)
        (streams, loaded, insists) = ([], nil, false)
        (opened, asking, itemProblem, share, hasPicture) = (nil, nil, nil, 0, false)
    }

    // MARK: The account

    func think(_ opinion: String) {
        guard let id = item?.id else { return }
        let before = standings[id]
        withAnimation(Motion.spatialFast) { standings[id] = Standing(subscribed: before?.subscribed, opinion: opinion) }
        let session = Account.shared.session
        Task {
            do {
                try await YouTube.shared.like(id, opinion, key: session.key())
            } catch {
                if session === Account.shared.session { standings[id] = before }
            }
        }
    }

    func subscribe(_ on: Bool) {
        guard let id = item?.id, let channel = pages[id]?.channel?.id else { return }
        let before = standings[id]
        withAnimation(Motion.spatialFast) { standings[id] = Standing(subscribed: on, opinion: before?.opinion) }
        let session = Account.shared.session
        Task {
            do {
                try await YouTube.shared.subscribe(to: channel, on, key: session.key())
                guard session === Account.shared.session else { return }
                if let whole = pages[id]?.channel { Subscribed.shared.changed(whole, isSubscribed: on) }
                PlayerModel.shared.heard(channel, isSubscribed: on)
                heard(channel, isSubscribed: on)
            } catch {
                if session === Account.shared.session { standings[id] = before }
            }
        }
    }

    /// Someone changed it on the channel's page or below a video.
    func heard(_ channel: String, isSubscribed: Bool) {
        for (id, page) in pages where page.channel?.id == channel { standings[id]?.subscribed = isSubscribed }
    }

    /// Counts for the history and the next Shorts, if the person has a history.
    private func askAccount() {
        guard let id = item?.id, Account.shared.isSignedIn, Account.shared.keepsHistory else { return }
        let play = String((0..<16).map { _ in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_".randomElement()! })
        self.play = play
        let session = Account.shared.session
        asking = Task {
            guard let key = try? await session.key(), let addresses = await YouTube.shared.historyAddresses(id, key: key) else { return nil }
            await YouTube.shared.report(addresses.started, play: play, from: 0, seconds: 0, started: true, key: key)
            return addresses
        }
    }

    private func report() {
        let seconds = player.currentTime().seconds
        guard let asking, Account.shared.keepsHistory, seconds.isFinite, seconds > 1 else { return }
        let play = play
        let session = Account.shared.session
        Task {
            guard let addresses = await asking.value, let key = try? await session.key() else { return }
            await YouTube.shared.report(addresses.progress, play: play, from: 0, seconds: seconds, started: false, key: key)
        }
    }
}

struct ShortsScreen: View {
    var tab: Router.Tab
    /// Opened from a list, not the tab itself.
    var isPushed = false
    @State private var model = ShortsModel.shared
    @State private var router = Router.shared
    @State private var main = PlayerModel.shared
    @State private var account = Account.shared
    @State private var current: String?
    /// Swiped to and not opened yet.
    @State private var next: String?
    @State private var id = UUID()
    @Environment(\.scenePhase) private var phase
    @Environment(\.bottomRoom) private var bottomRoom

    private var isShown: Bool {
        let path = router.paths[tab] ?? []
        return router.tab == tab && (isPushed ? path.last == .shorts : path.isEmpty) && !(main.item != nil && main.isOpen)
    }

    private var isActive: Bool { phase == .active && isShown }

    var body: some View {
        GeometryReader { safe in
            let room = bottomRoom + safe.safeAreaInsets.bottom
            GeometryReader { area in
                if model.items.isEmpty {
                    Waiting(problem: model.problem) { model.more() }.frame(width: area.size.width, height: area.size.height)
                } else {
                    Pager(items: model.items, current: $current, height: area.size.height, isShown: isShown, atEnd: { model.more() }) { item in
                        ShortPage(item: item, isShown: isShown, width: area.size.width, room: room, sides: safe.safeAreaInsets)
                            .frame(width: area.size.width, height: area.size.height)
                            .clipped()
                    }
                    .frame(width: area.size.width, height: area.size.height)
                    .clipped()
                }
            }
            .ignoresSafeArea()
        }
        // A keyboard that is still going away would squeeze the video.
        .ignoresSafeArea(.keyboard)
        .background(Color.black.ignoresSafeArea())
        // A video is dark in light mode, too.
        .environment(\.palette, ThemeStore.shared.dark)
        .environment(\.colorScheme, .dark)
        .onChange(of: isActive, initial: true) {
            // The other screen may have gone on.
            if isActive, next == nil, let playing = model.item?.id { current = playing }
            model.set(active: isActive, by: id)
            // The list may have come while another tab was open.
            if isActive { model.open(current) }
        }
        .onDisappear { model.set(active: false, by: id) }
        .onChange(of: model.items.isEmpty, initial: true) { if model.items.isEmpty { model.more() } }
        .onChange(of: model.items.first?.id, initial: true) {
            if current == nil || !model.items.contains(where: { $0.id == current }) { current = model.items.first?.id }
        }
        .onChange(of: current, initial: true) {
            Smooth.shared.keep()
            guard isShown else { return }
            // The old one plays on while it slides away, instead of turning into a still picture.
            let wanted = current
            guard model.item != nil else { return model.open(wanted) }
            next = wanted
            Task {
                try? await Task.sleep(for: .milliseconds(140))
                // Also when another tab came in between, or coming back would show the one before.
                if next == wanted { next = nil }
                if wanted == current { model.open(wanted) }
            }
        }
        .onChange(of: account.isSignedIn) { model.startAnew() }
        // Whoever starts a video in the small player wants to hear that one.
        .onChange(of: main.isPlaying) { if main.isPlaying, isActive { model.giveWay() } }
    }
}

/// One page after the other. Where a page is comes from its number and the finger alone, so
/// it can never rest between two, as iOS's own scrolling sometimes did.
private struct Pager<Page: View>: View {
    var items: [Item]
    @Binding var current: String?
    var height: CGFloat
    var isShown: Bool
    /// The next ones didn't come yet.
    var atEnd: () -> Void
    @ViewBuilder var page: (Item) -> Page
    @State private var drag: CGFloat = 0
    /// Goes back by itself, also when iOS takes the finger away.
    @GestureState private var isDragging = false

    private var place: Int { items.firstIndex { $0.id == current } ?? 0 }

    var body: some View {
        let place = place
        ZStack {
            // The neighbours are there already, everything else would only cost memory.
            ForEach(Array(items.enumerated().dropFirst(max(place - 1, 0)).prefix(place == 0 ? 2 : 3)), id: \.element.id) { number, item in
                page(item)
                    .offset(y: CGFloat(number - place) * height + drag)
                    .transition(.identity)
                    .accessibilityHidden(number != place)
            }
        }
        .contentShape(Rectangle())
        .highPriorityGesture(pull)
        .onChange(of: isDragging) { if !isDragging, drag != 0 { go(0) } }
        // Another tab in the middle of a swipe: nobody sees it, so it is back in its place at once.
        .onChange(of: isShown) { drag = 0 }
        .accessibilityScrollAction { edge in go(edge == .top ? -1 : 1) }
    }

    private var pull: some Gesture {
        DragGesture(minimumDistance: 10, coordinateSpace: .global)
            .updating($isDragging) { _, isDragging, _ in isDragging = true }
            .onChanged { touch in
                guard isShown, abs(touch.translation.height) > abs(touch.translation.width) || drag != 0 else { return }
                Smooth.shared.keep()
                let isEdge = touch.translation.height > 0 ? place == 0 : place >= items.count - 1
                // The animation goes on with the speed of the finger.
                var move = Transaction()
                move.tracksVelocity = true
                withTransaction(move) { drag = touch.translation.height * (isEdge ? 0.3 : 1) }
            }
            .onEnded { touch in
                guard drag != 0 else { return }
                // Where the finger was going counts more than where it stopped.
                let end = touch.predictedEndTranslation.height
                go(end < -height * 0.3 ? 1 : end > height * 0.3 ? -1 : 0)
            }
    }

    private func go(_ by: Int) {
        Smooth.shared.keep()
        if by > 0, place >= items.count - 1 { atEnd() }
        let next = min(max(place + by, 0), max(items.count - 1, 0))
        withAnimation(Motion.isOff ? .linear(duration: 0) : .spring(Spring(mass: 1, stiffness: 300, damping: 34))) {
            drag = 0
            if items.indices.contains(next) { current = items[next].id }
        }
    }
}

private struct ShortPage: View {
    var item: Item
    var isShown: Bool
    var width: CGFloat
    /// What the dock covers.
    var room: CGFloat
    /// The clock and the camera of an iPhone Duo are at a side.
    var sides: EdgeInsets
    @State private var model = ShortsModel.shared
    @State private var account = Account.shared
    @State private var showsComments = false
    @State private var liked: LikeBurst.Burst?
    /// The first of maybe two taps.
    @State private var waiting: Task<Void, Never>?
    @State private var likedAt = Date.distantPast
    @Environment(\.palette) private var palette

    private var isCurrent: Bool { isShown && model.item?.id == item.id }
    private var page: Watch? { model.pages[item.id] }

    var body: some View {
        ZStack {
            Color.black
            Group {
                if isCurrent, !model.hasPicture, let still = model.still {
                    // Not the preview again: that would look as if it started anew.
                    Image(decorative: still, scale: 1).resizable()
                        .aspectRatio(contentMode: model.surface.playerLayer.videoGravity == .resizeAspectFill ? .fill : .fit)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else if !(isCurrent && model.hasPicture) {
                    Picture(address: item.thumbnail, width: width * 2)
                }
                if isCurrent { ShortPicture() }
            }
            .clipShape(UnevenRoundedRectangle(bottomLeadingRadius: 28, bottomTrailingRadius: 28, style: .continuous))
            .padding(.bottom, room - 8)
            if isCurrent, model.itemProblem == nil, !model.hasPicture { Loader(size: 56) }
            LinearGradient(colors: [.clear, .black.opacity(0.7)], startPoint: .center, endPoint: .bottom)
                .padding(.bottom, room - 8)
                .allowsHitTesting(false)
            Color.clear.contentShape(Rectangle()).onTapGesture(coordinateSpace: .local) { place in if isCurrent { tap(at: place) } }
                .accessibilityLabel(model.isPaused ? "Play" : "Pause")
                .accessibilityAddTraits(.isButton)
            if isCurrent, model.isPaused, model.itemProblem == nil {
                Image(systemName: "play.fill")
                    .font(.system(size: 34, weight: .semibold))
                    .foregroundStyle(palette[.onPrimaryContainer])
                    .frame(width: 84, height: 84)
                    .paper(palette[.primaryContainer], in: RoundedRectangle(cornerRadius: 28, style: .continuous), tint: 0.3)
                    .transition(.scale(scale: 0.5).combined(with: .opacity))
                    .allowsHitTesting(false)
            }
            LikeBurst(burst: liked)
            VStack(spacing: 12) {
                HStack(alignment: .bottom, spacing: 12) {
                    VStack(alignment: .leading, spacing: 12) {
                        if isCurrent, let problem = model.itemProblem { trouble(problem).frame(maxWidth: .infinity, maxHeight: .infinity) }
                        words.layoutPriority(1)
                    }
                    buttons
                }
                Capsule().fill(.white.opacity(0.3)).frame(height: 3)
                    .overlay(alignment: .leading) {
                        GeometryReader { area in Capsule().fill(palette[.primary]).frame(width: area.size.width * (isCurrent ? model.share : 0)) }
                    }
            }
            .padding(.leading, sides.leading + 16)
            .padding(.trailing, sides.trailing + 16)
            .padding(.top, sides.top + 8)
            .padding(.bottom, room + 8)
            .frame(maxHeight: .infinity, alignment: .bottom)
        }
        .foregroundStyle(.white)
    }

    /// Why nothing plays, between the clock, the words and the buttons. A tap tries again, like
    /// everywhere on a short.
    private func trouble(_ problem: String) -> some View {
        VStack(spacing: 14) {
            Text(said(problem)).font(.words).foregroundStyle(palette[.onSurface]).multilineTextAlignment(.center).minimumScaleFactor(0.5)
            Button("Try again") { model.retry() }.buttonStyle(MaterialButton(look: .filled))
        }
        .padding(20)
        .paper(palette[.surfaceContainer], in: RoundedRectangle(cornerRadius: 28, style: .continuous))
    }

    /// Once pauses, twice likes. Pausing waits a moment for the second tap, or the sound would
    /// stop for every like.
    private func tap(at place: CGPoint) {
        guard Watching.shared.likesShortsByTap, account.isSignedIn, model.itemProblem == nil else { return model.toggle() }
        // A third and a fourth tap mean the same.
        if waiting != nil || -likedAt.timeIntervalSinceNow < 0.4 {
            waiting?.cancel()
            (waiting, likedAt) = (nil, Date())
            liked = LikeBurst.Burst(place: place)
            if model.standings[item.id]?.opinion != "like" { model.think("like") }
            return
        }
        waiting = Task {
            try? await Task.sleep(for: .seconds(0.24))
            guard !Task.isCancelled else { return }
            waiting = nil
            if isCurrent { model.toggle() }
        }
    }

    private var words: some View {
        VStack(alignment: .leading, spacing: 10) {
            if let channel = page?.channel ?? item.channel {
                HStack(spacing: 10) {
                    Button { Router.shared.show(.channel(channel)) } label: {
                        HStack(spacing: 10) {
                            Avatar(channel: channel, size: 36)
                            Text(channel.name).font(.label).lineLimit(1)
                        }
                    }
                    .buttonStyle(Soft())
                    // Known once its page is there
                    .disabled(channel.id == nil)
                    if let subscribed = model.standings[item.id]?.subscribed {
                        Button { model.subscribe(!subscribed) } label: {
                            Text(subscribed ? "Subscribed" : "Subscribe")
                                .font(.google(13, .semibold, like: .caption))
                                .foregroundStyle(subscribed ? .white : .black)
                                .padding(.horizontal, 14)
                                .frame(height: 34)
                                .paper(subscribed ? .white.opacity(0.25) : .white, in: Capsule(), tint: subscribed ? 0.1 : 0.9, presses: true)
                        }
                        .buttonStyle(Soft(scale: 0.9))
                        .fixedSize()
                    }
                }
            }
            Text(Features.shared.isOn(.spoilers) && Features.shared.isSecret(page?.channel ?? item.channel) ? said("Title hidden, no spoilers") : page?.title ?? item.title)
                .font(.words)
                .lineLimit(2)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var buttons: some View {
        let opinion = model.standings[item.id]?.opinion
        return VStack(spacing: 14) {
            if account.isSignedIn {
                button(opinion == "like" ? "hand.thumbsup.fill" : "hand.thumbsup", page?.likes ?? "Like", "Like") {
                    model.think(opinion == "like" ? "none" : "like")
                }
                button(opinion == "dislike" ? "hand.thumbsdown.fill" : "hand.thumbsdown", "Dislike", "Dislike") {
                    model.think(opinion == "dislike" ? "none" : "dislike")
                }
            }
            if page?.comments != nil {
                button("text.bubble", "Comments", "Comments") { showsComments = true }
                    .commentsSheet($showsComments, video: item.id, token: page?.comments)
            }
            if isCurrent, !model.streams.isEmpty { quality.transition(.scale(scale: 0.5).combined(with: .opacity)) }
            if let url = URL(string: "https://youtube.com/shorts/\(item.id)") {
                ShareLink(item: url) { label("square.and.arrow.up", "Share") }.buttonStyle(Soft(scale: 0.85))
            }
        }
        .glassGroup(14)
    }

    /// Counts for every Short from here on: whoever swipes doesn't want to choose again each time.
    private var quality: some View {
        let shown = model.shownHeight.map { "\($0)p" }
        return Menu {
            Picker("Quality", selection: Binding { model.chosenHeight ?? 0 } set: { Watching.shared.shortsHeight = $0 }) {
                Text(said("Automatic") + (model.chosenHeight == nil ? shown.map { " · " + $0 } ?? "" : "")).tag(0)
                ForEach(model.streams.map(\.size).reduce(into: [Int]()) { if !$0.contains($1) { $0.append($1) } }, id: \.self) { Text(verbatim: "\($0)p").tag($0) }
            }
        } label: {
            label("slider.horizontal.3", shown ?? "Quality").contentTransition(.numericText())
        }
        .buttonStyle(Soft(scale: 0.85))
        .accessibilityLabel("Quality")
        .accessibilityValue(shown ?? said("Automatic"))
    }

    private func button(_ icon: String, _ words: String?, _ name: String, action: @escaping () -> Void) -> some View {
        Button(action: action) { label(icon, words) }
            .buttonStyle(Soft(scale: 0.85))
            .accessibilityLabel(said(name))
    }

    private func label(_ icon: String, _ words: String?) -> some View {
        VStack(spacing: 4) {
            Image(systemName: icon)
                .font(.system(size: 22, weight: .semibold))
                .contentTransition(.symbolEffect(.replace))
                .frame(width: 50, height: 50)
                .paper(.black.opacity(0.35), in: Circle(), presses: true)
            if let words { Text(said(words)).font(.google(12, .semibold, like: .caption)).lineLimit(1) }
        }
    }
}

/// There is only one picture of the video. It moves into the page that is open.
private struct ShortPicture: UIViewRepresentable {
    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        view.isUserInteractionEnabled = false
        let stage = ShortsModel.shared.stage
        stage.frame = view.bounds
        stage.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(stage)
        return view
    }

    func updateUIView(_ view: UIView, context: Context) {}
}
