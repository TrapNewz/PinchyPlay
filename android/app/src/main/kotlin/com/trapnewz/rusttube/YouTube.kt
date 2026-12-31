// Carries the core's questions to YouTube and the replies back.

package com.trapnewz.rusttube

import android.media.MediaCodecList
import android.os.Build
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

private const val BOT = "YouTube takes this connection for a bot. " +
    "Signing in doesn't change that. " +
    "Turn off a VPN or change between Wi-Fi and mobile data, then try again."

sealed class Problem(words: String) : Exception(words) {
    class Offline : Problem(said("No connection to YouTube. Check your internet and try again."))
    class Refused(val status: Int) : Problem(said("YouTube did not answer the way it should (%lld).", status))
    class Unreadable : Problem(said("YouTube sent something PinchyPlay can't read. There may be a new version of PinchyPlay."))
    class SignedOut : Problem(said("Sign in to see this."))
    class FromYouTube(words: String) : Problem(said(words))

    /** YouTube wants to know who asks: for its bot check, or because of someone's age. */
    class Stranger(words: String) : Problem(if ("bot" in words.lowercase() || "机器人" in words) said(BOT) else words)
}

/** What the phone gets for one video: the core's reading, and the reply itself for building playlists from. */
class Loaded(val player: Player, val reply: ByteArray, val voice: String?)

@OptIn(ExperimentalCoroutinesApi::class)
object YouTube {
    /** Belongs to the streams, see `PLAYER_AGENT` in core/src/request.rs. */
    const val AGENT =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"

    /** Keeps no cookies and writes nothing to the disk. YouTube cannot use them to recognize the phone. */
    val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** The chip can decode AV1, which needs less data for the same picture. */
    val hasAv1: Boolean by lazy {
        Build.VERSION.SDK_INT >= 29 && MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { codec ->
            !codec.isEncoder && codec.isHardwareAccelerated && codec.supportedTypes.any { it.equals("video/av01", ignoreCase = true) }
        }
    }

    /** Goes on when the page that asked is gone: another one may want the same. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private class Kept<T>(val task: Deferred<T>) {
        val since = System.nanoTime()
        val isFresh get() = System.nanoTime() - since < TimeUnit.HOURS.toNanos(1)
    }

    private val pages = ConcurrentHashMap<String, Kept<Watch>>()
    private val players = ConcurrentHashMap<String, Kept<Loaded>>()
    private val indexes = ConcurrentHashMap<String, Deferred<ByteArray>>()
    private val visitorLock = Mutex()

    @Volatile private var visitor: String? = null

    /**
     * A code can be had alone, which is quick, or with the whole start page, as a browser gets
     * it. Once a quick one was refused, only the other way is used.
     */
    @Volatile private var isQuick = true

    /** The code that YouTube's video servers were asked about, see [isWelcome]. */
    @Volatile private var welcome: String? = null
    @Volatile private var stamp: Int? = null

    // Sending

    private val place: JsonObject
        get() {
            val here = Locale.getDefault()
            val language = when (here.language) {
                // There are two of them for YouTube, and it refuses the bare "zh".
                "zh" -> if (here.script == "Hant" || here.country in setOf("TW", "HK", "MO")) "zh-TW" else "zh-CN"
                // The old names Java still uses
                "iw" -> "he"
                "in" -> "id"
                "" -> "en"
                else -> here.language
            }
            return fields("language" to language, "country" to here.country.ifEmpty { "US" })
        }

    @Serializable
    private data class Wire(val url: String, val headers: Map<String, String> = emptyMap(), val body: String? = null)

    private fun request(ask: String, key: String?, vararg fields: Pair<String, Any?>): Request {
        val question = fields("ask" to ask, "key" to key, "place" to place, *fields).toString().encodeToByteArray()
        val wire = Core.value<Wire>("request", question) ?: throw Problem.Unreadable()
        val request = Request.Builder().url(wire.url)
        for ((name, value) in wire.headers) request.header(name, value)
        wire.body?.let { request.post(it.encodeToByteArray().toRequestBody()) }
        return request.build()
    }

    /** Asks and gives the reply as it came. Google answers "not yet" with an error status, and that is an answer, too. */
    suspend fun send(ask: String, vararg fields: Pair<String, Any?>, key: String? = null, anyStatus: Boolean = false): ByteArray =
        withContext(Dispatchers.Default) {
            try {
                load(request(ask, key, *fields), anyStatus)
            } catch (problem: Problem.Refused) {
                if (problem.status != 401 || key == null) throw problem
                load(request(ask, Account.key(insteadOf = key), *fields), anyStatus)
            }
        }

    private suspend fun load(request: Request, anyStatus: Boolean = false): ByteArray = suspendCancellableCoroutine { next ->
        val call = client.newCall(request)
        next.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = next.resumeWithException(Problem.Offline())

            override fun onResponse(call: Call, response: Response) {
                val answer = runCatching {
                    response.use {
                        if (!anyStatus && !it.isSuccessful) throw Problem.Refused(it.code)
                        it.body.bytes()
                    }
                }
                next.resumeWith(answer.recoverCatching { throw it as? Problem ?: Problem.Offline() })
            }
        })
    }

    private suspend fun get(address: String): ByteArray = load(Request.Builder().url(address).build())

    /** A stream's table of contents. Asked for as soon as the video is known, so that it is there when the player wants it. */
    suspend fun index(of: Stream): ByteArray = indexTask(of).await()

    private fun indexTask(stream: Stream): Deferred<ByteArray> {
        if (indexes.size > 40) indexes.clear()
        return indexes.getOrPut(stream.url) {
            scope.async {
                try {
                    if (stream.index.size != 2) throw Problem.Unreadable()
                    val range = "bytes=${stream.index[0]}-${stream.index[1]}"
                    load(Request.Builder().url(stream.url).header("User-Agent", AGENT).header("Range", range).build())
                } catch (problem: Exception) {
                    indexes.remove(stream.url)
                    throw problem
                }
            }
        }
    }

    // Lists

    private suspend fun feed(ask: String, vararg fields: Pair<String, Any?>, key: String? = null): Feed {
        val reply = send(ask, *fields, key = key)
        return withContext(Dispatchers.Default) {
            if (key == null && visitor == null) visitor = Core.text("visitor", reply)
            Core.value<Feed>(if (key == null) "feed" else "mine", reply) ?: throw Problem.Unreadable()
        }
    }

    suspend fun search(query: String) = feed("search", "query" to query)

    /** The code opens the tab with the newest videos. */
    suspend fun channel(id: String) = feed("browse", "id" to id, "params" to "EgZ2aWRlb3PyBgQKAjoA")

    suspend fun playlist(id: String) = feed("browse", "id" to "VL$id")

    /** The address of a channel's picture, or nothing where YouTube has none. */
    suspend fun logo(channel: String?, video: String?): String? =
        Core.text("logo", send("logo", "channel" to channel, "video" to video.takeIf { channel == null }))

    /** `kind` is `searchmore`, `browsemore`, `watchmore` or `minemore`. */
    suspend fun more(token: String, kind: String, key: String? = null): Feed {
        val before = held[token]
        if (before == null || key == null) return feed(kind, "token" to token, key = key)
        // Not forgotten earlier: without internet the same part is asked for again.
        return newest(before, send(kind, "token" to token, key = key)).also { held.remove(token) }
    }

    suspend fun mine(page: String, key: String): Feed =
        if (page == "subscriptions" && Settings.newestFirst) newest(emptyList(), send("mine", "page" to page, key = key)) else feed("mine", "page" to page, key = key)

    @Serializable
    private data class Newest(val feed: Feed, val held: List<Item> = emptyList())

    /**
     * Videos older than the part they came with, by the token of the next one. Also when there are none: that is how
     * the next one knows that it has to be sorted. Lists that nobody read to the end go after a while.
     */
    private val held: MutableMap<String, List<Item>> = Collections.synchronizedMap(object : LinkedHashMap<String, List<Item>>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Item>>) = size > 30
    })

    private suspend fun newest(before: List<Item>, reply: ByteArray): Feed = withContext(Dispatchers.Default) {
        val new = Core.value<Newest>("newest", Core.joined(fields("held" to json.encodeToJsonElement(before)), reply)) ?: throw Problem.Unreadable()
        new.feed.more?.let { held[it] = new.held }
        new.feed
    }

    /** A playlist only the person can see, like "Watch later". */
    suspend fun ownPlaylist(id: String, key: String) = feed("minelist", "id" to id, key = key)

    /** The person's own playlists and the ones they saved. */
    suspend fun playlists(key: String): Feed {
        val isPlaylist = { item: Item -> item.kind == Kind.PLAYLIST }
        var feed = try {
            mine("playlists", key).only(isPlaylist)
        } catch (_: Problem) {
            Feed()
        }
        if (feed.isEmpty) feed = mine("library", key).only(isPlaylist)
        // The first parts can hold only other things.
        repeat(5) {
            val token = feed.more
            if (feed.isEmpty && token != null) feed = feed.plus(more(token, "minemore", key).only(isPlaylist))
        }
        return feed
    }

    suspend fun suggestions(query: String): List<String> = try {
        Core.value<List<String>>("suggestions", send("suggest", "query" to query)).orEmpty()
    } catch (_: Problem) {
        emptyList()
    }

    /** Recommendations without an account: what YouTube would play after the last few videos, worked out on the phone. */
    suspend fun basedOn(watched: List<String>): Feed = coroutineScope {
        val wish = fields("watched" to JsonArray(watched.map(::JsonPrimitive)), "chance" to Random.nextLong(Long.MAX_VALUE))
        val starts = Core.value<List<String>>("starts", wish.toString().encodeToByteArray()).orEmpty()
        val replies = starts.map { video ->
            async {
                try {
                    send("watch", "video" to video)
                } catch (_: Problem) {
                    null
                }
            }
        }.awaitAll().filterNotNull()
        if (replies.isEmpty()) throw Problem.Offline()
        val parts = listOf(JsonArray(watched.map(::JsonPrimitive)).toString().encodeToByteArray()) + replies
        val input = ByteBuffer.allocate(parts.sumOf { 4 + it.size })
        for (part in parts) input.putInt(part.size).put(part)
        withContext(Dispatchers.Default) { Core.value<Feed>("mix", input.array()) } ?: throw Problem.Unreadable()
    }

    /** `new` is how many of them nobody has seen yet. */
    @Serializable
    data class Sorted(val feed: Feed, val new: Int)

    @Serializable
    private data class Shown(val feed: Feed, val seen: List<String>)

    /** What was on the screen already goes behind the others. */
    suspend fun sorted(feed: Feed, seen: List<String>): Sorted? = withContext(Dispatchers.Default) {
        Core.value<Sorted>("fresh", json.encodeToString(Shown.serializer(), Shown(feed, seen)).encodeToByteArray())
    }

    // Videos

    /** Starts loading before anyone asks for it, the moment a finger touches a card. */
    fun prepare(video: String) {
        pageTask(video)
        playerTask(video)
    }

    suspend fun page(video: String): Watch = pageTask(video).await()

    suspend fun player(video: String): Loaded = playerTask(video).await()

    /**
     * The video servers refuse this visitor. The same one would only be refused again, and what
     * was asked for already belongs to it, too.
     */
    fun changeVisitor() {
        visitor = null
        welcome = null
        isQuick = false
        players.clear()
    }

    /**
     * Some visitors only get about a megabyte of a video, and then "403" in the middle of it.
     * None of them may ask for more than that at once, so one question without an answer to load
     * shows it before anyone notices. Nothing means that this video can't tell. Learned from Opaline.
     */
    private suspend fun isWelcome(player: Player): Boolean? {
        val much = 2_100_000
        val stream = (listOfNotNull(player.audio) + player.video).firstOrNull { it.index.size == 2 && it.index[1] + 1 + much < it.bytes } ?: return null
        val from = stream.index[1] + 1
        val question = Request.Builder().url(stream.url).head().header("User-Agent", AGENT).header("Range", "bytes=$from-${from + much}").build()
        return try {
            withTimeoutOrNull(5000) {
                load(question)
                true
            }
        } catch (problem: Problem) {
            // A bad connection says nothing about the visitor.
            if (problem is Problem.Refused) problem.status != 403 else null
        }
    }

    private suspend fun ask(video: String, visitor: String?): Loaded {
        val reply = send("player", "video" to video, "visitor" to visitor)
        val voice = Settings.wantedVoice
        val player = Core.value<Player>("player", Core.joined(phone(voice), reply)) ?: throw Problem.Unreadable()
        player.problem?.let { throw if (player.wantsSignIn) Problem.Stranger(it) else Problem.FromYouTube(it) }
        return Loaded(player, reply, voice)
    }

    /**
     * Asks as another visitor when YouTube doesn't want the first one. Only about a third of them
     * are welcome everywhere.
     */
    private suspend fun find(video: String): Loaded {
        var refusals = 0
        val known = welcome
        /** Better than nothing: it plays for a while. */
        var last: Loaded? = null
        while (true) {
            val code = visitorCode()
            try {
                val loaded = ask(video, code)
                if (loaded.player.live || code != null && code == welcome || refusals >= 5) return loaded
                if (isWelcome(loaded.player) ?: return loaded) {
                    welcome = code
                    return loaded
                }
                last = loaded
            } catch (problem: Problem.Stranger) {
                // "Sign in to confirm you're not a bot" is about the visitor, and not about the account.
                if (refusals >= 3) {
                    // They all said the same, so it is about the video, like someone's age. The good one stays.
                    if (known != null && welcome == known) visitor = known
                    return last ?: throw problem
                }
                delay(400)
            }
            refusals++
            isQuick = false
            // Another video may have changed it already.
            if (visitor == code) visitor = null
        }
    }

    /** Another language is wanted from now on. */
    fun forgetPlayers() = players.clear()

    private fun pageTask(video: String): Deferred<Watch> {
        pages[video]?.takeIf { it.isFresh }?.let { return it.task }
        pages.values.removeAll { !it.isFresh }
        val task = scope.async {
            try {
                Core.value<Watch>("watch", send("watch", "video" to video)) ?: throw Problem.Unreadable()
            } catch (problem: Exception) {
                // Kept, it would still fail when the internet is back.
                pages.remove(video)
                throw problem
            }
        }
        pages[video] = Kept(task)
        if (task.isCompleted && task.getCompletionExceptionOrNull() != null) pages.remove(video)
        return task
    }

    private fun playerTask(video: String): Deferred<Loaded> {
        players[video]?.takeIf { it.isFresh }?.let { return it.task }
        players.values.removeAll { !it.isFresh }
        // Every card someone touches leaves a whole reply here.
        while (players.size >= 12) players.entries.minByOrNull { it.value.since }?.let { players.remove(it.key) }
        val task = scope.async {
            try {
                val loaded = find(video)
                val player = loaded.player
                if (!player.live) {
                    // The one the player starts with, see `START` in core/src/hls.rs.
                    (player.video.firstOrNull { it.size <= 480 } ?: player.video.lastOrNull())?.let(::indexTask)
                    player.audio?.let(::indexTask)
                }
                loaded
            } catch (problem: Exception) {
                // There can be a newer one already, for another visitor.
                val mine = currentCoroutineContext()[Job]
                players.computeIfPresent(video) { _, kept -> kept.takeIf { it.task !== mine } }
                throw problem
            }
        }
        players[video] = Kept(task)
        if (task.isCompleted && task.getCompletionExceptionOrNull() != null) players.remove(video)
        return task
    }

    private fun phone(voice: String?, vararg more: Pair<String, Any?>) = fields("av1" to hasAv1, "voice" to voice, *more)

    /** One of the playlists the player asks for: the list of qualities, or the pieces of one stream. */
    suspend fun playlist(name: String, loaded: Loaded): ByteArray? {
        val itag = name.toIntOrNull() ?: return Core.run("master", Core.joined(phone(loaded.voice), loaded.reply))
        val stream = (loaded.player.video + listOfNotNull(loaded.player.audio)).firstOrNull { it.itag == itag } ?: return null
        return Core.run("pieces", Core.joined(phone(loaded.voice, "itag" to itag, "reply" to loaded.reply.size), loaded.reply, index(stream)))
    }

    /** YouTube hands every visitor a code. PinchyPlay asks for a new one each time it starts and never with the account. */
    private suspend fun visitorCode(): String? = visitor ?: visitorLock.withLock {
        visitor ?: ((if (isQuick) codeFrom("visitor") else null) ?: codeFrom("browse", "id" to "FEwhat_to_watch")).also { visitor = it }
    }

    private suspend fun codeFrom(ask: String, vararg fields: Pair<String, Any?>): String? = try {
        Core.text("visitor", send(ask, *fields))
    } catch (_: Problem) {
        null
    }

    // Around a video

    suspend fun votes(video: String): Votes? = quietly { Core.value("votes", get("https://returnyoutubedislikeapi.com/votes?videoId=$video")) }

    suspend fun lines(caption: Caption): List<Line> = quietly { Core.value<List<Line>>("captions", get(caption.url + "&fmt=json3")) }.orEmpty()

    /** Asked for without the account, like the page of the video. */
    suspend fun comments(token: String): Comments = Core.value("comments", send("watchmore", "token" to token)) ?: throw Problem.Unreadable()

    private inline fun <T> quietly(work: () -> T?): T? = try {
        work()
    } catch (stop: CancellationException) {
        throw stop
    } catch (_: Exception) {
        null
    }

    // With an account

    /** Without the video only the channel is named. */
    suspend fun standing(video: String?, channel: String?, key: String): Standing? =
        quietly { Core.value("standing", send("standing", "video" to video, "channel" to channel, key = key)) }

    suspend fun like(video: String, like: String, key: String) {
        send("like", "video" to video, "like" to like, key = key)
    }

    suspend fun subscribe(channel: String, on: Boolean, key: String) {
        send("subscribe", "channel" to channel, "on" to on, key = key)
    }

    /** The playlists of the account, and which of them have the video. */
    suspend fun saves(video: String, key: String): List<Save> = Core.value("saves", send("saves", "video" to video, key = key)) ?: throw Problem.Unreadable()

    suspend fun save(video: String, list: String, on: Boolean, key: String) {
        val reply = send("save", "video" to video, "id" to list, "on" to on, key = key)
        if (Core.value<Boolean>("saved", reply) != true) throw Problem.FromYouTube("YouTube didn't save that.")
    }

    /** Public, with the name of the account. */
    suspend fun comment(video: String, text: String, key: String) {
        val reply = send("comment", "video" to video, "text" to text, key = key)
        if (Core.value<Boolean>("written", reply) != true) throw Problem.FromYouTube("YouTube didn't take the comment.")
    }

    suspend fun historyAddresses(video: String, key: String): HistoryAddresses? = quietly {
        val stamp = stamp ?: Core.text("stamp", send("front"))?.toIntOrNull()?.also { stamp = it }
        stamp?.let { Core.value("history", send("history", "video" to video, "stamp" to it, key = key)) }
    }

    /** One of the two reports that put a video into the account's history. */
    suspend fun report(address: String, play: String, from: Double, seconds: Double, started: Boolean, key: String) {
        quietly {
            val report = fields("address" to address, "play" to play, "from" to from, "seconds" to seconds, "started" to started)
            Core.text("report", report.toString().encodeToByteArray())?.let {
                load(Request.Builder().url(it).header("Authorization", "Bearer $key").build())
            }
        }
    }
}
