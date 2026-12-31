// How sharp a video may get. The core decides, see core/src/quality.rs, and Apple's player
// follows the limits while it plays, so nothing has to start anew. The iPhone and the Apple TV
// app both use this.

import AVFoundation
import Combine
import RustTubeCore
import Synchronization

enum Quality {
    /// The switch in the settings. Turned off, Apple's player chooses below the same limits.
    static var isOurs: Bool {
        get { UserDefaults.standard.object(forKey: "leadsQuality") as? Bool ?? true }
        set { UserDefaults.standard.set(newValue, forKey: "leadsQuality") }
    }

    // MEASURE
    /// 0: Apple's player as before. 1: only the start fits. 2: the core limits.
    static var way: Int { UserDefaults.standard.object(forKey: "tryWay") as? Int ?? 2 }

    /// What is asked for from other threads, too.
    private struct Known {
        var isMobile = false
        var most = 0
    }
    private static let known = Mutex(Known())

    /// Wi-Fi and mobile data are not equally fast.
    static var isMobile: Bool {
        get { known.withLock { $0.isMobile } }
        set { known.withLock { $0.isMobile = newValue } }
    }

    /// Bits in a second, as they were the last time. 0 if nobody knows.
    fileprivate(set) static var speed: Double {
        get { UserDefaults.standard.double(forKey: isMobile ? "mobileSpeed" : "wifiSpeed") }
        set { UserDefaults.standard.set(newValue, forKey: isMobile ? "mobileSpeed" : "wifiSpeed") }
    }

    /// The one a video starts with, for the playlist and for loading its index early.
    static func first(of player: Player, most: Int? = nil) -> Stream? {
        // Who loads early doesn't know the screen yet. It is hardly ever another one than before.
        let most = most ?? known.withLock { $0.most }
        let small = most > 0 ? min(most, 480) : 480
        let size = way >= 1 ? Core.answer(Now(player, speed: speed, most: most))?.size : small
        return player.video.first { $0.size <= size ?? small } ?? player.video.last
    }

    fileprivate static func keep(most: Int) { known.withLock { $0.most = most } }

    /// The longest side of the picture for a height, 0 for no limit. A height counts the
    /// shorter side, so that a tall video and a wide one mean the same by "720p". Without that
    /// height it is the next lower one, or the smallest there is.
    static func side(_ height: Int, _ streams: [Stream]) -> Int {
        guard height > 0 else { return 0 }
        // A square, because a tall video is as high as a wide one is long.
        guard !streams.isEmpty else { return height * 16 / 9 }
        let sorted = streams.sorted { $0.size < $1.size }
        let best = sorted.last { $0.size <= height } ?? sorted[0]
        return max(best.width, best.height)
    }

    // What goes to the core and comes back, see quality.rs.

    fileprivate struct Now: Encodable {
        struct Picture: Encodable { var size: Int; var bitrate: Int }
        var pictures: [Picture]
        var most: Int
        var chosen = 0
        var buffered = 0.0
        var left = 0.0
        var rate = 1.0
        var passed = 0.0
        var bytes = 0.0
        var took = 0.0
        var stalls = 0
        var speed: Double
        var ahead = 0.0
        var memory: Memory?

        init(_ player: Player, speed: Double, most: Int) {
            let sound = player.audio?.bitrate ?? 0
            pictures = player.video.map { Picture(size: $0.size, bitrate: $0.bitrate + sound) }
            (self.speed, self.most) = (speed, most)
        }
    }

    fileprivate struct Memory: Codable {
        var size: Int
        var fast, slow, buffered, since, patience: Double
        var measured: Bool
    }

    fileprivate struct Answer: Decodable {
        var size: Int
        var ahead: Double
        var speed: Double
        var memory: Memory
    }
}

private extension Core {
    static func answer(_ now: Quality.Now) -> Quality.Answer? {
        guard let input = try? JSONEncoder().encode(now) else { return nil }
        return Core.value(rt_quality, input)
    }
}

/// Keeps one player as sharp as it should be, for as long as the same video plays.
@MainActor
final class Sharpness {
    struct Wish: Equatable {
        /// More lines than this are of no use, or not wanted. 0 for no limit.
        var most = 0
        /// Chosen by hand, 0 for automatic.
        var chosen = 0
        /// Seconds to load ahead, 0 leaves it to Apple's player.
        var ahead = 0.0
    }

    private weak var item: AVPlayerItem?
    private weak var player: AVPlayer?
    private var video: Player?
    private(set) var wish = Wish()
    /// The core decides about this one. A playlist of YouTube's own has other qualities.
    private(set) var isLed = false
    private var memory: Quality.Memory?
    private var counted = (bytes: 0.0, took: 0.0, stalls: 0)
    private var asked = Date()
    private var looking: Task<Void, Never>?
    private var watching: AnyCancellable?
    /// These are our own streams, and every one of them is in the list.
    private var isOurs = false
    /// Since when it should load the height that was chosen.
    private var since: Date?
    var note: (String) -> Void = { _ in }
    /// Apple's player only takes a limit, and stays below it when it finds the internet too slow.
    /// Whoever chose a height wants to see it all the same, and then only a new start helps.
    var missed: () -> Void = {}

    /// Before the item goes into the player.
    func follow(_ item: AVPlayerItem, in player: AVPlayer, _ video: Player?, isOurs: Bool, wish: Wish) {
        stop()
        (self.item, self.player, self.video, self.wish, self.isOurs) = (item, player, video, wish, isOurs)
        since = nil
        isLed = isOurs && Quality.way >= 2
        (memory, counted, asked) = (nil, (0, 0, 0), Date())
        look()
        watching = item.publisher(for: \.presentationSize).receive(on: DispatchQueue.main).sink { [weak self] size in
            guard let self, size.height > 0 else { return }
            note("shows \(Int(size.width))x\(Int(size.height)), \(Int(buffered)) s are loaded")
        }
        looking = Task { [weak self] in
            var turn = 0
            while !Task.isCancelled {
                // The first pieces say how fast it is.
                try? await Task.sleep(for: .seconds(turn < 20 ? 0.25 : 1))
                turn += 1
                guard let self, !Task.isCancelled, self.item != nil else { return }
                look()
                checkChoice()
            }
        }
    }

    private func checkChoice() {
        guard isOurs, wish.chosen > 0, let item, item.status == .readyToPlay, let video else { return since = nil }
        let itag = item.accessLog()?.events.last?.uri.flatMap { URL(string: $0) }.flatMap { Int($0.deletingPathExtension().lastPathComponent) }
        guard let loads = video.video.first(where: { $0.itag == itag }), loads.size < wish.chosen else { return since = nil }
        guard let since else { return since = Date() }
        // It takes half a second when nothing is in the way.
        guard -since.timeIntervalSinceNow > 3 else { return }
        self.since = nil
        note("loads \(loads.size)p and not \(wish.chosen)p")
        missed()
    }

    func stop() {
        looking?.cancel()
        (looking, watching, item) = (nil, nil, nil)
        if let memory, memory.measured { Quality.speed = memory.slow }
        memory = nil
    }

    /// The screen, the settings or a choice by hand changed.
    func change(_ new: Wish) {
        guard new != wish else { return }
        (wish, since) = (new, nil)
        look()
    }

    /// What is loaded and wasn't played yet, in seconds.
    private var buffered: Double {
        guard let item else { return 0 }
        let now = item.currentTime()
        let part = item.loadedTimeRanges.map(\.timeRangeValue).first { $0.start <= now + CMTime(value: 1, timescale: 2) && $0.end > now }
        return part.map { ($0.end - now).seconds } ?? 0
    }

    private func look() {
        guard let item else { return }
        guard isLed, let video, let answer = ask(item, video) else {
            return set(item, size: wish.chosen > 0 ? wish.chosen : wish.most, ahead: wish.ahead)
        }
        memory = answer.memory
        set(item, size: answer.size, ahead: answer.ahead)
    }

    private func ask(_ item: AVPlayerItem, _ video: Player) -> Quality.Answer? {
        var now = Quality.Now(video, speed: memory == nil ? Quality.speed : 0, most: wish.most)
        if memory == nil { Quality.keep(most: wish.most) }
        let events = item.accessLog()?.events ?? []
        let sum = (
            bytes: events.reduce(0.0) { $0 + Double(max($1.numberOfBytesTransferred, 0)) },
            took: events.reduce(0.0) { $0 + max($1.transferDuration, 0) },
            stalls: events.reduce(0) { $0 + max($1.numberOfStalls, 0) }
        )
        (now.chosen, now.ahead, now.memory) = (wish.chosen, wish.ahead, memory)
        (now.bytes, now.took, now.stalls) = (max(sum.bytes - counted.bytes, 0), max(sum.took - counted.took, 0), max(sum.stalls - counted.stalls, 0))
        (now.buffered, now.passed) = (buffered, -asked.timeIntervalSinceNow)
        now.rate = Double(max(player?.rate ?? 1, 1))
        let left = (item.duration - item.currentTime()).seconds
        now.left = left.isFinite ? max(left, 0) : 0
        (counted, asked) = (sum, Date())
        return Core.answer(now)
    }

    private func set(_ item: AVPlayerItem, size: Int, ahead: Double) {
        if item.preferredForwardBufferDuration != ahead { item.preferredForwardBufferDuration = ahead }
        let side = Quality.side(size, video?.video ?? [])
        let most = CGSize(width: side, height: side)
        guard item.preferredMaximumResolution != most else { return }
        note("loads at most \(size)p, \(Int(buffered)) s are loaded, \(Int((memory?.slow ?? 0) / 1000)) kbit/s")
        item.preferredMaximumResolution = most
    }
}
