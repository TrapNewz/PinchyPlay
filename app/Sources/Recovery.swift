// What to do when a video breaks off. The iPhone and the Apple TV app both use this.

import UIKit

struct Recovery {
    enum Step { case again, giveUp }

    /// Our own streams broke off too often, so this video goes on with YouTube's own playlist.
    private(set) var avoidsStreams = false
    private var refusals: [Date] = []
    private var losses: [Date] = []

    /// Counts by the clock and not by the place in the video: whoever watches ten seconds
    /// between two breaks would otherwise get them forever.
    mutating func next(isOffline: Bool, at now: Date = Date()) -> Step {
        if isOffline {
            losses = losses.filter { now.timeIntervalSince($0) < 120 } + [now]
            return losses.count <= 5 ? .again : .giveUp
        }
        refusals = refusals.filter { now.timeIntervalSince($0) < 180 } + [now]
        if refusals.count >= 3 { avoidsStreams = true }
        return refusals.count <= 6 ? .again : .giveUp
    }

    static func isRefusal(_ error: Error?) -> Bool {
        guard let error else { return false }
        let words = String(describing: error)
        return words.contains("HTTP 40") || words.contains("HTTP 41") || words.contains("HTTP 429")
    }
}

/// Keeps the app awake for a moment when there is no sound that does. iOS ends apps that don't
/// let go in time.
@MainActor
final class Awake {
    private var task = UIBackgroundTaskIdentifier.invalid

    func hold() {
        letGo()
        task = UIApplication.shared.beginBackgroundTask { MainActor.assumeIsolated { self.letGo() } }
    }

    func letGo() {
        guard task != .invalid else { return }
        UIApplication.shared.endBackgroundTask(task)
        task = .invalid
    }
}
