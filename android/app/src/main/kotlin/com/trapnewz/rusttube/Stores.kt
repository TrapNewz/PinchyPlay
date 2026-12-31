// The lists behind the pages, and what the phone remembers about videos.

package com.trapnewz.rusttube

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

private val main = MainScope()
private val disk = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

/** A list that loads itself in parts. */
class ListModel {
    var feed by mutableStateOf(Feed())
    var isLoading by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    /** The next part didn't come. It is only asked for again when someone wants it. */
    var hasStopped by mutableStateOf(false)
        private set
    private var loading: Job? = null
    /** The part that is on its way. Another list has another one, so it never waits for this. */
    private var coming: String? = null
    /** The list came with the account, and so does the rest of it. */
    private var isMine = false

    /** `keeps` leaves what is there until the new list has come. */
    fun load(keeps: Boolean = false, work: suspend () -> Feed) {
        loading?.cancel()
        if (!keeps) feed = Feed()
        isLoading = true
        problem = null
        hasStopped = false
        loading = main.launch {
            try {
                val new = work()
                feed = new
                if (new.isEmpty) problem = said("Nothing here.")
            } catch (stop: CancellationException) {
                throw stop
            } catch (failed: Exception) {
                problem = failed.message
            }
            isLoading = false
        }
    }

    /** Asked for without the account first. A private one is only there with it. */
    fun loadPlaylist(id: String, keeps: Boolean = false) {
        load(keeps) {
            val isPrivate = Item.isPrivate(id)
            val feed = if (isPrivate) null else try {
                YouTube.playlist(id).takeIf { !it.isEmpty || !Account.isSignedIn }
            } catch (refused: Problem.Refused) {
                // Trouble at YouTube says nothing about the playlist.
                if (refused.status == 429 || refused.status >= 500 || !Account.isSignedIn) throw refused
                null
            }
            isMine = feed == null
            feed ?: YouTube.ownPlaylist(id, Account.key())
        }
    }

    fun morePlaylist() = more(if (isMine) "minemore" else "browsemore", isMine)

    fun clear() {
        loading?.cancel()
        feed = Feed()
        isLoading = false
        problem = null
        hasStopped = false
    }

    fun more(kind: String, account: Boolean = false, change: (Feed) -> Feed = { it }) {
        val token = feed.more ?: return
        if (coming == token) return
        coming = token
        hasStopped = false
        main.launch {
            try {
                val next = YouTube.more(token, kind, if (account) Account.key() else null)
                if (feed.more == token) feed = feed.plus(change(next))
            } catch (_: Problem) {
                if (feed.more == token) hasStopped = true
            } finally {
                if (coming == token) coming = null
            }
        }
    }
}

object HomeStore {
    val topics = listOf("Music", "Gaming", "News", "Technology", "Science", "Sports", "Cooking", "Comedy", "Animation", "Nature")
    val list = ListModel()

    /** Nothing stands for the person's own recommendations. */
    var topic by mutableStateOf<String?>(null)
        private set
    private var round = -1

    /**
     * What was on the screen, the last one last. YouTube often sends the same videos again, and then the ones that
     * nobody has seen yet come first.
     */
    private var seen: List<String> = emptyList()
    private lateinit var file: File
    private lateinit var seenFile: File

    val hasOwn get() = Account.isSignedIn || Watched.all.isNotEmpty()

    fun open(context: Context) {
        file = File(context.cacheDir, "home.json")
        seenFile = File(context.cacheDir, "seen.json")
        // The last list is there at once, the new one follows.
        runCatching { list.feed = json.decodeFromString<Feed>(file.readText()) }
        runCatching { seen = json.decodeFromString<List<String>>(seenFile.readText()) }
    }

    fun forgetSaved() {
        seen = emptyList()
        disk.launch {
            file.delete()
            seenFile.delete()
        }
        Logos.forget()
    }

    /** Called when a card comes onto the screen. */
    fun saw(item: Item) {
        if (topic == null && seen.lastOrNull() != item.id) seen = (seen - item.id + item.id).takeLast(200)
    }

    /** Once for each start and each account. Coming back from a channel must not throw away the place. */
    fun begin() {
        if (round == Account.round) return
        val isFirst = round == -1
        round = Account.round
        if (!isFirst) topic = null
        load(keeps = isFirst)
    }

    fun choose(new: String?) {
        // A second tap looks for something new.
        val isSame = new == topic
        topic = new
        load(keeps = isSame)
    }

    fun load(keeps: Boolean = false) {
        if (topic == null && !hasOwn) topic = topics[0]
        val topic = topic
        val mine = Account.round
        list.load(keeps) {
            if (topic != null) return@load YouTube.search(said(topic))
            val key = if (Account.isSignedIn) Account.key() else null
            val feed = fresh(if (key != null) YouTube.mine("home", key) else YouTube.basedOn(Watched.all), key)
            // Signed out meanwhile: what belongs to that account must not come back.
            if (mine == Account.round) {
                val seen = seen
                disk.launch {
                    runCatching { file.writeText(json.encodeToString(Feed.serializer(), feed)) }
                    runCatching { seenFile.writeText(json.encodeToString(seen)) }
                }
            }
            feed
        }
    }

    /** New videos on top. When there are hardly any, the next parts of the list help out. */
    private suspend fun fresh(first: Feed, key: String?): Feed {
        var feed = first
        for (part in 0 until 3) {
            val sorted = YouTube.sorted(feed, seen) ?: break
            feed = sorted.feed
            val token = feed.more
            if (part == 2 || sorted.new >= 6 || token == null) break
            feed = try {
                val next = YouTube.more(token, if (key == null) "watchmore" else "minemore", key)
                feed.plus(if (key == null) unwatched(next) else next)
            } catch (_: Problem) {
                break
            }
        }
        return feed
    }

    private fun unwatched(feed: Feed): Feed {
        val watched = Watched.all
        return feed.only { it.kind == Kind.VIDEO && it.id !in watched }
    }

    fun more() = when {
        topic != null -> list.more("searchmore")
        Account.isSignedIn -> list.more("minemore", account = true)
        else -> list.more("watchmore", change = ::unwatched)
    }
}

/** The channels someone subscribed to, with their pictures. */
object Subscribed {
    var channels by mutableStateOf<List<Channel>>(emptyList())
        private set
    private var round = -1
    private var asked = 0L

    fun load(again: Boolean = false) {
        if (!Account.isSignedIn) return clear()
        if (!again && round == Account.round && System.currentTimeMillis() - asked < 1_800_000) return
        if (round != Account.round) channels = emptyList()
        round = Account.round
        asked = System.currentTimeMillis()
        val mine = round
        main.launch {
            try {
                var feed = YouTube.mine("channels", Account.key())
                // The first ones can be shown while the others come.
                if (mine == round && channels.isEmpty()) take(feed)
                // Nobody needs more than a few hundred in a row.
                for (part in 0 until 6) {
                    val token = feed.more ?: break
                    feed = feed.plus(YouTube.more(token, "minemore", Account.key()))
                    if (feed.more == token) break
                }
                if (mine == round) take(feed)
            } catch (_: Problem) {
                // Asked again the next time.
                if (mine == round) asked = 0
            }
        }
    }

    private fun take(feed: Feed) {
        val new = feed.items.filter { it.kind == Kind.CHANNEL }.mapNotNull { it.channel }
        if (new.isNotEmpty()) channels = new
    }

    /** Someone subscribed to a channel or left it. YouTube's own list takes a while to know. */
    fun changed(channel: Channel, isSubscribed: Boolean) {
        if (round != Account.round) return
        val others = channels.filterNot { it.isSame(channel) }
        channels = if (isSubscribed) listOf(channel) + others else others
    }

    fun clear() {
        channels = emptyList()
        round = -1
        asked = 0
    }

    /** Lists for televisions leave the picture out, and then it is known from here. */
    fun picture(of: Channel?): String? = of?.let { channel -> channels.firstOrNull { it.isSame(channel) }?.avatar }
}

/**
 * Pictures of channels that a list left out. YouTube's pages for televisions, so all those of an account, never have
 * them. Asked for without the account, for the cards on the screen.
 */
object Logos {
    @Serializable
    private data class Logo(val address: String, val since: Long)

    /** By the channel's id, or by its name where a list has nothing else. */
    private var found by mutableStateOf<Map<String, Logo>>(emptyMap())
    private val asking = HashSet<String>()

    /** YouTube has none for these. */
    private val missing = HashSet<String>()
    private lateinit var file: File

    fun open(context: Context) {
        file = File(context.cacheDir, "logos.json")
        // Now and then a channel gets another one.
        val old = System.currentTimeMillis() - 30L * 86_400_000
        runCatching { found = json.decodeFromString<Map<String, Logo>>(file.readText()).filterValues { it.since > old } }
    }

    private fun key(channel: Channel) = channel.id ?: channel.name

    fun picture(of: Channel?): String? = of?.let { found[key(it)]?.address }

    suspend fun look(channel: Channel, video: String?) {
        val key = key(channel)
        if (channel.id == null && video == null) return
        // Not for a card that only flies past, and again when the internet was gone.
        for (wait in listOf(250L, 4000L, 15_000L)) {
            delay(wait)
            while (asking.size >= 4) delay(100)
            if (key in found || key in missing) return
            // Another card asks for the same channel.
            if (!asking.add(key)) continue
            // Goes on without the card: the next one may be of the same channel.
            main.launch { ask(key, channel.id, video) }.join()
        }
    }

    private suspend fun ask(key: String, channel: String?, video: String?) {
        try {
            val address = YouTube.logo(channel, video)
            if (address == null) {
                missing += key
                return
            }
            val oldest = if (found.size >= 500) found.minBy { it.value.since }.key else null
            found = (if (oldest != null) found - oldest else found) + (key to Logo(address, System.currentTimeMillis()))
            val all = found
            disk.launch { runCatching { file.writeText(json.encodeToString(all)) } }
        } catch (_: Problem) {
            // Asked again a little later.
        } finally {
            asking -= key
        }
    }

    fun forget() {
        found = emptyMap()
        missing.clear()
        disk.launch { file.delete() }
    }
}

/** The last few videos. Without an account they are what the recommendations are made from. */
object Watched {
    val all: List<String> get() = Settings.store.getString("watched", null)?.split(" ")?.filter { it.isNotEmpty() }.orEmpty()

    fun add(video: String) {
        if (!Settings.keepsWatched) return
        Settings.store.edit { putString("watched", (listOf(video) + all.filter { it != video }).take(30).joinToString(" ")) }
    }

    fun clear() = Settings.store.edit { remove("watched") }
}

/** Where someone stopped in a video. */
object Places {
    @Serializable
    data class Place(val item: Item, val seconds: Double, val length: Double, val whenLeft: Long) {
        val share get() = if (length > 0) (seconds / length).coerceIn(0.0, 1.0) else 0.0
        val isDone get() = share >= 0.95
    }

    var all by mutableStateOf<Map<String, Place>>(emptyMap())
        private set
    private lateinit var file: File

    fun open(context: Context) {
        file = File(context.noBackupFilesDir, "places.json")
        all = runCatching { json.decodeFromString<Map<String, Place>>(file.readText()) }.getOrDefault(emptyMap())
    }

    /** Videos to go on with, the last one first. */
    val unfinished: List<Item>
        get() = if (Settings.goesOn) all.values.filter { !it.isDone }.sortedByDescending { it.whenLeft }.take(10).map { it.item } else emptyList()

    /** How much of a video is seen already. What the account says counts when the phone knows nothing. */
    fun share(of: Item): Double? = if (Settings.goesOn) all[of.id]?.share ?: of.watched?.let { it / 100.0 } else null

    fun start(of: Item): Double? {
        if (!Settings.goesOn) return null
        val place = all[of.id]
        val seconds = place?.seconds ?: ((of.watched ?: return null) / 100.0 * (of.seconds ?: return null))
        return seconds.takeIf { (share(of) ?: 0.0) < 0.95 && it > 15 }
    }

    /** Just watched here, so this phone knows better than the account. */
    fun isFresh(video: String) = all[video]?.let { System.currentTimeMillis() - it.whenLeft < 300_000 } ?: false

    fun keep(item: Item, seconds: Double, length: Double) {
        if (!Settings.goesOn || length <= 60 || seconds <= 15) return
        val new = all + (item.id to Place(item, seconds, length, System.currentTimeMillis()))
        all = if (new.size > 100) new - new.minBy { it.value.whenLeft }.key else new
        write()
    }

    fun clear() {
        all = emptyMap()
        write()
    }

    private fun write() {
        val now = all
        disk.launch {
            // First beside it: the phone can end the app at any moment, and half a file is none.
            runCatching {
                val new = File(file.path + ".new")
                new.writeText(json.encodeToString(now))
                new.renameTo(file)
            }
        }
    }
}
