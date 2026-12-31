// Prepares the video somebody will most likely tap, before the tap. By then YouTube's answer is
// there, and the video starts right away. On Wi-Fi the first card also has its first seconds
// loaded. It asks as little as possible: only for cards that stay on the screen, one after the
// other, and not at all after YouTube refused the app.

import Foundation

@MainActor
final class Ahead {
    static let shared = Ahead()

    /// The videos on the screen, the one that came first at the start. Another tab keeps its own.
    private var seen: [(item: Item, tab: Router.Tab?)] = []
    private var waiting: Task<Void, Never>?

    func shows(_ item: Item, _ isShown: Bool, in tab: Router.Tab?) {
        guard item.kind == .video, !item.live else { return }
        seen.removeAll { $0.item.id == item.id && $0.tab == tab }
        if isShown { seen.append((item, tab)) }
        waiting?.cancel()
        guard Watching.shared.startsSooner, !seen.isEmpty else { return }
        waiting = Task {
            // Whoever still scrolls doesn't tap.
            try? await Task.sleep(for: .milliseconds(600))
            #if DEBUG
            FileHandle.standardError.write(Data("[ahead] \(seen.map { "\($0.item.id) \(String(describing: $0.tab))" }), tab \(Router.shared.tab), useful \(isUseful)\n".utf8))
            #endif
            for (place, item) in seen.filter({ $0.tab == Router.shared.tab }).map(\.item).prefix(2).enumerated() {
                guard !Task.isCancelled, isUseful else { return }
                await YouTube.shared.lookAhead(item.id)
                if place == 0, !Watching.shared.isMobile, !(await YouTube.shared.isResting), let loaded = try? await YouTube.shared.player(item.id) {
                    guard !Task.isCancelled, isUseful else { return }
                    PlayerModel.shared.preload(item, loaded)
                }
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
