package com.trapnewz.rusttube

import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProfilesTest {
    @get:Rule
    val disk = TemporaryFolder()

    private class Memory(vararg start: Pair<String, Any>) : Shelf {
        val all = mutableMapOf(*start)
        override fun get(name: String) = all[name]
        override fun put(name: String, value: Any?) {
            if (value == null) all.remove(name) else all[name] = value
        }
    }

    private fun room(shelf: Shelf = Memory()) = Room(shelf, File(disk.root, "files").apply { mkdirs() }, File(disk.root, "caches").apply { mkdirs() })

    private fun files() = disk.root.walk().filter { it.isFile }.map { it.relativeTo(disk.root).path }.toSet()

    // The list

    @Test
    fun `after the update there is one profile with everything from before`() {
        val shelf = Memory("searches" to "crab\nlobster", "watched" to "a b", "keepsHistory" to false, "color" to "blue")
        val room = room(shelf)
        File(room.files, "places.json").writeText("old places")
        File(room.caches, "home.json").writeText("old home")
        val before = shelf.all.toMap()

        val roster = Roster(room)
        assertEquals(listOf(Profile.FIRST), roster.all.map { it.id })
        assertEquals(Profile.FIRST, roster.current.id)
        assertFalse(roster.asksFirst)
        val drawer = roster.drawer()
        assertEquals("crab\nlobster", drawer.value("searches"))
        assertEquals("a b", drawer.value("watched"))
        assertFalse(drawer.bool("keepsHistory", usual = true))
        assertTrue(drawer.bool("keepsSearches", usual = true))
        assertEquals("old places", drawer.file("places.json")?.readText())
        assertEquals("old home", drawer.cache("home.json")?.readText())
        // Nothing was moved or written, so going back to 0.4.2 works, too.
        assertEquals(before, shelf.all)
    }

    @Test
    fun `the list is the same after the next start`() {
        val room = room()
        val first = Roster(room)
        val lani = first.add("Lani", 3)
        first.open(lani)
        first.change(lani.copy(name = "L", color = 4))
        val second = Roster(room)
        assertEquals(first.all, second.all)
        assertEquals(Profile(lani.id, "L", 4), second.current)
    }

    @Test
    fun `a broken list still leaves the first profile`() {
        assertEquals(listOf(Profile.FIRST), Roster(room(Memory("profiles" to "no list"))).all.map { it.id })
        assertEquals(listOf(Profile.FIRST), Roster(room(Memory("profiles" to "[]", "profile" to "gone"))).all.map { it.id })
    }

    @Test
    fun `names and colors are free ones`() {
        val roster = Roster(room())
        assertEquals("Profile 2", roster.freeName)
        assertEquals(1, roster.freeColor)
        roster.add(roster.freeName, roster.freeColor)
        assertEquals("Profile 3", roster.freeName)
        assertEquals(2, roster.freeColor)
        while (roster.hasRoom) roster.add("x", roster.freeColor)
        assertEquals(Roster.MOST, roster.all.size)
        assertTrue(roster.freeColor in Profile.colors.indices)
    }

    @Test
    fun `the letter of a profile`() {
        assertEquals("N", Profile("1", " nathan").letter)
        assertEquals("É", Profile("1", "émile").letter)
        assertEquals("🦀", Profile("1", "🦀 crab").letter)
        assertEquals("?", Profile("1", "  ").letter)
    }

    // The start

    @Test
    fun `it asks at the start only when somebody wants that`() {
        val room = room()
        Roster(room).start = Roster.Start.ASK
        assertTrue(Roster(room).asksFirst)
        Roster(room).isShown = false
        assertFalse(Roster(room).asksFirst)
        Roster(room).isShown = true
        Roster(room).start = Roster.Start.LAST
        assertFalse(Roster(room).asksFirst)
    }

    @Test
    fun `the anonymous one is opened again, and knows who was there before`() {
        val room = room()
        val roster = Roster(room)
        val lani = roster.add("Lani", 1)
        roster.open(lani)
        roster.open(Profile.anonymous)
        val next = Roster(room)
        assertTrue(next.current.isAnonymous)
        assertEquals(lani, next.before)
        assertTrue(next.all.none { it.isAnonymous })
    }

    // Keeping apart

    @Test
    fun `what one profile keeps is not there for another`() {
        val room = room()
        val roster = Roster(room)
        val (a, b) = roster.drawer() to roster.drawer(roster.add("B", 1))
        for ((drawer, words) in listOf(a to "of a", b to "of b")) {
            drawer.set(words, "searches")
            drawer.file("places.json")!!.writeText(words)
            drawer.cache("home.json")!!.writeText(words)
        }
        a.set(false, "keepsHistory")
        assertEquals("of a", a.value("searches"))
        assertEquals("of b", b.value("searches"))
        assertEquals("of a", a.file("places.json")!!.readText())
        assertEquals("of b", b.file("places.json")!!.readText())
        assertEquals("of a", a.cache("home.json")!!.readText())
        assertEquals("of b", b.cache("home.json")!!.readText())
        assertTrue(b.bool("keepsHistory", usual = true))
    }

    @Test
    fun `the anonymous one writes nothing`() {
        val shelf = Memory("searches" to "crab")
        val room = room(shelf)
        val roster = Roster(room)
        val drawer = roster.drawer(Profile.anonymous)
        val before = shelf.all.toMap()
        drawer.set("secret", "searches")
        assertNull(drawer.value("searches"))
        assertNull(drawer.file("places.json"))
        assertNull(drawer.cache("home.json"))
        assertFalse(drawer.bool("keepsHistory", usual = true))
        Searches.open(drawer)
        Searches.isKept = true
        Searches.add("secret")
        assertEquals(emptyList<String>(), Searches.all)
        Searches.clear()
        drawer.empty()
        drawer.forgetPlaces()
        assertEquals(before, shelf.all)
        assertEquals(emptySet<String>(), files())
    }

    @Test
    fun `searches stay with who searched`() {
        val roster = Roster(room())
        val (a, b) = roster.drawer() to roster.drawer(roster.add("B", 1))
        Searches.open(a)
        Searches.add("crab")
        Searches.add("lobster")
        Searches.add("crab")
        Searches.open(b)
        assertEquals(emptyList<String>(), Searches.all)
        Searches.add("fish")
        Searches.isKept = false
        assertEquals(emptyList<String>(), Searches.all)
        Searches.open(a)
        assertEquals(listOf("crab", "lobster"), Searches.all)
        assertTrue(Searches.isKept)
    }

    @Test
    fun `a removed profile leaves nothing, and the others stay`() {
        val shelf = Memory()
        val room = room(shelf)
        val roster = Roster(room)
        val b = roster.add("B", 1)
        val (first, second) = roster.drawer() to roster.drawer(b)
        for (drawer in listOf(first, second)) {
            drawer.set("x", "searches")
            drawer.set(false, "keepsWatched")
            drawer.file("places.json")!!.writeText("x")
            drawer.cache("seen.json")!!.writeText("x")
        }
        roster.remove(b)
        second.empty()
        assertEquals(listOf(Profile.FIRST), Roster(room).all.map { it.id })
        assertTrue(shelf.all.keys.none { b.id in it })
        assertEquals(setOf("files/places.json", "caches/seen.json"), files())
        assertEquals("x", first.value("searches"))
    }

    @Test
    fun `the last profile and the open one stay`() {
        val roster = Roster(room())
        val first = roster.current
        assertFalse(roster.canRemove(first))
        val b = roster.add("B", 1)
        assertFalse(roster.canRemove(Profile.anonymous))
        roster.open(b)
        roster.remove(b)
        assertEquals(2, roster.all.size)
        roster.remove(first)
        assertEquals(listOf(b), roster.all)
        // The first one can go, too, and takes only its own things.
        assertEquals(b, roster.before)
    }

    // The sign-ins

    private class Box : Safe {
        var words: String? = null
        override fun read() = words
        override fun write(words: String) {
            this.words = words
        }
        override fun delete() {
            words = null
        }
    }

    private val hour = 3_600_000L
    private fun pass(name: String, isFresh: Boolean = true) =
        Pass(SignInApp("app", "secret"), "refresh $name", "access $name", System.currentTimeMillis() + if (isFresh) hour else -hour)

    private fun session(name: String, box: Box = Box(), isFresh: Boolean = true, renew: suspend (Pass) -> SignInKey? = { SignInKey("ready", "$name again", null, 3600.0) }) =
        Session(box, renew).apply { keep(pass(name, isFresh)) }

    private inline fun <reified T : Throwable> fails(work: () -> Unit) {
        try {
            work()
        } catch (problem: Throwable) {
            return assertTrue("$problem", problem is T)
        }
        fail("It worked")
    }

    @Test
    fun `a sign-in from 0_4_2 is read as it is`() = runBlocking {
        val box = Box().apply { words = """{"app":{"id":"app","secret":"s"},"refresh":"r","access":"old","until":${System.currentTimeMillis() + hour}}""" }
        val session = Session(box, { null })
        assertTrue(session.isThere)
        assertEquals("old", session.key())
    }

    @Test
    fun `each profile gets its own key, and never one of another`() = runBlocking {
        val roster = Roster(room())
        val (a, b) = roster.drawer() to roster.drawer(roster.add("B", 1))
        val all = mapOf(a.id to session("a"), b.id to session("b"))
        val sessions = Sessions { all.getValue(it.id) }
        assertSame(sessions.of(a), sessions.of(roster.drawer()))
        assertEquals("access a", sessions.of(a).key())
        assertEquals("access b", sessions.of(b).key())
        // YouTube refuses the key of a while b is open.
        assertEquals("a again", sessions.key("access a"))
        assertEquals("access b", sessions.of(b).key())
        // Nobody gave that one.
        fails<Problem.SignedOut> { sessions.key("access c") }
        // With the profile its keys are gone.
        sessions.remove(a)
        fails<Problem.SignedOut> { sessions.key("a again") }
    }

    @Test
    fun `a key that comes late does not bring the account back`() = runBlocking {
        val answer = CompletableDeferred<SignInKey>()
        val box = Box()
        val session = session("a", box, isFresh = false) { answer.await() }
        val asked = async { runCatching { session.key() } }
        yield()
        assertEquals("refresh a", session.forget())
        answer.complete(SignInKey("ready", "late", "late too", 3600.0))
        assertTrue(asked.await().exceptionOrNull() is Problem.SignedOut)
        assertNull(box.words)
        assertFalse(session.isThere)
    }

    @Test
    fun `somebody else signed in meanwhile keeps their account`() = runBlocking {
        val answer = CompletableDeferred<SignInKey>()
        val box = Box()
        val session = session("a", box, isFresh = false) { answer.await() }
        val asked = async { runCatching { session.key() } }
        yield()
        session.forget()
        session.keep(pass("new"))
        answer.complete(SignInKey("gone"))
        assertTrue(asked.await().exceptionOrNull() is Problem.SignedOut)
        assertEquals("access new", session.key())
        assertTrue("refresh new" in box.words!!)
    }

    @Test
    fun `an account that Google does not know anymore goes, and trouble at Google changes nothing`() = runBlocking {
        var ended = 0
        val gone = Session(Box(), { SignInKey("gone") }, { ended++ }).apply { keep(pass("a", isFresh = false)) }
        fails<Problem.SignedOut> { gone.key() }
        assertFalse(gone.isThere)
        assertEquals(1, ended)
        val trouble = session("b", isFresh = false) { null }
        fails<Problem.Unreadable> { trouble.key() }
        assertTrue(trouble.isThere)
    }

    @Test
    fun `nobody signs in while anonymous`() = runBlocking {
        val session = Session(null, { null })
        session.keep(pass("a"))
        assertFalse(session.isThere)
        assertFalse(session.isKept)
        fails<Problem.SignedOut> { session.key() }
    }

    // What changing profiles must not reset

    @Test
    fun `another profile is no way around the limits`() {
        val cards = Cards()
        for (video in 1..19) assertTrue(cards.mayAsk("video $video", 1000))
        cards.shows("of the last one", true)
        cards.leaveProfile()
        cards.leaveProfile()
        assertNull("The last one's videos are not prepared", cards.next(2000))
        // The same video has to be asked for again, because the answer was for the other profile.
        assertTrue(cards.mayAsk("video 1", 2000))
        assertFalse(cards.mayAsk("video 2", 2000))
        assertTrue(cards.mayAsk("video 2", 700_000))
    }

    @Test
    fun `the rest after a refusal goes on`() {
        YouTube.refusal.refused()
        YouTube.changeProfile()
        assertTrue(YouTube.isResting)
        YouTube.refusal.askAgain()
    }

    @Test
    fun `two profiles never have the same place`() {
        val roster = Roster(room())
        assertNotEquals(roster.add("x", 0).id, roster.add("x", 0).id)
    }
}
