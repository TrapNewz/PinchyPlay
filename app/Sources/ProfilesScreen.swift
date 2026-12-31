// The profiles on the iPhone: on the page You, their own page, and the question at the start.

import SwiftUI

extension Profiles {
    /// Everything on the screen ends, while the old profile is still the open one.
    func leaveScreens() {
        Saving.shared.leaveProfile()
        PlayerModel.shared.leaveProfile()
        ShortsModel.shared.leaveProfile()
        Ahead.shared.leaveProfile()
        Router.shared.leaveProfile()
    }

    /// The new one is there, and its screens aren't yet.
    func openScreens() { Features.shared.openProfile() }
}
