// What people chose. Everything is kept on this phone only.

package com.trapnewz.rusttube

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.edit
import java.util.Locale
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** A choice that is saved at once, and that the screen follows. */
private class Saved<T>(private val name: String, private val usual: T) : ReadWriteProperty<Any?, T> {
    // Read when it is needed first: the choices are made before the file is open.
    private val state by lazy { mutableStateOf(read()) }

    @Suppress("UNCHECKED_CAST")
    private fun read(): T = (Settings.store.all[name] as? T) ?: usual

    override fun getValue(thisRef: Any?, property: KProperty<*>): T = state.value

    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        state.value = value
        Settings.store.edit {
            when (value) {
                is Boolean -> putBoolean(name, value)
                is Int -> putInt(name, value)
                is Float -> putFloat(name, value)
                is String -> putString(name, value)
            }
        }
    }
}

/** One that each profile makes for itself. The anonymous one keeps nothing, whatever anyone chooses. */
private class Own(private val name: String) : ReadWriteProperty<Any?, Boolean> {
    private val state = mutableStateOf(false)
    private var drawer: Drawer? = null

    fun open(drawer: Drawer) {
        this.drawer = drawer
        state.value = drawer.bool(name, usual = true)
    }

    override fun getValue(thisRef: Any?, property: KProperty<*>): Boolean = state.value

    override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
        state.value = value && drawer?.isKept == true
        drawer?.set(value, name)
    }
}

object Settings {
    lateinit var store: SharedPreferences
        private set

    fun open(context: Context) {
        store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        // Up to 0.3.9 one choice was for both, and nobody should load more than before.
        if ("shortsHeight" !in store && "height" in store) store.edit { putInt("shortsHeight", store.getInt("height", 0)) }
    }

    /** Another profile is open. */
    fun open(drawer: Drawer) {
        for (one in listOf(ownHistory, ownWatched)) one.open(drawer)
    }

    // Watching
    var autoplays by Saved("autoplays", true)
    var goesOn by Saved("goesOn", true)
    var slides by Saved("slides", true)
    var showsDislikes by Saved("showsDislikes", true)
    var usualSpeed by Saved("usualSpeed", 1f)
    var holdSpeed by Saved("holdSpeed", 2f)
    /** The tallest picture, 0 for automatic. */
    var height by Saved("height", 0)
    /** The same for Shorts. */
    var shortsHeight by Saved("shortsHeight", 0)
    /** The core chooses the automatic quality, and not Android's player. From the next video on. */
    var leadsQuality by Saved("leadsQuality", true)
    /** Bits in a second, as they were the last time. */
    var wifiSpeed by Saved("wifiSpeed", 0)
    var mobileSpeed by Saved("mobileSpeed", 0)
    var voice by Saved("voice", "original")
    /** Goes on above other apps when someone leaves the app. */
    var opensPip by Saved("opensPip", true)
    var hasPipButton by Saved("hasPipButton", true)
    var likesByTap by Saved("likesByTap", true)
    var sharesOnVideo by Saved("sharesOnVideo", true)
    /** The name of the chapter beside the time. It opens all of them. */
    var showsChapters by Saved("showsChapters", true)
    /** Watch later and the playlists of the account */
    var saves by Saved("saves", true)
    /** Light from the video on a black page. Many take black to save power, and light on it needs some. */
    var isAmbient by Saved("ambient", false)
    /** With automatic quality nothing is loaded that the screen can't show. */
    var savesInternet by Saved("savesInternet", true)
    /** The next video is prepared before anyone taps it, see Ahead.kt. */
    var startsSooner by Saved("startsSooner", true)

    // Lists
    var hidesShorts by Saved("hidesShorts", false)

    /** After how many Shorts the app asks for a break, 0 for never, and how many minutes one takes. */
    var breakAfter by Saved("breakAfter", 0)
    var breakLast by Saved("breakLast", 20)
    var breakMinutes by Saved("breakMinutes", 5)
    /** The subscriptions by age. Turned off, they stay the way YouTube sorts them. */
    var newestFirst by Saved("newestFirst", true)
    var suggests by Saved("suggests", true)

    // Getting around
    /** The names of the tabs that aren't in the dock, with commas. */
    var hiddenTabs by Saved("hiddenTabs", "")
    var hidesDock by Saved("hidesDock", true)
    var tapsRefresh by Saved("tapsRefresh", true)
    var hasTopButton by Saved("hasTopButton", true)
    var crabDances by Saved("crabDances", true)

    // Look
    var color by Saved("color", "blue")
    /** "system", "light" or "dark" */
    var mode by Saved("mode", "system")
    var isBlack by Saved("black", false)
    /** The name of an [AppIcon], and nothing for the one the app came with. */
    var icon by Saved("icon", "")

    // Privacy
    private val ownHistory = Own("keepsHistory")
    private val ownWatched = Own("keepsWatched")
    var keepsHistory by ownHistory
    var keepsWatched by ownWatched

    // Reports that are being written
    var bugTitle by Saved("bugTitle", "")
    var bugWords by Saved("bugWords", "")
    var ideaTitle by Saved("ideaTitle", "")
    var ideaWords by Saved("ideaWords", "")

    // Updates
    var tellsUpdates by Saved("tellsUpdates", true)

    /** The language a video wants to be in. Nothing means the original. */
    val wantedVoice: String?
        get() = when (voice) {
            "original" -> null
            "phone" -> Locale.getDefault().toLanguageTag()
            else -> voice
        }

    val languages = listOf("en", "fr", "es", "de", "pt", "it", "nl", "pl", "ru", "uk", "tr", "ar", "hi", "id", "ja", "ko", "zh")
    val speeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f, 4f, 5f)

    fun speedName(speed: Float) = if (speed == 1f) said("Normal") else "${speed.toString().removeSuffix(".0")}×"
}
