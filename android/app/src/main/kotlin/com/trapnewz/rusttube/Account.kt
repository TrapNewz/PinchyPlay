// The YouTube account. Signing in goes through Google's own page with a code, so the app
// never sees a password. What it gets is a key, and that stays on this phone. Each profile has
// its own, see Session.kt.

package com.trapnewz.rusttube

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object Account {
    sealed interface State {
        data object SignedOut : State
        data object Asking : State
        data class Code(val code: SignInCode) : State
        data object SignedIn : State
        data class Failed(val words: String) : State
    }

    var state by mutableStateOf<State>(State.SignedOut)
        private set
    val isSignedIn get() = state == State.SignedIn

    /** Grows when an account comes or goes: the next one can be another. */
    var round by mutableIntStateOf(0)
        private set

    private val scope = MainScope()
    private var signingIn: Job? = null
    private val sessions = Sessions { Session(Vault.of(it), ::renew, ::gone) }

    /** The sign-in of the profile that is open. */
    lateinit var session: Session
        private set

    /** Another profile with its own sign-in. The old session can still finish what it began. */
    fun open(drawer: Drawer) {
        signingIn?.cancel()
        session = sessions.of(drawer)
        round++
        state = if (session.isThere) State.SignedIn else State.SignedOut
    }

    /** Whether a profile has an account, also one that isn't open. */
    fun isSignedIn(drawer: Drawer): Boolean = sessions.of(drawer).let { if (it === session) isSignedIn else it.isThere }

    /** The profile is gone, and Google throws its key away. */
    fun remove(drawer: Drawer) = revoke(sessions.remove(drawer).forget())

    // Signing in and out

    fun signIn() {
        signingIn?.cancel()
        state = State.Asking
        signingIn = scope.launch {
            try {
                askForCode()
            } catch (stop: CancellationException) {
                throw stop
            } catch (problem: Exception) {
                state = State.Failed(problem.message.orEmpty())
            }
        }
    }

    fun stopSigningIn() {
        signingIn?.cancel()
        if (!isSignedIn) state = State.SignedOut
    }

    private suspend fun askForCode() {
        val session = session
        // Nobody signs in there.
        if (!session.isKept) throw Problem.SignedOut()
        val address = Core.text("script", YouTube.send("television")) ?: throw Problem.Unreadable()
        val app = Core.value<SignInApp>("app", YouTube.send("script", "url" to address)) ?: throw Problem.Unreadable()
        val reply = YouTube.send("code", "app" to app.id, "device" to UUID.randomUUID().toString(), anyStatus = true)
        val code = Core.value<SignInCode>("code", reply) ?: throw Problem.Unreadable()
        state = State.Code(code)

        var wait = code.wait
        val end = System.currentTimeMillis() + (code.expires * 1000).toLong()
        while (System.currentTimeMillis() < end) {
            delay((wait * 1000).toLong())
            // The phone can be offline for a moment when the person switches to the browser and back.
            val key = try {
                Core.value<SignInKey>("key", YouTube.send("key", "app" to app.id, "secret" to app.secret, "code" to code.device, anyStatus = true))
            } catch (_: Problem) {
                null
            } ?: continue
            when (key.`is`) {
                "slower" -> wait += 5
                "over", "gone" -> throw Problem.FromYouTube("Google did not accept the code. Try again.")
                "ready" -> {
                    if (key.access == null || key.refresh == null) throw Problem.Unreadable()
                    // Another profile was opened just now, and this account isn't its.
                    if (session !== this.session) throw CancellationException()
                    session.keep(Pass(app, key.refresh, key.access, Pass.end(key)))
                    round++
                    state = State.SignedIn
                    return
                }
            }
        }
        throw Problem.FromYouTube("The code ran out. Try again for a new one.")
    }

    fun signOut() {
        revoke(session.forget())
        forget()
    }

    /** Google then throws the key away as well. */
    private fun revoke(refresh: String?) {
        if (refresh != null) scope.launch { runCatching { YouTube.send("revoke", "refresh" to refresh, anyStatus = true) } }
    }

    /** Everything of the account goes, whoever ended it. */
    private fun forget() {
        HomeStore.forgetSaved()
        Subscribed.clear()
        round++
        state = State.SignedOut
    }

    /** Google doesn't know it anymore. Somebody can have signed in again or opened another profile meanwhile. */
    private fun gone(old: Session) {
        scope.launch { if (old === session && !old.isThere && isSignedIn) forget() }
    }

    // The key

    private suspend fun renew(old: Pass): SignInKey? =
        Core.value("key", YouTube.send("refresh", "app" to old.app.id, "secret" to old.app.secret, "refresh" to old.refresh, anyStatus = true))

    /** See [Sessions.key]. */
    suspend fun key(insteadOf: String): String = sessions.key(insteadOf)
}

/** Locked with a key that Android keeps in its own chip and never gives out. Backups don't have it. */
object Vault {
    private const val NAME = "RustTube"
    private const val WAY = "AES/GCM/NoPadding"
    private lateinit var store: SharedPreferences

    fun open(context: Context) {
        store = context.applicationContext.getSharedPreferences("account", Context.MODE_PRIVATE)
    }

    /** The first profile's is where the only account was before there were profiles. */
    fun of(drawer: Drawer): Safe? = if (drawer.isKept) Place(if (drawer.id == Profile.FIRST) "account" else "account.${drawer.id}") else null

    private fun key(): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keys.getKey(NAME, null) as? SecretKey)?.let { return it }
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(NAME, purposes)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    private class Place(private val name: String) : Safe {
        override fun read() = Vault.read(name)
        override fun write(words: String) = Vault.write(name, words)
        // Only this one: the others' are in the same file.
        override fun delete() = store.edit { remove(name) }
    }

    private fun read(name: String): String? = runCatching {
        val parts = store.getString(name, null)?.split(" ") ?: return null
        val (start, locked) = parts.map { Base64.decode(it, Base64.NO_WRAP) }
        val cipher = Cipher.getInstance(WAY).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, start)) }
        cipher.doFinal(locked).decodeToString()
    }.getOrNull()

    private fun write(name: String, words: String) {
        runCatching {
            val cipher = Cipher.getInstance(WAY).apply { init(Cipher.ENCRYPT_MODE, key()) }
            val locked = cipher.doFinal(words.encodeToByteArray())
            store.edit { putString(name, listOf(cipher.iv, locked).joinToString(" ") { Base64.encodeToString(it, Base64.NO_WRAP) }) }
        }
    }
}
