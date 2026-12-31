// MEASURE: a slow connection for the video alone, made inside the app.
#if DEBUG
import Foundation
import Network

final class Slow: @unchecked Sendable {
    static let shared = Slow()
    static var kilobits: Int { UserDefaults.standard.integer(forKey: "tryNet") }

    /// Every way on every connection, one line for each. Kilobits before and after 25 seconds.
    @MainActor static func race() async {
        let model = PlayerModel.shared
        let nets = [(20_000, 20_000), (3_000, 3_000), (1_200, 1_200), (20_000, 1_500), (1_500, 20_000)]
        let item = Item(kind: .video, id: "aqz-KE-bpKQ", title: "Race", thumbnail: nil, channel: nil, views: nil, age: nil, length: nil, live: false)
        Watching.shared.wifiHeight = 1080
        Watching.shared.mobileHeight = 1080
        UserDefaults.standard.set(20_000, forKey: "tryNet")
        for (before, after) in nets {
            for way in before == after && before == 20_000 ? [0, 2] : [0, 2, 0, 2] {
                UserDefaults.standard.set(way, forKey: "tryWay")
                UserDefaults.standard.set(before, forKey: "tryNet")
                await run(model, item, "way \(way) net \(before)>\(after)", after: after, chosen: nil)
            }
        }
        UserDefaults.standard.set(3_000, forKey: "tryNet")
        for way in [0, 2] {
            UserDefaults.standard.set(way, forKey: "tryWay")
            await run(model, item, "way \(way) net 3000, 1080p by hand", after: 3_000, chosen: 1080)
        }
        UserDefaults.standard.set(0, forKey: "tryNet")
        say("race is over")
    }

    @MainActor private static func run(_ model: PlayerModel, _ item: Item, _ name: String, after: Int, chosen: Int?) async {
        model.close()
        Places.shared.forget()
        try? await Task.sleep(for: .seconds(1))
        model.open(item)
        let start = Date()
        var first: Double?, sharp: Double?, stopped = 0.0, stops = 0, changes = 0, sum = 0.0, looks = 0.0, last = 0, wasPlaying = false
        var path = ""
        while -start.timeIntervalSinceNow < 60 {
            try? await Task.sleep(for: .milliseconds(100))
            let at = -start.timeIntervalSinceNow
            if at > 25, kilobits != after { UserDefaults.standard.set(after, forKey: "tryNet") }
            if at > 25, let chosen, !model.isByHand { model.choose(chosen) }
            let isPlaying = model.player.timeControlStatus == .playing && model.hasPicture
            if isPlaying, first == nil { first = at }
            guard first != nil else { continue }
            looks += 1
            if isPlaying {
                let height = model.shownHeight ?? 0
                sum += Double(height)
                if height != last {
                    if last > 0 { changes += 1 }
                    last = height
                    path += " \(height)@\(Int(at))"
                }
                if height >= 1080, sharp == nil { sharp = at }
            } else {
                stopped += 0.1
                if wasPlaying { stops += 1 }
            }
            wasPlaying = isPlaying
        }
        say(String(format: "%@: first %.1f, 1080p %.1f, mean %.0fp, stopped %.1f s in %d, %d changes:%@", name, first ?? -1, sharp ?? -1, sum / max(looks, 1), stopped, stops, changes, path))
    }

    private static func say(_ words: String) { FileHandle.standardError.write(Data("[race] \(words)\n".utf8)) }

    private let queue = DispatchQueue(label: "slow")
    private var listener: NWListener?
    private let lock = NSLock()
    private var addresses: [String] = []
    /// When the line is free again
    private var free = Date()
    private let session = URLSession(configuration: .ephemeral)

    private init() {
        listener = try? NWListener(using: .tcp, on: 18_099)
        listener?.newConnectionHandler = { [self] line in
            line.start(queue: queue)
            read(line, Data())
        }
        listener?.start(queue: queue)
    }

    func slowed(_ list: Data) -> Data {
        let lines = String(decoding: list, as: UTF8.self).split(separator: "\n", omittingEmptySubsequences: false).map { line -> String in
            let line = String(line)
            if line.hasPrefix("https://") { return short(line) }
            if line.hasPrefix("#EXT-X-MAP:URI=\"") {
                let parts = line.components(separatedBy: "\"")
                return line.replacingOccurrences(of: parts[1], with: short(parts[1]))
            }
            return line
        }
        return Data(lines.joined(separator: "\n").utf8)
    }

    private func short(_ address: String) -> String {
        lock.withLock {
            let place = addresses.firstIndex(of: address) ?? addresses.count
            if place == addresses.count { addresses.append(address) }
            return "http://localhost:18099/\(place).mp4"
        }
    }

    private func read(_ line: NWConnection, _ before: Data) {
        line.receive(minimumIncompleteLength: 1, maximumLength: 65_536) { [self] data, _, isOver, error in
            let all = before + (data ?? Data())
            guard error == nil, !isOver || !all.isEmpty else { return line.cancel() }
            guard let end = all.range(of: Data("\r\n\r\n".utf8)) else { return isOver ? line.cancel() : read(line, all) }
            let head = String(decoding: all[..<end.lowerBound], as: UTF8.self)
            Task {
                await answer(line, head)
                read(line, Data(all[end.upperBound...]))
            }
        }
    }

    private func answer(_ line: NWConnection, _ head: String) async {
        let lines = head.components(separatedBy: "\r\n")
        let place = lines[0].components(separatedBy: " ").dropFirst().first?.dropFirst().split(separator: ".").first.flatMap { Int($0) } ?? -1
        let range = lines.first { $0.lowercased().hasPrefix("range:") }?.components(separatedBy: ":")[1].trimmingCharacters(in: .whitespaces)
        guard let address = lock.withLock({ addresses.indices.contains(place) ? addresses[place] : nil }), let url = URL(string: address) else { return line.cancel() }
        var request = URLRequest(url: url)
        request.setValue(YouTube.agent, forHTTPHeaderField: "User-Agent")
        if let range { request.setValue(range, forHTTPHeaderField: "Range") }
        guard let (data, reply) = try? await session.data(for: request), let reply = reply as? HTTPURLResponse else { return line.cancel() }
        var words = "HTTP/1.1 \(reply.statusCode) X\r\nContent-Type: video/mp4\r\nAccept-Ranges: bytes\r\nContent-Length: \(data.count)\r\n"
        if let part = reply.value(forHTTPHeaderField: "Content-Range") { words += "Content-Range: \(part)\r\n" }
        guard await send(line, Data((words + "\r\n").utf8)) else { return }
        var rest = data
        while !rest.isEmpty {
            let part = Data(rest.prefix(8_000))
            rest = Data(rest.dropFirst(8_000))
            let speed = Double(max(Self.kilobits, 1)) * 1000
            // Everything together goes through one line.
            let wait = lock.withLock {
                free = max(free, Date()).addingTimeInterval(Double(part.count) * 8 / speed)
                return free.timeIntervalSinceNow
            }
            if wait > 0 { try? await Task.sleep(for: .seconds(wait)) }
            guard await send(line, part) else { return }
        }
    }

    private func send(_ line: NWConnection, _ data: Data) async -> Bool {
        await withCheckedContinuation { done in
            line.send(content: data, completion: .contentProcessed { done.resume(returning: $0 == nil) })
        }
    }
}
#endif
