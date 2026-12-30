// SponsorBlock: jumps over parts of a video that other viewers have marked. Off until
// someone turns it on. The Apple TV app uses this file, too.
//
// The parts come from https://sponsor.ajay.app (CC BY-NC-SA 4.0).

import CryptoKit
import Observation
import SwiftUI

@MainActor @Observable
final class Sponsor {
    static let shared = Sponsor()

    enum Way: Int, CaseIterable {
        case skip, ask, show, off

        var name: String {
            switch self {
            case .skip: "Skip"
            case .ask: "Ask"
            case .show: "Only show"
            case .off: "Off"
            }
        }
    }

    /// What a part can be about.
    struct Kind: Identifiable {
        var id: String
        var name: String
        var words: String
        var color: Color
        var usual = Way.off
    }

    struct Part: Equatable, Sendable {
        var kind: String
        var start: Double
        var end: Double
    }

    /// A part to skip, or one that was skipped and can be brought back.
    struct Offer: Equatable {
        var part: Part
        var isSkipped: Bool
    }

    /// In SponsorBlock's own colors.
    static let kinds = [
        Kind(id: "sponsor", name: "Sponsors", words: "Paid advertising inside the video", color: color(0x00d400), usual: .skip),
        Kind(id: "selfpromo", name: "Self-promotion", words: "Merchandise, donations, shout-outs", color: color(0xffff00), usual: .ask),
        Kind(id: "interaction", name: "Reminders", words: "\"Like and subscribe\"", color: color(0xcc00ff), usual: .ask),
        Kind(id: "intro", name: "Intros", words: "Animations and pauses without content", color: color(0x00ffff)),
        Kind(id: "outro", name: "Endings", words: "Credits and end cards", color: color(0x0202ed)),
        Kind(id: "preview", name: "Previews", words: "What comes later, or what was before", color: color(0x008fd6)),
        Kind(id: "music_offtopic", name: "Talking in music videos", words: "Everything that is not the song", color: color(0xff9900)),
        Kind(id: "filler", name: "Side stories", words: "Jokes and detours. Skips a lot", color: color(0x7300ff)),
    ]

    var isOn: Bool {
        didSet {
            guard isOn != oldValue else { return }
            UserDefaults.standard.set(isOn, forKey: "sponsorBlock")
            read()
        }
    }

    private var ways: [String: Way]
    private(set) var parts: [Part] = []
    private(set) var offer: Offer?

    /// Moves the video. Each app has its own player.
    @ObservationIgnored var seek: (Double) -> Void = { _ in }
    @ObservationIgnored private var video: String?
    /// Whoever goes back into a skipped part wants to see it.
    @ObservationIgnored private var done: [Part] = []
    @ObservationIgnored private var last = 0.0
    /// Someone brought back a part at the start. That is no new start.
    @ObservationIgnored private var returns = false
    @ObservationIgnored private var reading: Task<Void, Never>?
    @ObservationIgnored private var hiding: Task<Void, Never>?

    private init() {
        let saved = UserDefaults.standard
        isOn = saved.bool(forKey: "sponsorBlock")
        let numbers = saved.dictionary(forKey: "sponsorWays") as? [String: Int] ?? [:]
        ways = numbers.compactMapValues { Way(rawValue: $0) }
    }

    // MARK: Settings

    func way(of kind: String) -> Way { ways[kind] ?? Self.kinds.first { $0.id == kind }?.usual ?? .off }

    func set(_ way: Way, for kind: String) {
        guard way != self.way(of: kind) else { return }
        ways[kind] = way
        UserDefaults.standard.set(ways.mapValues(\.rawValue), forKey: "sponsorWays")
        read()
    }

    func name(of kind: String) -> String { said(Self.kinds.first { $0.id == kind }?.name ?? "") }

    static func color(of kind: String) -> Color { kinds.first { $0.id == kind }?.color ?? .green }

    private static func color(_ number: Int) -> Color {
        Color(red: Double(number >> 16 & 255) / 255, green: Double(number >> 8 & 255) / 255, blue: Double(number & 255) / 255)
    }

    /// The tweak RustTube Extra did this before. Whoever has it keeps what they chose there.
    func takeOver() {
        let saved = UserDefaults.standard
        let before = "YTKACE.Preference.SponsorBlock."
        // The tweak also says "on" when nobody chose anything. Only what was saved counts.
        let chosen = Bundle.main.bundleIdentifier.flatMap { saved.persistentDomain(forName: $0) } ?? [:]
        guard saved.object(forKey: "sponsorBlock") == nil, chosen[before + "Enabled"] as? Bool == true else { return }
        let theirs: [Int: Way] = [0: .skip, 1: .ask, 2: .off, 3: .show, 4: .skip]
        for kind in Self.kinds {
            if let number = saved.object(forKey: before + "Behavior." + kind.id) as? Int, let way = theirs[number] { ways[kind.id] = way }
        }
        saved.set(ways.mapValues(\.rawValue), forKey: "sponsorWays")
        isOn = true
    }

    // MARK: A video

    /// Another video, or none anymore.
    func open(_ video: String?) {
        self.video = video
        (done, last, returns) = ([], 0, false)
        parts = []
        read()
    }

    private func read() {
        reading?.cancel()
        hiding?.cancel()
        show(nil)
        let wanted = Self.kinds.map(\.id).filter { way(of: $0) != .off }
        guard isOn, let video, !wanted.isEmpty else { return parts = [] }
        reading = Task {
            let found = await Self.ask(video, about: wanted)
            if !Task.isCancelled { parts = found }
        }
    }

    /// Called a few times a second while the video plays.
    func pass(_ seconds: Double) {
        guard !parts.isEmpty else { return }
        // From the start again, by looping or by hand: every part counts again.
        if seconds < 1.5 {
            if last > seconds + 5, !returns { done = [] }
            returns = false
        }
        last = seconds
        let here = parts.first { part in
            seconds >= part.start && seconds < part.end - 0.5 && !done.contains(part) && [.skip, .ask].contains(way(of: part.kind))
        }
        if let here {
            if way(of: here.kind) == .skip { skip(here) } else if offer?.part != here { show(Offer(part: here, isSkipped: false)) }
        } else if offer?.isSkipped == false {
            show(nil)
        }
    }

    /// Someone pressed the button.
    func answer() {
        guard let offer else { return }
        if offer.isSkipped {
            show(nil)
            returns = offer.part.start < 1.5
            seek(offer.part.start)
        } else {
            skip(offer.part)
        }
    }

    private func skip(_ part: Part) {
        var end = part.end
        done.append(part)
        // Parts that follow each other are one jump, not several.
        for next in parts where !done.contains(next) && way(of: next.kind) == .skip && next.start >= part.start && next.start <= end + 0.5 {
            end = max(end, next.end)
            done.append(next)
        }
        show(Offer(part: part, isSkipped: true))
        seek(end)
        hiding = Task {
            try? await Task.sleep(for: .seconds(4))
            if !Task.isCancelled { show(nil) }
        }
    }

    private func show(_ new: Offer?) {
        guard new != offer else { return }
        hiding?.cancel()
        withAnimation(Motion.spatialFast) { offer = new }
    }

    // MARK: Asking

    /// Only four letters of the scrambled video id are sent. Many videos share them, and the
    /// answer has the parts of all of those, so nobody there knows which one is open.
    nonisolated private static func ask(_ video: String, about kinds: [String]) async -> [Part] {
        struct Found: Decodable {
            struct Part: Decodable {
                var category: String
                var segment: [Double]
            }
            var videoID: String
            var segments: [Part]
        }
        let letters = SHA256.hash(data: Data(video.utf8)).prefix(2).map { String(format: "%02x", $0) }.joined()
        var address = URLComponents(string: "https://sponsor.ajay.app/api/skipSegments/" + letters)
        address?.queryItems = [
            URLQueryItem(name: "categories", value: "[" + kinds.map { "\"\($0)\"" }.joined(separator: ",") + "]"),
            URLQueryItem(name: "actionTypes", value: "[\"skip\"]"),
        ]
        guard let url = address?.url else { return [] }
        let setup = URLSessionConfiguration.ephemeral
        setup.httpShouldSetCookies = false
        setup.urlCache = nil
        setup.timeoutIntervalForRequest = 10
        let session = URLSession(configuration: setup)
        defer { session.finishTasksAndInvalidate() }
        // Without any parts the answer is 404.
        guard let (data, reply) = try? await session.data(from: url), (reply as? HTTPURLResponse)?.statusCode == 200,
              let all = try? JSONDecoder().decode([Found].self, from: data)
        else { return [] }
        let parts = all.first { $0.videoID == video }?.segments ?? []
        return parts.compactMap { part in
            guard part.segment.count == 2, part.segment[0] >= 0, part.segment[1] > part.segment[0], kinds.contains(part.category) else { return nil }
            return Part(kind: part.category, start: part.segment[0], end: part.segment[1])
        }.sorted { $0.start < $1.start }
    }
}
