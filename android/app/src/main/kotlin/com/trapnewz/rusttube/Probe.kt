// Only for finding out what YouTube names. Goes away again.

package com.trapnewz.rusttube

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

object Probe {
    private fun say(words: String) = words.chunked(3000).forEach { Log.i("PROBE", it) }

    private fun all(el: JsonElement, key: String, out: MutableList<JsonElement> = mutableListOf()): List<JsonElement> {
        when (el) {
            is JsonObject -> for ((k, v) in el) if (k == key) out += v else all(v, key, out)
            is JsonArray -> el.forEach { all(it, key, out) }
            else -> {}
        }
        return out
    }

    private fun pictures(el: JsonElement) = (all(el, "thumbnails") + all(el, "sources")).joinToString(" | ") { list ->
        (list as? JsonArray)?.joinToString(",") { one -> (one as? JsonObject)?.let { "${it["width"]}x${it["height"]} ${it["url"].toString().take(60)}" } ?: "?" } ?: "?"
    }

    private fun ask(name: String, path: String, client: String, number: String, version: String, agent: String, extra: String): JsonElement? = runCatching {
        val body = """{"context":{"client":{"clientName":"$client","clientVersion":"$version","hl":"en","gl":"US"}},$extra}"""
        val request = Request.Builder().url("https://www.youtube.com/youtubei/v1/$path").header("User-Agent", agent)
            .header("X-Youtube-Client-Name", number).header("X-Youtube-Client-Version", version).post(body.toRequestBody("application/json".toMediaType())).build()
        YouTube.client.newCall(request).execute().use {
            val words = it.body.string()
            say("== $name: ${it.code}, ${words.length} letters")
            json.parseToJsonElement(words)
        }
    }.onFailure { say("== $name failed: $it") }.getOrNull()

    private const val DESKTOP = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
    private const val TELEVISION = "Mozilla/5.0 (Web0S; Linux/SmartTV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/85.0.4183.93/7.1 Safari/537.36 WebAppManager"
    private fun web(name: String, path: String, extra: String) = ask(name, path, "WEB", "1", "2.20260206.01.00", DESKTOP, extra)
    private fun tv(name: String, path: String, extra: String) = ask(name, path, "TVHTML5", "7", "7.20260311.12.00", TELEVISION, extra)

    private fun kinds(el: JsonElement) = listOf("tileRenderer", "videoRenderer", "compactVideoRenderer", "lockupViewModel", "shortsLockupViewModel").joinToString { "$it ${all(el, it).size}" }

    private fun size(address: String): String = runCatching {
        YouTube.client.newCall(Request.Builder().url(address).build()).execute().use {
            val bytes = it.body.bytes()
            val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            "${it.code} ${options.outWidth}x${options.outHeight} ${bytes.size}B"
        }
    }.getOrElse { it.toString() }

    fun run() = CoroutineScope(Dispatchers.IO).launch {
        val ids = LinkedHashSet<String>()
        var channel = "UCAuUUnT6oDeKwE6v1NGQxug"
        for (video in listOf("jNQXAC9IVRw", "dQw4w9WgXcQ")) {
            web("next $video", "next?prettyPrint=false", "\"videoId\":\"$video\"")?.let { reply ->
                say(kinds(reply))
                val cards = all(reply, "lockupViewModel")
                cards.take(4).forEach { say("card ${pictures(it)}") }
                if (video == "jNQXAC9IVRw") cards.firstOrNull()?.let { say("raw $it".take(6000)) }
                cards.forEach { card -> (card as? JsonObject)?.get("contentId")?.let { ids += it.toString().trim('"') } }
                say("ids ${cards.map { (it as? JsonObject)?.get("contentId") }}")
                say("tokens ${all(reply, "continuationCommand").size}")
            }
        }
        web("search", "search?prettyPrint=false", "\"query\":\"cats\"")?.let { reply ->
            say(kinds(reply))
            (all(reply, "videoRenderer") + all(reply, "lockupViewModel")).take(3).forEach { say("card ${pictures(it)}") }
        }
        for ((name, path, extra) in listOf(
            Triple("tv home", "browse?prettyPrint=false", "\"browseId\":\"FEwhat_to_watch\""),
            Triple("tv topics", "browse?prettyPrint=false", "\"browseId\":\"FEtopics\""),
            Triple("tv search", "search?prettyPrint=false", "\"query\":\"cats\""),
            Triple("tv next", "next?prettyPrint=false", "\"videoId\":\"dQw4w9WgXcQ\""),
            Triple("tv channel", "browse?prettyPrint=false", "\"browseId\":\"$channel\""),
        )) {
            tv(name, path, extra)?.let { reply ->
                say(kinds(reply))
                val tiles = all(reply, "tileRenderer")
                tiles.take(4).forEach { say("tile ${pictures(it)}") }
                tiles.firstOrNull { "TILE_CONTENT_TYPE_VIDEO" in it.toString() }?.let { say("raw $it".take(6000)) }
            }
        }
        for (fields in listOf("metadata/channelMetadataRenderer/avatar", "metadata.channelMetadataRenderer.avatar", "header", "metadata", "microformat")) {
            web("channel fields=$fields", "browse?prettyPrint=false&fields=$fields", "\"browseId\":\"$channel\"")?.let { say(it.toString().take(1500)) }
        }
        for (id in ids.take(14) + listOf("jNQXAC9IVRw", "dQw4w9WgXcQ", "AAAAAAAAAAA")) {
            say("$id hq720 ${size("https://i.ytimg.com/vi/$id/hq720.jpg")}, max ${size("https://i.ytimg.com/vi/$id/maxresdefault.jpg")}, sd ${size("https://i.ytimg.com/vi/$id/sddefault.jpg")}, hq ${size("https://i.ytimg.com/vi/$id/hqdefault.jpg")}")
        }
        say("== end")
    }
}
