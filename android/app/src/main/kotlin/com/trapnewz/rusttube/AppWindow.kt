// The window: the pages, the video above them and the dock.

package com.trapnewz.rusttube

import android.app.Application
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.OrientationEventListener
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        readWords(this)
        Settings.open(this)
        Vault.open(this)
        Profiles.open(this)
        Playing.open(this)
        Ahead.open(this)
        Networks.open(this)
        Updates.open(this)
        Sharp.open()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Someone chose another language.
        readWords(this)
    }
}

class AppWindow : ComponentActivity() {
    val hasPip get() = packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    private val isLarge get() = resources.configuration.smallestScreenWidthDp >= 560
    private lateinit var tilt: OrientationEventListener

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        tilt = Tilt()
        setContent {
            Themed(this) {
                Entrance { Main() }
                // What is on the screen must not stay in the list of open apps. Pictures of the screen still work.
                val isAnonymous = Profiles.current.isAnonymous
                LaunchedEffect(isAnonymous) { if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!isAnonymous) }
                val (isFull, isPlaying, isOpen) = Triple(Playing.isFull, Playing.isPlaying, Playing.isOpen)
                // The next video can be a tall one, and a phone can be unfolded.
                LaunchedEffect(isFull, Playing.ratio >= 1, LocalConfiguration.current.smallestScreenWidthDp) { turn(isFull) }
                LaunchedEffect(isPlaying, isOpen, Playing.ratio, Settings.opensPip) {
                    if (isPlaying && isOpen) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    if (hasPip) runCatching { setPictureInPictureParams(pipParams()) }
                }
                val isDark = isDark()
                // On Android 8 and 9 the bar at the bottom has a color of its own, which has to go with the app and not with the phone.
                LaunchedEffect(isDark) {
                    enableEdgeToEdge(
                        SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { isDark },
                        SystemBarStyle.auto(AndroidColor.argb(0xe6, 0xff, 0xff, 0xff), AndroidColor.argb(0x80, 0x1b, 0x1b, 0x1b)) { isDark },
                    )
                }
                // Also after every turn: the clock is dark again then, if the phone is in light mode.
                LaunchedEffect(isDark, isFull, isOpen, LocalConfiguration.current) {
                    // Above a video the clock is always white.
                    WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !isDark && !isOpen
                    WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = !isDark
                }
            }
        }
        // From the list of open apps it comes with the old link again. One that still waited for an answer is new.
        val isNew = savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
        if (isNew || savedInstanceState?.getBoolean("waits") == true && !Profiles.hasLink) open(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        open(intent)
    }

    /**
     * Android keeps this outside of the app, also after it ended. Scrolled places and half a text could end up in another
     * profile then, or stay from the anonymous one, so it gets nothing of it.
     */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.clear()
        outState.putBoolean("waits", Profiles.hasLink)
    }

    /** A link to a video, opened or shared from another app. */
    private fun open(intent: Intent?) {
        val words = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        } ?: return
        val video = videoIn(words)
        // Nothing is opened before it is clear for whom.
        Profiles.whenOpen {
            if (video != null) {
                Playing.open(Item(Kind.VIDEO, video, "", "https://i.ytimg.com/vi/$video/hqdefault.jpg"), from = startIn(words))
            } else {
                placeIn(words)?.let(Router::show)
            }
        }
    }

    private var wentBack = false

    /** Before Android 12 the back button ends up here, and that isn't closing it. */
    override fun finish() {
        wentBack = true
        super.finish()
    }

    override fun onDestroy() {
        if (isFinishing && !wentBack) Profiles.close()
        super.onDestroy()
    }

    // Full screen

    private fun turn(isFull: Boolean) {
        val bars = WindowInsetsControllerCompat(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (isFull) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
        // A large screen has room in every direction, and so has a tall video on a phone.
        requestedOrientation = when {
            isLarge -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            isFull && Playing.ratio >= 1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        if (!isFull) window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
    }

    /** Full screen when someone turns the phone while a video is open. */
    private inner class Tilt : OrientationEventListener(this) {
        private var wasSideways: Boolean? = null

        override fun onOrientationChanged(degrees: Int) {
            if (degrees == ORIENTATION_UNKNOWN || isLarge) return
            val isSideways = when (degrees) {
                in 70..110, in 250..290 -> true
                in 0..20, in 340..360 -> false
                else -> return
            }
            val before = wasSideways
            wasSideways = isSideways
            // Only a turn counts, so the full screen button keeps its word.
            if (before == null || before == isSideways || !Playing.isOpen || Playing.ratio < 1) return
            val isAllowed = android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.ACCELEROMETER_ROTATION, 0) == 1
            if (isAllowed) Playing.isFull = isSideways
        }
    }

    override fun onResume() {
        super.onResume()
        if (tilt.canDetectOrientation()) tilt.enable()
    }

    override fun onPause() {
        tilt.disable()
        super.onPause()
    }

    // PiP

    private fun pipParams(): PictureInPictureParams {
        val ratio = Playing.ratio.coerceIn(0.42f, 2.38f)
        val params = PictureInPictureParams.Builder().setAspectRatio(Rational((ratio * 1000).toInt(), 1000))
        if (Build.VERSION.SDK_INT >= 31) params.setAutoEnterEnabled(Settings.opensPip && Playing.isPlaying && Playing.isOpen)
        return params.build()
    }

    fun enterPip() {
        if (hasPip && Playing.item != null) runCatching { enterPictureInPictureMode(pipParams()) }
    }

    /** Before Android 12 the app has to do this itself. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < 31 && Settings.opensPip && Playing.isPlaying && Playing.isOpen) enterPip()
    }

    /** With the screen off, or behind another app, only the sound counts. */
    override fun onStart() {
        super.onStart()
        Playing.fit(isSeen = true)
    }

    override fun onStop() {
        super.onStop()
        Playing.fit(isSeen = false)
        AppIcon.apply(this)
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        Playing.isInPip = isInPictureInPictureMode
        // Someone closed the small window instead of coming back.
        if (!isInPictureInPictureMode && lifecycle.currentState == Lifecycle.State.CREATED) Playing.player.pause()
    }
}

/** The id in a link to a video, whatever the link looks like. */
fun videoIn(words: String): String? {
    val link = Regex("https?://\\S+").find(words)?.value ?: return null
    val address = Uri.parse(link)
    val host = address.host.orEmpty().removePrefix("www.").removePrefix("m.").removePrefix("music.")
    val parts = address.pathSegments
    val id = when {
        host == "youtu.be" -> parts.firstOrNull()
        host != "youtube.com" -> null
        parts.firstOrNull() == "watch" -> address.getQueryParameter("v")
        parts.firstOrNull() in setOf("shorts", "live", "embed") -> parts.getOrNull(1)
        else -> null
    }
    return id?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
}

/** The second a link starts at: "t=90", "t=90s" or "t=1h2m3s". */
fun startIn(words: String): Double? {
    val time = Regex("https?://\\S*?[?&#](?:t|start)=([0-9hms]+)").find(words)?.groupValues?.get(1) ?: return null
    time.toDoubleOrNull()?.let { return it }
    val (hours, minutes, seconds) = Regex("(?:(\\d+)h)?(?:(\\d+)m)?(?:(\\d+)s)?").matchEntire(time)?.destructured ?: return null
    return (hours.toDoubleOrNull() ?: 0.0) * 3600 + (minutes.toDoubleOrNull() ?: 0.0) * 60 + (seconds.toDoubleOrNull() ?: 0.0)
}

/** A playlist or a channel. The address has no name of it, so the page starts without one. */
fun placeIn(words: String): Place? {
    val link = Regex("https?://\\S+").find(words)?.value ?: return null
    val address = Uri.parse(link)
    if (address.host.orEmpty().removePrefix("www.").removePrefix("m.") != "youtube.com") return null
    val parts = address.pathSegments
    val isId = Regex("[A-Za-z0-9_-]{2,100}")
    return when (parts.firstOrNull()) {
        "playlist" -> address.getQueryParameter("list")?.takeIf { it.matches(isId) }?.let { Place.OfPlaylist(Item(Kind.PLAYLIST, it, said("Playlist"))) }
        "channel" -> parts.getOrNull(1)?.takeIf { it.startsWith("UC") && it.matches(isId) }?.let { Place.OfChannel(Channel("", it)) }
        else -> null
    }
}

@Composable
private fun Main() {
    val floor = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val roof = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val scope = rememberCoroutineScope()
    val isHidden = Router.isDockHidden && !Playing.isOpen
    val dock = 64.dp + 12.dp + floor
    val below by animateDpAsState(if (isHidden) floor + 4.dp else dock, label = "below")
    val room = PaddingValues(top = roof, bottom = dock + 16.dp + if (Playing.item != null) 80.dp else 0.dp)

    BackHandler(!Playing.isOpen && Router.canGoBack) { Router.back() }
    BackHandler(Playing.isOpen && !Playing.isFull) { Playing.isOpen = false }
    BackHandler(Playing.isFull) { Playing.isFull = false }
    LaunchedEffect(Unit) {
        // The first page comes first.
        delay(4000)
        Updates.look()
    }
    DisposableEffect(Account.round) {
        if (!Account.isSignedIn) Router.forgetAccount()
        Playing.accountChanged()
        onDispose {}
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Under the break nothing can be reached, not with TalkBack or a keyboard either.
        val reach = if (ShortsBreak.isInTheWay) Modifier.clearAndSetSemantics {}.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup() else Modifier
        val haze by animateDpAsState(if (ShortsBreak.isInTheWay) 28.dp else 0.dp, label = "haze")
        Box(Modifier.fillMaxSize().then(reach).then(if (haze > 0.5.dp) Modifier.blur(haze) else Modifier)) {
            AnimatedContent(Router.tab to Router.page(Router.tab), transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.985f)) togetherWith fadeOut() }, label = "page") { (tab, page) ->
                Show(page, tab, room)
            }
            val slide by animateDpAsState(if (isHidden || Playing.isOpen) dock + 24.dp else 0.dp, label = "dock")
            Dock(Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 12.dp + floor).offset(y = slide)) { tab ->
                Router.open(tab) { page ->
                    scope.launch {
                        if (tab == Router.Tab.YOU) page.rows.animateScrollTo(0)
                        // At the top already, new videos come.
                        else if (page.scroll.isAtTop && Settings.tapsRefresh) Router.refresh()
                        else page.scroll.toTop()
                    }
                }
            }
            PlayerLayer(below)
            SaveNotice(Modifier.align(Alignment.BottomCenter).padding(bottom = below + if (Playing.item != null && !Playing.isOpen) 84.dp else 12.dp))
        }
        BreakCover()
    }
    SaveSheet()
    Updates.offer?.let { offer ->
        // Never over a video: it waits until that is closed.
        if (Playing.isOpen) return@let
        val context = androidx.compose.ui.platform.LocalContext.current
        AlertDialog(
            { Updates.wasShown() },
            confirmButton = {
                TextButton({
                    Updates.wasShown()
                    context.browse(Updates.PAGE)
                }) { Text(said("Open GitHub")) }
            },
            dismissButton = { TextButton({ Updates.wasShown() }) { Text(said("Later")) } },
            title = { Text(said("PinchyPlay %@ is here", offer.version)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(offer.news)
                    TextButton({
                        Settings.tellsUpdates = false
                        Updates.wasShown()
                    }) { Text(said("Don't tell me about updates")) }
                }
            },
        )
    }
}

private class DockTab(val tab: Router.Tab, val name: String, val icon: ImageVector, val chosen: ImageVector)

private val dockTabs = listOf(
    DockTab(Router.Tab.HOME, "Home", Icons.Outlined.Home, Icons.Rounded.Home),
    DockTab(Router.Tab.SEARCH, "Search", Icons.Rounded.Search, Icons.Rounded.Search),
    DockTab(Router.Tab.SUBSCRIPTIONS, "Subscriptions", Icons.Outlined.Subscriptions, Icons.Rounded.Subscriptions),
    DockTab(Router.Tab.YOU, "You", Icons.Outlined.AccountCircle, Icons.Rounded.AccountCircle),
)

@Composable
private fun Dock(modifier: Modifier, open: (Router.Tab) -> Unit) = Row(
    modifier.widthIn(max = (105 * Router.tabs.size).dp).height(64.dp).shadow(12.dp, RoundedCornerShape(32.dp)).background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(32.dp)).animateContentSize().padding(6.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
) {
    val colors = MaterialTheme.colorScheme
    // In black and white the open tab is white, like everything else that is chosen.
    val (chosenBack, chosenFront) = if (Colors.isAlwaysBlack(Settings.color)) colors.primary to colors.onPrimary else colors.secondaryContainer to colors.onSecondaryContainer
    for (one in dockTabs.filter { Router.has(it.tab) }) {
        val isOn = Router.tab == one.tab
        // Nobody should forget that they are anonymous, or that they aren't anymore.
        val isMasked = one.tab == Router.Tab.YOU && Profiles.current.isAnonymous
        val back by animateColorAsState(if (isOn) chosenBack else Color.Transparent, label = "tab")
        val front = if (isOn) chosenFront else colors.onSurfaceVariant
        Column(
            Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(back)
                .semantics {
                    contentDescription = if (isMasked) "${said(one.name)}, ${said("Anonymous")}" else said(one.name)
                    selected = isOn
                }
                .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab) { open(one.tab) },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Icon(if (isMasked) Sunglasses else if (isOn) one.chosen else one.icon, null, tint = front)
            AnimatedVisibility(isOn) { Text(said(one.name), color = front, maxLines = 1, style = MaterialTheme.typography.labelSmall) }
        }
    }
}
