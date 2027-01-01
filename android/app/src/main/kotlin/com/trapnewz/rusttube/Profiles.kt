// Who is watching. Each profile has its own sign-in, its own history and its own lists, and one
// of them saves nothing at all. The same as app/Sources/Profiles.swift.

package com.trapnewz.rusttube

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data class Profile(
    val id: String,
    val name: String,
    /** A place in [colors]. */
    val color: Int = 0,
) {
    val isAnonymous get() = id == anonymous.id
    /** The name someone typed in stays as it is. */
    val title get() = if (isAnonymous) said("Anonymous") else name
    /** Some letters and all emojis are two characters long. */
    val letter: String
        get() = name.trim().let { if (it.isEmpty()) "?" else it.substring(0, it.offsetByCodePoints(0, 1)).uppercase() }
    val paint get() = if (isAnonymous) "#3c4043" else colors[abs(color % colors.size)]

    companion object {
        /** What was in the app before there were profiles. */
        const val FIRST = "first"

        /** Always there, and never in the list that is saved. */
        val anonymous = Profile("anonymous", "Anonymous")

        /** White letters can be read on all of them. */
        val colors = listOf("#c2185b", "#7b1fa2", "#3949ab", "#0277bd", "#00796b", "#558b2f", "#c75300", "#6d4c41")
    }
}

/** Where small things are kept: in a file of the phone, and in memory while the app is tested. */
interface Shelf {
    fun get(name: String): Any?

    /** Nothing takes it away. */
    fun put(name: String, value: Any?)
}

class Prefs(private val store: SharedPreferences) : Shelf {
    override fun get(name: String): Any? = store.all[name]

    override fun put(name: String, value: Any?) = store.edit {
        when (value) {
            null -> remove(name)
            is Boolean -> putBoolean(name, value)
            else -> putString(name, value.toString())
        }
    }
}

/** Everything the app keeps, for all profiles. */
class Room(val shelf: Shelf, val files: File, val caches: File)

/**
 * Where a profile keeps its things. This is the only place that knows it, and for the anonymous one the answer is
 * always: nowhere.
 */
class Drawer(val id: String, private val room: Room) {
    val isKept = id != Profile.anonymous.id

    /** It keeps everything where the app had it before, so nothing has to be moved and nothing can get lost on the way. */
    private val isFirst = id == Profile.FIRST

    private fun key(name: String) = if (isFirst) name else "$id.$name"

    fun value(name: String): Any? = if (isKept) room.shelf.get(key(name)) else null

    /** `usual` is for a profile that hasn't chosen yet, and the anonymous one never keeps anything. */
    fun bool(name: String, usual: Boolean): Boolean = isKept && value(name) as? Boolean ?: usual

    fun set(value: Any?, name: String) {
        if (isKept) room.shelf.put(key(name), value)
    }

    fun file(name: String): File? = place(name, room.files)

    /** Android may empty this one. */
    fun cache(name: String): File? = place(name, room.caches)

    private fun place(name: String, folder: File): File? {
        if (!isKept) return null
        val mine = if (isFirst) folder else File(folder, "profiles/$id")
        mine.mkdirs()
        return File(mine, name)
    }

    /** Everything but the sign-in, which [Account] takes back first. */
    fun empty() {
        if (!isKept) return
        for (name in names) set(null, name)
        for (file in files.mapNotNull(::file) + caches.mapNotNull(::cache)) file.delete()
        if (!isFirst) for (folder in listOf(room.files, room.caches)) File(folder, "profiles/$id").deleteRecursively()
    }

    /** Only where videos were left. */
    fun forgetPlaces() {
        file(PLACES)?.delete()
    }

    companion object {
        const val PLACES = "places.json"
        private val names = listOf("keepsHistory", "keepsWatched", "watched", "keepsSearches", "searches")
        private val files = listOf(PLACES, "$PLACES.new")
        private val caches = listOf("home.json", "seen.json", "logos.json")
    }
}

/** The list of profiles, and which one is open. */
class Roster(private val room: Room) {
    /** What the app does when it starts. Coming back to it is no start. */
    enum class Start { LAST, ASK }

    /** Without the anonymous one. Never empty. */
    var all by mutableStateOf(read())
        private set

    /** Also the anonymous one: Android ends apps without a word, and nobody should leave something in their account by mistake. */
    var current by mutableStateOf(named(room.shelf.get("profile")) ?: all[0])
        private set

    private var chosenStart by mutableStateOf(Start.entries.firstOrNull { it.name.lowercase() == room.shelf.get("profileStart") } ?: Start.LAST)
    var start: Start
        get() = chosenStart
        set(new) {
            chosenStart = new
            room.shelf.put("profileStart", new.name.lowercase())
        }

    private var shows by mutableStateOf(room.shelf.get("showsProfiles") as? Boolean ?: true)
    /** Turned off, the profiles are out of the way. What is in them stays. */
    var isShown: Boolean
        get() = shows
        set(new) {
            shows = new
            room.shelf.put("showsProfiles", new)
        }

    /** Whether the app has to ask now, if it has just started. */
    val asksFirst get() = isShown && start == Start.ASK

    fun drawer(of: Profile = current) = Drawer(of.id, room)

    private fun named(id: Any?) = if (id == Profile.anonymous.id) Profile.anonymous else all.firstOrNull { it.id == id }

    fun open(new: Profile) {
        if (!current.isAnonymous) room.shelf.put("profileBefore", current.id)
        current = new
        room.shelf.put("profile", new.id)
    }

    /** The one to go back to from the anonymous one. */
    val before get() = all.firstOrNull { it.id == room.shelf.get("profileBefore") } ?: all[0]

    /** A name of its own, for whoever doesn't want to think of one. */
    val freeName get() = (2..100).map { said("Profile %lld", it) }.firstOrNull { name -> all.none { it.name == name } }.orEmpty()

    val freeColor get() = Profile.colors.indices.firstOrNull { color -> all.none { it.color == color } } ?: (all.size % Profile.colors.size)

    val hasRoom get() = all.size < MOST

    fun add(name: String, color: Int): Profile {
        val new = Profile(UUID.randomUUID().toString(), name, color)
        all = all + new
        write()
        return new
    }

    fun change(profile: Profile) {
        if (all.none { it.id == profile.id }) return
        all = all.map { if (it.id == profile.id) profile else it }
        if (current.id == profile.id) current = profile
        write()
    }

    /** Somebody has to be there. */
    fun canRemove(profile: Profile) = all.size > 1 && all.any { it.id == profile.id }

    fun remove(profile: Profile) {
        if (!canRemove(profile) || profile.id == current.id) return
        all = all.filter { it.id != profile.id }
        write()
    }

    private fun read(): List<Profile> =
        (room.shelf.get("profiles") as? String)?.let { runCatching { json.decodeFromString<List<Profile>>(it) }.getOrNull() }?.ifEmpty { null }
            ?: listOf(Profile(Profile.FIRST, said("Me")))

    private fun write() = room.shelf.put("profiles", json.encodeToString(all))

    companion object {
        const val MOST = 12
    }
}

/** Opens one profile after the other, and sees to it that nothing of the last one stays. */
object Profiles {
    private val scope = MainScope()
    private lateinit var context: Context
    lateinit var roster: Roster
        private set

    /** The app just started and waits for an answer. Nothing is loaded for anybody until then. */
    var isAsking by mutableStateOf(false)
        private set

    /** One profile is on its way out and the next one isn't there yet. */
    var isChanging by mutableStateOf(false)
        private set

    /** Grows with every change, so that all screens are built anew and none keeps something. */
    var round by mutableIntStateOf(0)
        private set

    val current get() = roster.current

    /** What a link from another app wants to open. It waits until it is clear who is there. */
    private var link: (() -> Unit)? = null
    val hasLink get() = link != null

    fun whenOpen(work: () -> Unit) {
        if (isAsking || isChanging) link = work else work()
    }

    fun forgetLink() {
        link = null
    }

    private fun openLink() {
        if (isAsking || isChanging) return
        val work = link
        link = null
        work?.invoke()
    }

    /** Once for each start of the app, and not when its window comes back. */
    fun open(context: Context) {
        this.context = context.applicationContext
        roster = Roster(Room(Prefs(Settings.store), context.noBackupFilesDir, context.cacheDir))
        isAsking = roster.asksFirst
        openStores()
    }

    private fun openStores() {
        val drawer = roster.drawer()
        Settings.open(drawer)
        Account.open(drawer)
        Places.open(drawer)
        Logos.open(drawer)
        HomeStore.open(drawer)
        Searches.open(drawer)
    }

    /** Ends everything of this profile and opens another one. `stays` on You, for a new one that wants to sign in. */
    fun choose(new: Profile, stays: Boolean = false) {
        if (isChanging) return
        // Asked at the start, and it is the one that is open already.
        if (new.id == current.id) {
            isAsking = false
            return openLink()
        }
        isChanging = true
        scope.launch {
            // The screens go first, or they would show the new profile's things for a moment, and load for it what the
            // old one had open.
            delay(60)
            val wasAsked = isAsking
            change(new, stays)
            isAsking = false
            isChanging = false
            // Whoever was asked a moment ago knows it.
            if (!wasAsked) tell()
            openLink()
        }
    }

    private suspend fun change(new: Profile, stays: Boolean = false) {
        // Where the video was left still belongs to the old one.
        Saving.leaveProfile()
        Playing.leaveProfile()
        Ahead.leaveProfile()
        // What is still written has to be there when somebody comes back at once.
        settle()
        roster.open(new)
        openStores()
        Subscribed.clear()
        Colors.forgetVideo()
        Sharp.changeProfile(context)
        // YouTube must not see the two as one visitor.
        YouTube.changeProfile()
        Router.leaveProfile(if (stays) Router.Tab.YOU else null)
        round++
    }

    private fun tell() {
        if (current.isAnonymous) Saving.tell(said("Anonymous: nothing is saved"), Sunglasses) else Saving.tell(said("Watching as %@", current.name), Icons.Rounded.Person)
    }

    /**
     * Somebody swiped the app away. Android can still keep it in memory, but for them it is closed: nothing anonymous is
     * left when they open it again, and the question comes again, too.
     */
    fun close() {
        if (isAsking || isChanging) return
        isAsking = roster.asksFirst
        if (!current.isAnonymous) return
        isChanging = true
        scope.launch {
            change(current)
            isChanging = false
            openLink()
        }
    }

    /** The sign-in and everything it had here. What is in the YouTube account stays there. */
    fun remove(profile: Profile) {
        if (isChanging || !roster.canRemove(profile)) return
        isChanging = profile.id == current.id
        scope.launch {
            if (profile.id == current.id) {
                delay(60)
                change(roster.all.first { it.id != profile.id })
                tell()
            }
            roster.remove(profile)
            val drawer = roster.drawer(profile)
            Account.remove(drawer)
            settle()
            drawer.empty()
            // Among the pictures are the ones of its videos.
            Sharp.forget(context)
            isChanging = false
            openLink()
        }
    }

    /** Somebody turned off going on where a video was left, and that is for all of them. */
    fun forgetPlaces() {
        Places.clear()
        scope.launch {
            settle()
            for (profile in roster.all) if (profile.id != current.id) roster.drawer(profile).forgetPlaces()
        }
    }
}

/** The last searches of a profile, on this phone only. */
object Searches {
    private var drawer: Drawer? = null
    var all by mutableStateOf<List<String>>(emptyList())
        private set
    private var keeps by mutableStateOf(false)

    fun open(drawer: Drawer) {
        this.drawer = drawer
        keeps = drawer.bool("keepsSearches", usual = true)
        all = (drawer.value("searches") as? String)?.split("\n")?.filter { it.isNotEmpty() }.orEmpty()
    }

    var isKept: Boolean
        get() = keeps
        set(new) {
            keeps = new && drawer?.isKept == true
            drawer?.set(new, "keepsSearches")
            if (!new) clear()
        }

    fun add(query: String) {
        if (!keeps) return
        all = (listOf(query) + all.filter { it != query }).take(12)
        drawer?.set(all.joinToString("\n"), "searches")
    }

    fun clear() {
        all = emptyList()
        drawer?.set(null, "searches")
    }
}
