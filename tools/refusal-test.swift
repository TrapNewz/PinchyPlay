// Plays through when YouTube is asked again: swiftc app/Sources/Refusal.swift tools/refusal-test.swift -o /tmp/refusal && /tmp/refusal

import Foundation

@main
enum RefusalTest {
    static func main() {
        var failed = 0
        func check(_ words: String, _ isRight: Bool) {
            print(isRight ? "ok      \(words)" : "FAILED  \(words)")
            if !isRight { failed += 1 }
        }

        let start = Date(timeIntervalSince1970: 1_800_000_000)
        var refusal = Refusal()
        check("it asks at first", !refusal.isResting(at: start))
        refusal.refused(at: start)
        check("it rests after a refusal", refusal.isResting(at: start))
        check("it still rests shortly before the end", refusal.isResting(at: start + Refusal.rest - 1))
        check("it asks again after ten minutes", !refusal.isResting(at: start + 600))
        check("a clock that was set back doesn't make it longer", !refusal.isResting(at: start - 86400))
        refusal.refused(at: start + 700)
        check("another refusal starts it anew", refusal.isResting(at: start + 1200))
        refusal.askAgain()
        check("\"Try again\" ends it", !refusal.isResting(at: start + 1200))
        refusal.refused(at: start)
        refusal.worked()
        check("a video that came ends it", !refusal.isResting(at: start))

        check("the bot check in English", Refusal.isAboutBot("Sign in to confirm you’re not a bot"))
        check("the bot check in French", Refusal.isAboutBot("Connectez-vous pour confirmer que vous n'êtes pas un robot"))
        check("the bot check in Chinese", Refusal.isAboutBot("请登录以确认你不是机器人"))
        check("someone's age is something else", !Refusal.isAboutBot("Sign in to confirm your age"))

        /// The answer to the last of these networks.
        func isAnother(_ networks: (Set<String>, Set<String>)?...) -> Bool {
            var route = Route()
            return networks.map { route.isAnother($0?.0 ?? [], gateways: $0?.1 ?? [], isThere: $0 != nil) }.last ?? false
        }
        let home: (Set<String>, Set<String>) = (["en0"], ["192.168.1.1"])
        let vpn: (Set<String>, Set<String>) = (["utun4"], [])
        check("the first network is no other one", !isAnother(home))
        check("the same one again is no other one", !isAnother(home, home))
        check("a second gateway is no other network", !isAnother(home, (["en0"], ["192.168.1.1", "fe80::1"])))
        check("gateways that come late are no other network", !isAnother((["en0"], []), home))
        check("a VPN that comes on is another one", isAnother(home, vpn))
        check("a VPN that goes off is another one", isAnother(home, vpn, home))
        check("a VPN beside the Wi-Fi is another one", isAnother(home, (["en0", "utun4"], ["192.168.1.1"])))
        check("mobile data is another one", isAnother(home, (["pdp_ip0"], ["10.0.0.1"])))
        check("another Wi-Fi is another one", isAnother(home, (["en0"], ["10.0.0.1"])))
        check("another Wi-Fi is noticed after a gap in the gateways", isAnother(home, (["en0"], []), (["en0"], ["10.0.0.1"])))
        check("no network is no other one", !isAnother(home, nil))
        check("one that was gone counts when it is back", isAnother(home, nil, home))
        check("but only once", !isAnother(home, nil, home, home))
        exit(failed > 0 ? 1 : 0)
    }
}
