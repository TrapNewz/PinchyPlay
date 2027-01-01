// The sign-in of one profile, for as long as something needs it. Whoever wants something from
// YouTube takes the session that is open at once, before waiting for anything: the answer may
// come when another profile is open.

package com.trapnewz.rusttube

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/** What a sign-in is made of. */
@Serializable
data class Pass(val app: SignInApp, val refresh: String, val access: String, val until: Long) {
    val isFresh get() = System.currentTimeMillis() < until

    companion object {
        fun end(key: SignInKey) = System.currentTimeMillis() + (((key.seconds ?: 3600.0) - 120) * 1000).toLong()
    }
}

/** Where the sign-in of one profile lies. */
interface Safe {
    fun read(): String?
    fun write(words: String)
    fun delete()
}

/**
 * `safe` is null for the anonymous profile, where nobody can sign in. `renew` asks Google for another key, and `gone` is
 * told when Google doesn't know the account anymore.
 */
class Session(private val safe: Safe?, private val renew: suspend (Pass) -> SignInKey?, private val gone: (Session) -> Unit = {}) {
    val isKept = safe != null

    @Volatile private var pass: Pass? = safe?.read()?.let { runCatching { json.decodeFromString<Pass>(it) }.getOrNull() }

    /** Every key somebody got from here, to tell whose one is. */
    private val given: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Only one new key at a time. */
    private val renewing = Mutex()

    val isThere get() = pass != null

    fun gave(key: String) = key in given

    /** A key that works right now. It only lasts about an hour, so a new one is fetched when needed. */
    suspend fun key(insteadOf: String? = null): String {
        val now = pass ?: throw Problem.SignedOut()
        if (now.isFresh && now.access != insteadOf) return give(now.access)
        return renewing.withLock {
            // Somebody else may have got one while this waited.
            val old = pass ?: throw Problem.SignedOut()
            give(if (old.isFresh && old.access != insteadOf) old.access else refresh(old))
        }
    }

    private fun give(key: String): String {
        given += key
        return key
    }

    private suspend fun refresh(old: Pass): String {
        val key = renew(old)
        synchronized(this) {
            // Signed out meanwhile, or in with another account. The new key must not bring the old one back.
            if (pass?.refresh != old.refresh) throw Problem.SignedOut()
            if (key?.`is` == "ready" && key.access != null) {
                keep(Pass(old.app, key.refresh ?: old.refresh, key.access, Pass.end(key)))
                return key.access
            }
            // Google can also be out of order for a moment. That is no reason to sign out.
            if (key?.`is` != "gone") throw Problem.Unreadable()
            forget()
        }
        gone(this)
        throw Problem.SignedOut()
    }

    @Synchronized
    fun keep(new: Pass) {
        if (safe == null) return
        pass = new
        safe.write(json.encodeToString(new))
    }

    /** Gives back what Google should throw away as well. */
    @Synchronized
    fun forget(): String? {
        val old = pass
        pass = null
        safe?.delete()
        return old?.refresh
    }
}

/** One session for each profile that was open. */
class Sessions(private val make: (Drawer) -> Session) {
    private val all = ConcurrentHashMap<String, Session>()

    fun of(drawer: Drawer): Session = all.getOrPut(drawer.id) { make(drawer) }

    fun remove(drawer: Drawer): Session = of(drawer).also { all.remove(drawer.id) }

    /**
     * YouTube refused a key that should still work, so another one is needed. Only the profile that gave the old one can
     * say which: what was asked for one must never be asked again with the account of another.
     */
    suspend fun key(insteadOf: String): String = (all.values.firstOrNull { it.gave(insteadOf) } ?: throw Problem.SignedOut()).key(insteadOf)
}
