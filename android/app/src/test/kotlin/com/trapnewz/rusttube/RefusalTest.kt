package com.trapnewz.rusttube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RefusalTest {
    private val now = 1_000_000_000L

    @Test
    fun `nothing rests before a refusal`() = assertFalse(Refusal().isResting(now))

    @Test
    fun `after a refusal it rests for ten minutes`() {
        val refusal = Refusal()
        refusal.refused(now)
        assertTrue(refusal.isResting(now))
        assertTrue(refusal.isResting(now + 599_999))
        assertFalse(refusal.isResting(now + 600_000))
    }

    @Test
    fun `a video that came ends the rest`() {
        val refusal = Refusal()
        refusal.refused(now)
        refusal.worked()
        assertFalse(refusal.isResting(now))
    }

    @Test
    fun `someone can ask again at once, and may be refused again`() {
        val refusal = Refusal()
        refusal.refused(now)
        refusal.askAgain()
        assertFalse(refusal.isResting(now + 1))
        refusal.refused(now + 2)
        assertTrue(refusal.isResting(now + 600_001))
    }

    @Test
    fun `a clock that was set back doesn't make it longer`() {
        val refusal = Refusal()
        refusal.refused(now)
        assertTrue(refusal.isResting(now - 1000))
        assertFalse(refusal.isResting(now - 3_600_000))
    }

    @Test
    fun `only words about a bot are a bot refusal`() {
        assertTrue(Problem.isBot(Problem.Stranger("Sign in to confirm you’re not a bot")))
        assertTrue(Problem.isBot(Problem.Stranger("Connectez-vous pour confirmer que vous n'êtes pas un robot")))
        assertTrue(Problem.isBot(Problem.Stranger("Войдите, чтобы подтвердить, что вы не бот")))
        assertTrue(Problem.isBot(Problem.Stranger("请登录，以确认你不是机器人")))
        assertTrue(Problem.isBot(Problem.bot()))
        assertFalse(Problem.isBot(Problem.Stranger("Sign in to confirm your age")))
        assertFalse(Problem.isBot(Problem.FromYouTube("This video is about a bot")))
        assertFalse(Problem.isBot(IllegalStateException("bot")))
        assertEquals("YouTube refuses PinchyPlay on this connection. That happens a lot with a VPN: another server can help.", Problem.bot().message)
        assertEquals("Sign in to confirm your age", Problem.Stranger("Sign in to confirm your age").message)
    }

    @Test
    fun `the first network is no other one`() {
        val connection = Connection()
        assertFalse(connection.isAnother(1, null))
        assertFalse(connection.isAnother(1, null))
        assertTrue(connection.isAnother(2, null))
        assertFalse(connection.isAnother(2, null))
    }

    @Test
    fun `a VPN is another network, and so is another server of it`() {
        val connection = Connection()
        connection.isAnother(1, null)
        assertTrue(connection.isAnother(2, setOf("tun0", "10.0.0.1/32")))
        assertFalse(connection.isAnother(2, setOf("10.0.0.1/32", "tun0")))
        assertTrue(connection.isAnother(2, setOf("tun0", "10.0.0.2/32")))
        assertTrue(connection.isAnother(2, setOf("tun1", "10.0.0.2/32")))
        assertTrue(connection.isAnother(1, null))
    }
}
