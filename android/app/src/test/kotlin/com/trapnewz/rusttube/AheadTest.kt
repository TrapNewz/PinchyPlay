package com.trapnewz.rusttube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AheadTest {
    private val hour = 3_600_000L

    private fun cards(vararg videos: String) = Cards().apply { for (video in videos) shows(video, true) }

    @Test
    fun `only the first two on the screen are prepared`() {
        val cards = cards("a", "b", "c")
        assertEquals("a", cards.next(0))
        assertEquals("b", cards.next(1000))
        assertNull(cards.next(2000))
    }

    @Test
    fun `one that left the screen makes room`() {
        val cards = cards("a", "b", "c")
        cards.shows("a", false)
        assertEquals("b", cards.next(0))
        assertEquals("c", cards.next(1000))
        assertNull(cards.next(2000))
    }

    @Test
    fun `nothing is asked twice while the answer is kept`() {
        val cards = cards("a")
        assertEquals("a", cards.next(0))
        cards.shows("a", false)
        assertNull(cards.next(1000))
        cards.shows("a", true)
        assertNull(cards.next(2000))
        assertEquals("a", cards.next(hour))
    }

    @Test
    fun `a card that says twice that it is there counts once`() {
        val cards = cards("a", "a")
        cards.shows("a", false)
        assertNull(cards.next(0))
    }

    @Test
    fun `twenty in ten minutes at most, whoever scrolls on`() {
        val cards = Cards()
        repeat(20) { assertEquals(true, cards.mayAsk("$it", it * 1000L)) }
        assertEquals(false, cards.mayAsk("another", 30_000))
        assertEquals(true, cards.mayAsk("another", 601_000))
    }
}
