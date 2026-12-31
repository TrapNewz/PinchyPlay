package com.trapnewz.rusttube

import kotlin.math.abs

/**
 * What to do when YouTube takes the app for a bot: stop asking for a while. The same as
 * app/Sources/Refusal.swift. Times are in milliseconds.
 */
class Refusal {
    /** Several threads ask. */
    @Volatile private var since: Long? = null

    /** YouTube took the app for a bot. */
    fun refused(now: Long = System.currentTimeMillis()) {
        since = now
    }

    /** A video came. */
    fun worked() {
        since = null
    }

    /** Someone tapped "Try again", or the phone is on another network. */
    fun askAgain() {
        since = null
    }

    /** Counts both ways, or a clock that is set back would make it longer. */
    fun isResting(now: Long = System.currentTimeMillis()): Boolean = since?.let { abs(now - it) < REST } ?: false

    companion object {
        const val REST = 600_000L

        /**
         * YouTube has one status for its bot check and for someone's age. Only its words tell them apart, and they
         * come in the person's own language.
         */
        fun isAboutBot(words: String): Boolean {
            val low = words.lowercase()
            return listOf("bot", "бот", "机器人", "機器人", "ロボット", "로봇", "봇").any { it in low }
        }
    }
}
