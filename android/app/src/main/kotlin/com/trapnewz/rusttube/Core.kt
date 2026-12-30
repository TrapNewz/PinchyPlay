// The bridge to the Rust core, and what comes over it. core/src/lib.rs says what each
// function wants and gives.

package com.trapnewz.rusttube

import java.util.Locale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

val json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

object Core {
    init {
        System.loadLibrary("rusttube")
    }

    @JvmStatic
    private external fun call(name: String, input: ByteArray): ByteArray?

    /** Runs a function of the core. Nothing comes back if it did not work out. */
    fun run(name: String, input: ByteArray): ByteArray? = call(name, input)

    fun text(name: String, input: ByteArray): String? = run(name, input)?.decodeToString()

    inline fun <reified T> value(name: String, input: ByteArray): T? {
        val answer = text(name, input) ?: return null
        return runCatching { json.decodeFromString<T>(answer) }.getOrNull()
    }

    /** A line of JSON in front of raw bytes, for functions that need both. */
    fun joined(first: JsonObject, vararg rest: ByteArray): ByteArray {
        val line = first.toString().encodeToByteArray()
        val whole = ByteArray(line.size + 1 + rest.sumOf { it.size })
        line.copyInto(whole)
        whole[line.size] = '\n'.code.toByte()
        var at = line.size + 1
        for (part in rest) {
            part.copyInto(whole, at)
            at += part.size
        }
        return whole
    }
}

/** What is null is left out. */
fun fields(vararg pairs: Pair<String, Any?>): JsonObject = buildJsonObject {
    for ((name, value) in pairs) {
        val element: JsonElement = when (value) {
            null -> continue
            is JsonElement -> value
            is Boolean -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            else -> JsonPrimitive(value.toString())
        }
        if (element !is JsonNull) put(name, element)
    }
}

@Serializable
data class Channel(val name: String, val id: String? = null, val avatar: String? = null, val verified: Boolean = false) {
    /** Some lists leave the id out, and then the name has to do. */
    fun isSame(other: Channel): Boolean = if (id != null && other.id != null) id == other.id else name == other.name
}

@Serializable
enum class Kind {
    @SerialName("video") VIDEO,
    @SerialName("short") SHORT,
    @SerialName("playlist") PLAYLIST,
    @SerialName("channel") CHANNEL,
}

@Serializable
data class Item(
    val kind: Kind,
    val id: String,
    val title: String,
    val thumbnail: String? = null,
    val channel: Channel? = null,
    val views: String? = null,
    val age: String? = null,
    val length: String? = null,
    val live: Boolean = false,
    /** How much of it the account has watched, in percent. */
    val watched: Int? = null,
) {
    val isVideo get() = kind == Kind.VIDEO || kind == Kind.SHORT

    /** The length as a number, from "13:59:10". */
    val seconds: Double?
        get() {
            val parts = length?.split(":")?.map { it.toDoubleOrNull() ?: return null } ?: return null
            return if (parts.size > 1) parts.fold(0.0) { all, part -> all * 60 + part } else null
        }

    /** "1.4M views · 3 years ago" */
    val details get() = listOfNotNull(views, age).joinToString(" · ")

    companion object {
        /** Every account has these two, and nobody else can see them. */
        val watchLater get() = Item(Kind.PLAYLIST, "WL", said("Watch later"))
        val liked get() = Item(Kind.PLAYLIST, "LL", said("Liked videos"))

        fun isPrivate(id: String) = id == "WL" || id == "LL"
    }
}

@Serializable
enum class Layout {
    @SerialName("list") LIST,
    @SerialName("shelf") SHELF,
}

@Serializable
data class Block(val title: String? = null, val layout: Layout = Layout.LIST, val items: List<Item> = emptyList())

@Serializable
data class Feed(
    val blocks: List<Block> = emptyList(),
    val more: String? = null,
    /** What a page says about itself: "@TED", "28.1M subscribers", "5.9K videos". */
    val about: List<String>? = null,
) {
    val isEmpty get() = blocks.isEmpty()
    val items get() = blocks.flatMap { it.items }

    fun only(isWanted: (Item) -> Boolean) =
        copy(blocks = blocks.map { it.copy(items = it.items.filter(isWanted)) }.filter { it.items.isNotEmpty() })

    /** On a channel's own page YouTube leaves the channel out. */
    fun named(channel: Channel) =
        copy(blocks = blocks.map { block -> block.copy(items = block.items.map { if (it.kind == Kind.CHANNEL) it else it.copy(channel = channel) }) })

    /** The next part, without what is already there. */
    fun plus(next: Feed): Feed {
        val seen = items.mapTo(HashSet()) { it.kind to it.id }
        val all = blocks.toMutableList()
        for (block in next.blocks) {
            val new = block.items.filter { seen.add(it.kind to it.id) }
            if (new.isEmpty()) continue
            val last = all.lastOrNull()
            if (block.layout == Layout.LIST && last?.layout == Layout.LIST) {
                all[all.lastIndex] = last.copy(items = last.items + new)
            } else {
                all += block.copy(items = new)
            }
        }
        return copy(blocks = all, more = next.more)
    }
}

@Serializable
data class Chapter(val start: Double, val title: String)

@Serializable
data class Watch(
    val title: String? = null,
    val views: String? = null,
    val date: String? = null,
    val likes: String? = null,
    val description: String? = null,
    val channel: Channel? = null,
    val subscribers: String? = null,
    val next: Feed = Feed(),
    val comments: String? = null,
    val chapters: List<Chapter> = emptyList(),
)

@Serializable
data class Comment(
    val id: String,
    val author: String,
    val channel: String? = null,
    val avatar: String? = null,
    val text: String,
    val age: String? = null,
    val likes: String? = null,
    /** How many there are, and what to ask with for them. */
    val replies: String? = null,
    val more: String? = null,
    val pinned: Boolean = false,
    val creator: Boolean = false,
    val verified: Boolean = false,
)

@Serializable
data class CommentSort(val name: String, val token: String, val chosen: Boolean = false)

@Serializable
data class Comments(
    val count: String? = null,
    val sorts: List<CommentSort> = emptyList(),
    val items: List<Comment> = emptyList(),
    val more: String? = null,
)

/** What the account thinks of a video and its channel. The opinion is "like", "dislike" or "none". */
@Serializable
data class Standing(val subscribed: Boolean? = null, val opinion: String? = null)

@Serializable
data class Votes(val likes: String, val dislikes: String)

/** A playlist to save a video in, and whether it is in there already. */
@Serializable
data class Save(val id: String, val title: String, val has: Boolean = false)

@Serializable
data class Caption(val url: String, val language: String, val name: String, val automatic: Boolean = false)

@Serializable
data class Line(val start: Double, val end: Double, val words: String)

@Serializable
data class Stream(
    val itag: Int,
    val url: String,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Int = 0,
    val label: String? = null,
    val index: List<Long> = emptyList(),
    /** In bits a second */
    val bitrate: Long = 0,
    /** How much the whole file is. */
    @SerialName("size") val bytes: Long = 0,
) {
    /** The number in "1080p". For a tall video that is its width. */
    val size get() = if (width > 0) minOf(width, height) else height
}

@Serializable
data class Voice(val id: String, val language: String, val name: String)

@Serializable
data class Player(
    val problem: String? = null,
    @SerialName("wants_sign_in") val wantsSignIn: Boolean = false,
    val title: String? = null,
    val seconds: Double = 0.0,
    val live: Boolean = false,
    val hls: String? = null,
    val video: List<Stream> = emptyList(),
    val audio: Stream? = null,
    val voice: Voice? = null,
    val voices: List<Voice> = emptyList(),
    val simple: String? = null,
    val captions: List<Caption> = emptyList(),
)

@Serializable
data class SignInApp(val id: String, val secret: String)

@Serializable
data class SignInCode(val device: String, val user: String, val address: String, val wait: Double, val expires: Double)

@Serializable
data class SignInKey(val `is`: String, val access: String? = null, val refresh: String? = null, val seconds: Double? = null)

@Serializable
data class HistoryAddresses(val started: String, val progress: String, val start: Double? = null)

/** Seconds as "1:02:03". */
fun clock(seconds: Double): String {
    val all = seconds.coerceAtLeast(0.0).toLong()
    val (hours, minutes, rest) = Triple(all / 3600, all / 60 % 60, all % 60)
    return if (hours > 0) String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, rest) else String.format(Locale.ROOT, "%d:%02d", minutes, rest)
}
