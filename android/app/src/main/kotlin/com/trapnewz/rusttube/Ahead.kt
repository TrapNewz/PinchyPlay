// Prepares the video somebody will most likely tap, before the tap. By then YouTube's answer is
// there, and the video starts right away. It asks as little as possible: only for cards that
// stay on the screen, one after the other, and not at all after YouTube refused the app.

package com.trapnewz.rusttube

import android.content.Context
import android.net.ConnectivityManager
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The videos on the screen, the one that came first at the start. Times are in milliseconds. */
class Cards {
    private val seen = mutableListOf<String>()
    private val asked = mutableMapOf<String, Long>()

    fun shows(video: String, isShown: Boolean) {
        seen.remove(video)
        if (isShown) seen.add(video)
    }

    /** The one to prepare now. It counts as asked for. */
    fun next(now: Long): String? = seen.take(2).firstOrNull { mayAsk(it, now) }

    /**
     * Once for each video while its answer is kept, see `Kept` in YouTube.kt. Whoever scrolls for a long time would ask
     * YouTube for more videos than anybody watches, and that is what a bot looks like. So there are twenty in ten
     * minutes at most. A tap always asks.
     */
    fun mayAsk(video: String, now: Long): Boolean {
        asked.values.removeAll { now - it > 3_000_000 }
        if (video in asked || asked.values.count { now - it < 600_000 } >= 20) return false
        asked[video] = now
        return true
    }

    /**
     * Another profile is open. Nobody should find out here what the last one had on the screen, and its answers are gone.
     * How many were asked for still counts: changing profiles must not be a way to ask for more.
     */
    fun leaveProfile() {
        seen.clear()
        val times = asked.values.toList()
        asked.clear()
        times.forEachIndexed { place, time -> asked[" $place"] = time }
    }
}

object Ahead {
    private val scope = MainScope()
    private val cards = Cards()
    private var waiting: Job? = null
    private lateinit var power: PowerManager
    private lateinit var network: ConnectivityManager

    fun mayAsk(video: String) = cards.mayAsk(video, SystemClock.elapsedRealtime())

    fun open(context: Context) {
        power = context.getSystemService(PowerManager::class.java)
        network = context.getSystemService(ConnectivityManager::class.java)
    }

    fun shows(item: Item, isShown: Boolean) {
        if (item.kind != Kind.VIDEO || item.live) return
        cards.shows(item.id, isShown)
        waiting?.cancel()
        waiting = scope.launch {
            // Whoever still scrolls doesn't tap.
            delay(600)
            while (isUseful) {
                YouTube.prepare(cards.next(SystemClock.elapsedRealtime()) ?: break, withPage = false)
                delay(1000)
            }
        }
    }

    fun leaveProfile() {
        waiting?.cancel()
        cards.leaveProfile()
    }

    /** Nobody taps a card behind an open video. */
    private val isUseful: Boolean
        get() = isAllowed && !(Playing.item != null && Playing.isOpen)

    /** Android says when to save. */
    val isAllowed: Boolean
        get() = Settings.startsSooner && !YouTube.isResting && !power.isPowerSaveMode &&
            network.restrictBackgroundStatus != ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
}
