// When the dock hides and when it comes back. Without a screen, so that tools/dock-test.swift
// can play it through on any computer.

struct DockRule {
    /// Where the scrolling turned around last.
    private var turn = 0.0
    private var goesDown = false

    /// Whether to hide the dock now, or nothing to leave it as it is. `end` is how far the list
    /// can be scrolled. Past both ends it only bounces.
    mutating func scrolled(from old: Double, to new: Double, end: Double, isSeen: Bool) -> Bool? {
        if new < 40 { return false }
        guard new < end, new != old else { return nil }
        if (new > old) != goesDown {
            goesDown = new > old
            turn = old
        }
        // A bit of a way first, so that a resting finger does nothing.
        if goesDown, new - turn > 36 { return true }
        if !goesDown, turn - new > 24 { return false }
        return nil
    }
}
