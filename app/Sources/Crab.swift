// The crab next to the search dances. It is drawn out of shapes and not a picture, so that
// claws, eyes and legs can move on their own. A tap makes it jump and turn around once.

import SwiftUI

struct DancingCrab: View {
    var size: CGFloat = 40
    /// Nothing lies over the page it is on.
    var isSeen = true
    /// Scrolling took it away.
    @State private var isGone = false
    @State private var router = Router.shared
    @State private var player = PlayerModel.shared
    @State private var rest = ShortsBreak.shared
    @AppStorage("crabDances") private var dances = true
    @State private var jumped = Date.distantPast
    @State private var jumps = 0
    @Environment(\.scenePhase) private var phase
    @Environment(\.tab) private var tab

    /// It rests while nobody can see it, and that costs nothing.
    private var isPaused: Bool {
        !isSeen || isGone || phase != .active || tab != nil && router.tab != tab || player.item != nil && player.isOpen || rest.isInTheWay
    }

    var body: some View {
        if dances, !Motion.isOff {
            CrabDance(size: size, isPaused: isPaused, jumped: jumped)
            .frame(width: size, height: size)
            .onScrollVisibilityChange(threshold: 0.1) { isGone = !$0 }
            .contentShape(Circle())
            .onTapGesture {
                guard -jumped.timeIntervalSinceNow > 0.8 else { return }
                jumped = Date()
                jumps += 1
            }
            .sensoryFeedback(.impact(weight: .light), trigger: jumps)
            .accessibilityHidden(true)
        } else {
            Image("Crab").resizable().scaledToFit().frame(width: size, height: size).accessibilityHidden(true)
        }
    }
}
