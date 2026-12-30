// Looks whether there is a newer Android version, once a day. The iPhone app has a list of
// its own, so the two can't be mixed up.

package com.trapnewz.rusttube

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Request

object Updates {
    @Serializable
    data class Version(val version: String, val news: String = "")

    private const val LIST = "https://raw.githubusercontent.com/TrapNewz/PinchyPlay/main/android.json"
    const val PAGE = "https://github.com/TrapNewz/PinchyPlay/releases/tag/android"

    var mine = ""
        private set
    var words by mutableStateOf("")
        private set
    /** What the popup is about, while there is one. */
    var offer by mutableStateOf<Version?>(null)
        private set

    fun open(context: Context) {
        mine = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        words = said("Version %@", mine)
    }

    suspend fun check() {
        words = said("Asking GitHub")
        val found = ask()
        words = when {
            found == null -> said("GitHub did not answer. Try again in a moment.")
            isNewer(found.version) -> said("There is a newer version.")
            else -> said("This is the newest version.")
        }
        if (found != null && isNewer(found.version)) offer = found
    }

    /** Each version is offered once. */
    suspend fun look() {
        val now = System.currentTimeMillis()
        val last = Settings.store.getLong("lookedForUpdates", 0)
        // A clock that was set back must not stop it for good.
        if (!Settings.tellsUpdates || now - last < 86_400_000 && last <= now) return
        val found = ask() ?: return
        Settings.store.edit { putLong("lookedForUpdates", now) }
        if (Settings.tellsUpdates && isNewer(found.version) && Settings.store.getString("offeredUpdate", null) != found.version) offer = found
    }

    fun wasShown() {
        offer?.let { shown -> Settings.store.edit { putString("offeredUpdate", shown.version) } }
        offer = null
    }

    /** By numbers, so that 0.1.10 is newer than 0.1.9. */
    fun isNewer(other: String, than: String = mine): Boolean {
        val (a, b) = listOf(other, than).map { one -> one.split(".").map { it.toIntOrNull() ?: 0 } }
        for (place in 0 until maxOf(a.size, b.size)) {
            val (left, right) = a.getOrElse(place) { 0 } to b.getOrElse(place) { 0 }
            if (left != right) return left > right
        }
        return false
    }

    private suspend fun ask(): Version? = withContext(Dispatchers.IO) {
        runCatching {
            YouTube.client.newCall(Request.Builder().url(LIST).build()).execute().use { reply ->
                if (reply.isSuccessful) json.decodeFromString<Version>(reply.body.string()) else null
            }
        }.getOrNull()
    }
}
