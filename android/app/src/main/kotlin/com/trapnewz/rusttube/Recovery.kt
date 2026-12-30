package com.trapnewz.rusttube

/**
 * What to do when a video breaks off. Counts by the clock and not by the place in the video:
 * whoever watches ten seconds between two breaks would otherwise get them forever.
 */
class Recovery {
    /** Our own streams broke off too often, so this video goes on with YouTube's own playlist. */
    var avoidsStreams = false
        private set
    private val refusals = ArrayDeque<Long>()
    private val losses = ArrayDeque<Long>()

    /** How often the internet was gone lately. */
    val lost get() = losses.size
    val isNeeded get() = refusals.isNotEmpty() || losses.isNotEmpty()

    /** Whether it is worth another try. `now` is in milliseconds. */
    fun again(isOffline: Boolean, now: Long): Boolean {
        val times = if (isOffline) losses else refusals
        val span = if (isOffline) 120_000 else 180_000
        while (times.isNotEmpty() && now - times.first() > span) times.removeFirst()
        times.addLast(now)
        if (isOffline) return times.size <= 5
        if (times.size >= 3) avoidsStreams = true
        return times.size <= 6
    }
}
