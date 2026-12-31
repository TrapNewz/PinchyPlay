// Prepares the video somebody will most likely tap, before the tap. By then YouTube's answer is
// there, and the video starts right away. It asks as little as possible: only for cards that
// stay on the screen, one after the other, and not at all after YouTube refused the app.

import Foundation

@MainActor
final class Ahead {
    static let shared = Ahead()

    /// The videos on the screen, the one that came first at the start.
    private var seen: [String] = []
    /// They are kept for an hour, see `Kept` in YouTube.swift.
    private var asked: [String: Date] = [:]
    private var waiting: Task<Void, Never>?

    func shows(_ item: Item, _ isShown: Bool) {
        guard item.kind == .video, !item.live else { return }
        seen.removeAll { $0 == item.id }
        if isShown { seen.append(item.id) }
        waiting?.cancel()
        guard Watching.shared.startsSooner, !seen.isEmpty else { return }
        waiting = Task {
            // Whoever still scrolls doesn't tap.
            try? await Task.sleep(for: .milliseconds(600))
            for video in seen.prefix(2) {
                guard !Task.isCancelled, isUseful, asked[video].map({ -$0.timeIntervalSinceNow > 3000 }) ?? true else { continue }
                asked[video] = Date()
                await YouTube.shared.lookAhead(video)
                try? await Task.sleep(for: .seconds(1))
            }
        }
    }

    /// Nobody taps a card behind an open video, and iOS says when to save.
    private var isUseful: Bool {
        !(PlayerModel.shared.item != nil && PlayerModel.shared.isOpen) && !Watching.shared.isSaving && !ProcessInfo.processInfo.isLowPowerModeEnabled
    }
}
