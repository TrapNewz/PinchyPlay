// What to do when YouTube takes the app for a bot: stop asking for a while. Without a screen, so
// that tools/refusal-test.swift can play it through on any computer.

import Foundation

struct Refusal: Sendable {
    /// How long nothing is asked for, in seconds.
    static let rest: TimeInterval = 600

    private var since: Date?

    /// YouTube took the app for a bot.
    mutating func refused(at now: Date = Date()) { since = now }

    /// A video came.
    mutating func worked() { since = nil }

    /// Someone tapped "Try again", or the phone is on another network.
    mutating func askAgain() { since = nil }

    /// Counts both ways, or a clock that is set back would make it longer.
    func isResting(at now: Date = Date()) -> Bool {
        guard let since else { return false }
        return abs(now.timeIntervalSince(since)) < Self.rest
    }

    /// YouTube has one status for its bot check and for someone's age. Only its words tell them
    /// apart, and they come in the person's own language.
    static func isAboutBot(_ words: String) -> Bool {
        let words = words.lowercased()
        return ["bot", "бот", "机器人", "機器人", "ロボット", "로봇", "봇"].contains { words.contains($0) }
    }
}

/// The network a device is on, for noticing another one. iOS also reports many small things that
/// change nothing.
struct Route: Sendable {
    private var interfaces: Set<String>?
    private var gateways: Set<String> = []
    private var wasGone = false

    /// Whether this is another network than the last one. The first one never is.
    mutating func isAnother(_ interfaces: Set<String>, gateways: Set<String>, isThere: Bool) -> Bool {
        guard isThere else {
            wasGone = true
            return false
        }
        let old = self.interfaces ?? interfaces
        // One gateway more or less is the same network: the one for IPv6 often comes later.
        let hasMoved = !gateways.isEmpty && !self.gateways.isEmpty && gateways.isDisjoint(with: self.gateways)
        let isAnother = wasGone || interfaces != old || hasMoved
        if isAnother || !gateways.isEmpty { self.gateways = gateways }
        (self.interfaces, wasGone) = (interfaces, false)
        return isAnother
    }
}
