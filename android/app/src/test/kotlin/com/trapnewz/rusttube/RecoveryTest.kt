package com.trapnewz.rusttube

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryTest {
    @Test
    fun `a video that is refused every ten seconds changes its way and then ends`() {
        val recovery = Recovery()
        assertTrue(recovery.again(isOffline = false, now = 10_000))
        assertTrue(recovery.again(isOffline = false, now = 20_000))
        assertFalse(recovery.avoidsStreams)
        assertTrue(recovery.again(isOffline = false, now = 30_000))
        assertTrue(recovery.avoidsStreams)
        for (turn in 4L..6L) assertTrue(recovery.again(isOffline = false, now = turn * 10_000))
        assertFalse(recovery.again(isOffline = false, now = 70_000))
    }

    @Test
    fun `one refusal in a while never adds up, and a bad connection doesn't change the way`() {
        val recovery = Recovery()
        for (turn in 1L..20L) assertTrue(recovery.again(isOffline = false, now = turn * 100_000))
        assertTrue(recovery.avoidsStreams.not())
        val train = Recovery()
        for (turn in 1L..5L) assertTrue(train.again(isOffline = true, now = turn * 1000))
        assertFalse(train.again(isOffline = true, now = 6000))
        assertFalse(train.avoidsStreams)
    }
}
