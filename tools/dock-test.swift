// Plays through when the dock hides: swiftc app/Sources/DockRule.swift tools/dock-test.swift -o /tmp/dock && /tmp/dock

/// The dock while a list goes from one place to the next, hidden or not.
func dock(_ places: [Double], isHidden: Bool = false, isSeen: (Int) -> Bool = { _ in true }) -> Bool {
    var rule = DockRule()
    var isHidden = isHidden
    for step in 1..<places.count {
        isHidden = rule.scrolled(from: places[step - 1], to: places[step], end: 5000, isSeen: isSeen(step)) ?? isHidden
    }
    return isHidden
}

@main
enum DockTest {
    static func main() {
        var failed = 0
        func check(_ words: String, _ isRight: Bool) {
            print(isRight ? "ok      \(words)" : "FAILED  \(words)")
            if !isRight { failed += 1 }
        }
        let down = Array(stride(from: 0.0, through: 600, by: 20))
        check("it hides on the way down", dock(down))
        check("it comes back on the way up", !dock(down + stride(from: 580.0, through: 500, by: -20)))
        check("it comes back at the top", !dock([60, 45, 30], isHidden: true))
        check("a resting finger does nothing", !dock([200, 210, 205, 215, 208]))
        check("bouncing at the end does nothing", !dock([4990, 5010, 5060, 5020]))
        // Shorts was tapped while Home still rolled, and the dock was gone for good (0.4.0).
        check("a list that rolls on under another tab does nothing", !dock(down) { $0 < 2 })
        if failed > 0 { fatalError("\(failed) of the checks failed") }
    }
}
