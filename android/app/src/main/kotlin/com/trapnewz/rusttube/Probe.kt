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
        web("next", "next?prettyPrint=false", "\"videoId\":\"jNQXAC9IVRw\"")?.let { reply ->
            all(reply, "lockupViewModel").forEach { card -> (card as? JsonObject)?.get("contentId")?.let { ids += it.toString().trim('"') } }
        }
        for (id in ids.take(12) + listOf("jNQXAC9IVRw", "dQw4w9WgXcQ")) {
            val names = listOf("vi/$id/hq720.jpg", "vi_webp/$id/hq720.webp", "vi_webp/$id/maxresdefault.webp", "vi/$id/sddefault.jpg", "vi_webp/$id/sddefault.webp", "vi_webp/$id/hqdefault.webp")
            say("$id " + names.joinToString { it.substringAfter("$id/") + " " + size("https://i.ytimg.com/$it") })
        }
        val fields = listOf(
            "contents/twoColumnWatchNextResults/results/results/contents/videoSecondaryInfoRenderer/owner/videoOwnerRenderer(title,thumbnail)",
            "contents/twoColumnWatchNextResults/results/results/contents/videoSecondaryInfoRenderer/owner/videoOwnerRenderer(thumbnail,navigationEndpoint/browseEndpoint/browseId)",
            "contents.twoColumnWatchNextResults.results.results.contents.videoSecondaryInfoRenderer.owner.videoOwnerRenderer.thumbnail",
        )
        for (one in fields) web("owner $one", "next?prettyPrint=false&fields=$one", "\"videoId\":\"dQw4w9WgXcQ\"")?.let { say(it.toString().take(1500)) }
        for (kind in listOf("s68", "s176", "s240", "s900")) say("$kind ${size("https://yt3.googleusercontent.com/ytc/AIdro_koIFcCOrvh0KThLNOiazAIDu6hcs8bjkGNwe1f6A_OYm8=$kind-c-k-c0x00ffffff-no-rj")}")
        // Home for televisions without anybody, and a video's page there: is the channel named in the menu?
        tv("tv next", "next?prettyPrint=false", "\"videoId\":\"dQw4w9WgXcQ\"")?.let { reply ->
            say("menus " + all(reply, "tileRenderer").take(6).joinToString { tile -> all(tile, "browseId").toString() })
        }
        tv("tv music", "browse?prettyPrint=false", "\"browseId\":\"FEtopics_music\"")?.let { reply ->
            say(kinds(reply))
            all(reply, "tileRenderer").take(3).forEach { say("tile ${pictures(it)} ${all(it, "browseId")}") }
            all(reply, "tileRenderer").firstOrNull()?.let { say("raw $it".take(3000)) }
        }
        say("== end")
    }
}
