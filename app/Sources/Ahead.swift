// Prepares the video somebody will most likely tap, before the tap. By then YouTube's answer is
// there, and the video starts right away. It asks as little as possible: only for cards that
// stay on the screen, one after the other, and not at all after YouTube refused the app.

import Foundation

@MainActor
final class Ahead {
    static let shared = Ahead()

    /// The videos on the screen, the one that came first at the start. Another tab keeps its own.
    private var seen: [(video: String, tab: Router.Tab?)] = []
    private var waiting: Task<Void, Never>?

    func shows(_ item: Item, _ isShown: Bool, in tab: Router.Tab?) {
        guard item.kind == .video, !item.live else { return }
        seen.removeAll { $0.video == item.id && $0.tab == tab }
        if isShown { seen.append((item.id, tab)) }
        waiting?.cancel()
        guard Watching.shared.startsSooner, !seen.isEmpty else { return }
        waiting = Task {
            // Whoever still scrolls doesn't tap.
            try? await Task.sleep(for: .milliseconds(600))
            for video in seen.filter({ $0.tab == Router.shared.tab }).map(\.video).prefix(2) {
                guard !Task.isCancelled, isUseful else { return }
                await YouTube.shared.lookAhead(video)
                try? await Task.sleep(for: .seconds(1))
            }
        }
    }

    /// Nobody taps a card behind an open video, and iOS says when to save.
    private var isUseful: Bool {
        !(PlayerModel.shared.item != nil && PlayerModel.shared.isOpen) && Self.isAllowed
    }

    static var isAllowed: Bool {
        Watching.shared.startsSooner && !Watching.shared.isSaving && !ProcessInfo.processInfo.isLowPowerModeEnabled
    }
}
