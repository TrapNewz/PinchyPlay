// Lets a script open any page for pictures: tools/pictures.sh. Not part of the
// app people get.

#if DEBUG
import SwiftUI

enum Trying {
    static func load(_ library: String) {
        if dlopen(library, RTLD_NOW) == nil { print("The tweak did not load: \(String(cString: dlerror()))") }
    }

    /// `-tab you -page look -query "rust" -demo YES`
    @MainActor private static var hasStarted = false

    /// `-family YES`: some more profiles. `-watcher anonymous` opens that one, `-whois YES` asks at the
    /// start. Before anything else is built, so that it is like a real start.
    @MainActor
    static func plant() {
        let wish = UserDefaults.standard
        Profiles.shared.pretend(
            wish.bool(forKey: "family") ? ["Me", "Alex", "Kids", "Music"] : [],
            isAnonymous: wish.string(forKey: "watcher") == "anonymous", isAsking: wish.bool(forKey: "whois")
        )
    }

    @MainActor
    static func start() {
        // The screens are built anew for each profile.
        guard !hasStarted else { return }
        hasStarted = true
        let wish = UserDefaults.standard
        if let tab = wish.string(forKey: "tab").flatMap(Router.Tab.init) { Router.shared.tab = tab }
        switch wish.string(forKey: "page") {
        case "watching": Router.shared.show(.watching)
        case "sponsor": Router.shared.show(.sponsor)
        case "shorts": Router.shared.show(.shortsRules)
        case "look": Router.shared.show(.look)
        case "privacy": Router.shared.show(.privacy)
        case "profiles": Router.shared.show(.profiles)
        case "about": Router.shared.show(.about)
        case "updates": Router.shared.show(.updates)
        case "report": Router.shared.show(.report(.bug))
        case "lists": Router.shared.show(.lists)
        default: break
        }
        if wish.bool(forKey: "rest") { ShortsBreak.shared.rest() }
        if wish.bool(forKey: "asks") { for _ in 0..<ShortsBreak.shared.after { ShortsBreak.shared.swiped() } }
        if wish.bool(forKey: "account") { Subscribed.shared.showDemo() }
        if wish.bool(forKey: "demo") { PlayerModel.shared.openDemo(small: wish.bool(forKey: "small")) }
        if wish.bool(forKey: "full") {
            // The player has to be there first.
            Task {
                try? await Task.sleep(for: .seconds(3))
                Turning.fill(true)
            }
        }
    }
}

/// `-landscape YES`: the app as wide as a turned screen, made small. A script can't turn a
/// simulator.
struct Turned: ViewModifier {
    func body(content: Content) -> some View {
        if UserDefaults.standard.bool(forKey: "landscape") {
            GeometryReader { area in
                let (width, height) = (area.size.width, area.size.height)
                content.frame(width: height, height: width).scaleEffect(width / height, anchor: .topLeading)
            }
        } else {
            content
        }
    }
}

extension PlayerModel {
    /// Apple's own test video, because YouTube refuses videos to data centers.
    func openDemo(small: Bool) {
        let item = Item(
            kind: .video, id: "jNQXAC9IVRw", title: "A video to look at the player with", thumbnail: nil,
            channel: Channel(name: "Demo channel", id: "UCdemo", avatar: nil, verified: true),
            views: "1.4M views", age: "3 years ago", length: "30:00", live: false
        )
        showDemo(item, "https://devstreaming-cdn.apple.com/videos/streaming/examples/bipbop_16x9/bipbop_16x9_variant.m3u8")
        if small { isOpen = false }
    }
}
#endif
