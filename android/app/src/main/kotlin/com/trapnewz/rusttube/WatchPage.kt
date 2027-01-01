// The video, large or as a small bar above the dock, and the page below it.

package com.trapnewz.rusttube

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.provider.Settings.System as PhoneSettings
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Settings as SettingsIcon
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import coil3.compose.AsyncImage
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** `below` is what the dock takes at the bottom. */
@Composable
fun PlayerLayer(below: Dp) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val item = Playing.item ?: return@BoxWithConstraints
    DisposableEffect(Unit) { onDispose { Ambient.end() } }
    val scope = rememberCoroutineScope()
    val openness = remember { Animatable(if (Playing.isOpen) 1f else 0f) }
    val (focus, keyboard) = LocalFocusManager.current to LocalSoftwareKeyboardController.current
    LaunchedEffect(Playing.isOpen) {
        // The search below may still have it, and it would cover the page.
        focus.clearFocus()
        keyboard?.hide()
    }
    LaunchedEffect(Playing.isOpen) { openness.animateTo(if (Playing.isOpen) 1f else 0f, spring(0.9f, Spring.StiffnessMediumLow)) }

    val fills = Playing.isFull || Playing.isInPip
    val open = if (fills) 1f else openness.value.coerceIn(0f, 1f)
    val roof = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // A tablet or an unfolded phone, held sideways: what comes next stands beside the video.
    val isBeside = !fills && minOf(maxWidth, maxHeight) >= 560.dp && maxWidth > maxHeight
    val large = if (isBeside) maxWidth * 0.62f else maxWidth
    val small = 64.dp
    val width = lerp(maxWidth - 24.dp, maxWidth, open)
    val top = lerp(maxHeight - below - small - 8.dp, 0.dp, open)
    val height = lerp(small, maxHeight, open)
    val screen = maxHeight
    val whole = maxWidth to maxHeight
    val colors = MaterialTheme.colorScheme

    Box(
        Modifier.offset(x = lerp(12.dp, 0.dp, open), y = top).size(width, height).clip(RoundedCornerShape(lerp(20.dp, 0.dp, open)))
            .background(if (open > 0.5f) colors.background else colors.surfaceContainerHigh)
            // Nothing below it may feel a touch.
            .pointerInput(Unit) { detectTapGestures { Playing.isOpen = true } },
    ) {
        val picture = if (fills) Modifier.fillMaxSize() else {
            val wide = lerp((small - 8.dp) * 16f / 9f, large, open)
            Modifier.offset(x = lerp(4.dp, 0.dp, open), y = lerp(4.dp, roof, open)).size(wide, wide * 9f / 16f).clip(RoundedCornerShape(lerp(14.dp, 0.dp, open)))
        }
        if (!fills && open > 0.02f) {
            // Behind the clock it is black, like the video. A black page is that already.
            if (hasAmbient()) Glow(large, roof, Modifier.alpha(open * open)) else Box(Modifier.fillMaxWidth().height(roof * open).background(Color.Black))
            Row(Modifier.padding(top = roof).alpha(open * open)) {
                Box(Modifier.width(large).padding(top = large * 9f / 16f)) { key(item.id) { AboutVideo(item, hasNext = !isBeside) } }
                if (isBeside) NextVideos(PaddingValues(start = 8.dp, end = 16.dp, top = 16.dp, bottom = 40.dp))
            }
        }
        if (!fills && open < 0.4f) SmallBar(Modifier.padding(start = small * 16f / 9f + 4.dp).height(small).alpha(1f - open * 2.5f))
        Box(
            picture.background(Color.Black).pull(fills, onPull = { part ->
                scope.launch { openness.snapTo((openness.value - part / (screen.value * 0.75f)).coerceIn(0f, 1f)) }
            }) { fling ->
                val opens = if (Playing.isOpen) openness.value > 0.75f && fling < 800 else openness.value > 0.2f || fling < -800
                Playing.isOpen = opens
                // The same as before starts no animation by itself.
                scope.launch { openness.animateTo(if (opens) 1f else 0f, spring(0.9f, Spring.StiffnessMediumLow)) }
            },
            contentAlignment = Alignment.Center,
        ) {
            val density = LocalDensity.current
            val shape = Playing.ratio
            // The small bar counts as the video in the page: it can be opened at any moment, and must be sharp then.
            val (wide, high) = if (fills) whole else large to large * 9f / 16f
            LaunchedEffect(wide, high, shape, Settings.savesInternet) {
                // A Short is drawn small in the page. In full screen it must be sharp at once, so its long side counts at least as much as the screen is wide.
                val seen = minOf(wide, high * shape)
                val long = maxOf(seen, seen / shape, minOf(whole.first, whole.second))
                val lines = long * minOf(shape, 1 / shape)
                Playing.fit(room = with(density) { lines.roundToPx() })
            }
            VideoPicture()
            if (!Playing.hasPicture) AsyncImage(item.thumbnail, null, Modifier.fillMaxSize())
            // A video is dark in light mode, too, so its buttons always get the bright colors.
            if (open == 1f && !Playing.isInPip) Themed(LocalContext.current, isDark = true) { Controls(fills) } else if (!Playing.isInPip) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { Playing.isOpen = true } })
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoPicture() = PlayerSurface(Playing.player, Modifier.aspectRatio(Playing.ratio.coerceIn(0.3f, 4f)), SURFACE_TYPE_TEXTURE_VIEW)

/** Pulling the video down makes it small. In full screen the sides are for brightness and volume. */
@Composable
private fun Modifier.pull(fills: Boolean, onPull: (Float) -> Unit, onEnd: (Float) -> Unit): Modifier {
    val pulled by rememberUpdatedState(onPull)
    val ended by rememberUpdatedState(onEnd)
    val context = LocalActivity.current ?: LocalContext.current
    return pointerInput(fills) {
        val speeds = androidx.compose.ui.input.pointer.util.VelocityTracker()
        var side = 0
        var way = 0f
        detectVerticalDragGestures(
            onDragStart = { start ->
                speeds.resetTracking()
                way = 0f
                side = if (!fills || !Settings.slides) 0 else if (start.x < size.width * 0.22f) -1 else if (start.x > size.width * 0.78f) 1 else 0
                if (side != 0) Level.begin(context, side > 0)
            },
            onDragEnd = {
                when {
                    side != 0 -> Level.end()
                    fills -> if (way > 60.dp.toPx()) {
                        Playing.isFull = false
                        // Without the swipes at the sides one pull does all of it.
                        if (!Settings.slides) Playing.isOpen = false
                    }
                    else -> ended(speeds.calculateVelocity().y)
                }
            },
            onDragCancel = { if (side != 0) Level.end() else if (!fills) ended(0f) },
        ) { change, amount ->
            way += amount
            when {
                side != 0 -> Level.move(context, -amount / (size.height * 0.7f))
                !fills -> {
                    // The video moves along with the finger, so its own place says nothing about the speed.
                    speeds.addPosition(change.uptimeMillis, Offset(0f, way))
                    pulled(amount.toDp().value)
                }
            }
            change.consume()
        }
    }
}

/** Brightness or volume while a finger changes it. */
private object Level {
    var value by mutableFloatStateOf(0f)
    var isVolume by mutableStateOf(false)
    var isShown by mutableStateOf(false)

    fun begin(context: Context, isVolume: Boolean) {
        this.isVolume = isVolume
        value = if (isVolume) {
            val audio = context.getSystemService(AudioManager::class.java)
            audio.getStreamVolume(AudioManager.STREAM_MUSIC) / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat()
        } else {
            val own = (context as? Activity)?.window?.attributes?.screenBrightness ?: -1f
            if (own >= 0) own else runCatching { PhoneSettings.getInt(context.contentResolver, PhoneSettings.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f)
        }
        isShown = true
    }

    fun move(context: Context, by: Float) {
        value = (value + by).coerceIn(0f, 1f)
        if (isVolume) {
            val audio = context.getSystemService(AudioManager::class.java)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, (value * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt(), 0)
        } else {
            val window = (context as? Activity)?.window ?: return
            window.attributes = window.attributes.apply { screenBrightness = value.coerceAtLeast(0.01f) }
        }
    }

    fun end() {
        isShown = false
    }
}

@Composable
private fun SmallBar(modifier: Modifier) = Box(modifier.fillMaxWidth()) {
    Row(Modifier.fillMaxSize().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { Playing.isOpen = true }) {
            Text(title(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
            Playing.item?.channel?.let { Text(it.name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
        }
        IconButton({ Playing.toggle() }) { Icon(playIcon(), said(if (Playing.wantsToPlay) "Pause" else "Play")) }
        IconButton({ Playing.close() }) { Icon(Icons.Rounded.Close, said("Close")) }
    }
    if (Playing.length > 0) {
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth((Playing.seconds / Playing.length).toFloat().coerceIn(0f, 1f)).height(3.dp).background(MaterialTheme.colorScheme.primary))
    }
}

private fun title() = Playing.item?.title?.ifEmpty { null } ?: Playing.page?.title.orEmpty()

private fun playIcon() = if (Playing.hasEnded || Playing.problem != null) Icons.Rounded.Replay else if (Playing.wantsToPlay) Icons.Rounded.Pause else Icons.Rounded.PlayArrow

// Over the video

@Composable
private fun Controls(fills: Boolean) = Box(Modifier.fillMaxSize()) {
    var isShown by remember { mutableStateOf(true) }
    /** Grows with every touch, so that they stay a while longer. */
    var touched by remember { mutableIntStateOf(0) }
    var hasSettings by remember { mutableStateOf(false) }
    /** The panel opens with the chapters and not with everything. */
    var hasChapters by remember { mutableStateOf(false) }
    var jump by remember { mutableIntStateOf(0) }
    val problem = Playing.problem
    // With TalkBack nobody could bring them back, so then they stay.
    val patience = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(3500, containsControls = true) ?: 3500
    // From Android 10 on that is only what someone chose in the settings of the phone.
    val phone = LocalContext.current.getSystemService(AccessibilityManager::class.java)
    LaunchedEffect(isShown, touched, Playing.isPlaying) {
        if (isShown && Playing.isPlaying && !phone.isTouchExplorationEnabled) {
            delay(patience)
            isShown = false
        }
    }
    var asksAccount by remember { mutableStateOf(false) }
    LaunchedEffect(asksAccount) {
        if (asksAccount) {
            delay(1800)
            asksAccount = false
        }
    }
    val feel = LocalHapticFeedback.current
    fun like() {
        if (!Account.isSignedIn) {
            asksAccount = true
            return
        }
        feel.performHapticFeedback(HapticFeedbackType.Confirm)
        Playing.likeByTap()
    }
    LaunchedEffect(jump) {
        if (jump != 0) {
            delay(700)
            jump = 0
        }
    }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures(
                onTap = { isShown = !isShown },
                onDoubleTap = { place ->
                    val side = place.x / size.width
                    // Someone who jumps several times may slip towards the middle.
                    if (Settings.likesByTap && side in 0.27f..0.73f && jump == 0) return@detectTapGestures like()
                    val way = if (side < 0.5f) -10 else 10
                    // Several in a row come together.
                    jump = if (jump * way > 0) jump + way else way
                    Playing.seek(Playing.seconds + way)
                },
                onLongPress = { Playing.hold(true) },
                onPress = {
                    // Also when PiP takes the video away from under the finger.
                    try {
                        tryAwaitRelease()
                    } finally {
                        Playing.hold(false)
                    }
                },
            )
        }
    )
    val line = Playing.line
    if (line != null) {
        Text(
            line.words, Modifier.align(Alignment.BottomCenter).padding(bottom = if (isShown) 64.dp else 14.dp, start = 24.dp, end = 24.dp).clip(RoundedCornerShape(10.dp))
                .background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 10.dp, vertical = 5.dp),
            Color.White, textAlign = TextAlign.Center, style = if (fills) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
        )
    }
    AnimatedVisibility(isShown || problem != null, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(if (problem != null) List(2) { Color.Black.copy(alpha = 0.8f) } else listOf(Color.Black.copy(alpha = 0.6f), Color.Black.copy(alpha = 0.25f), Color.Black.copy(alpha = 0.7f)))).padding(if (fills) 16.dp else 0.dp)) {
            Row(Modifier.align(Alignment.TopStart).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Round(Icons.Rounded.KeyboardArrowDown, "Make small") {
                    Playing.isFull = false
                    Playing.isOpen = false
                }
                Text(if (fills) title() else "", Modifier.weight(1f), Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                val activity = LocalActivity.current as? AppWindow
                if (Settings.sharesOnVideo) Playing.item?.let { item -> Round(Icons.Rounded.Share, "Share") { activity?.share("https://youtu.be/${item.id}") } }
                if (activity?.hasPip == true && Settings.hasPipButton) Round(Icons.Rounded.PictureInPictureAlt, "PiP") { activity.enterPip() }
                Round(Icons.Rounded.SettingsIcon, "Playback settings") {
                    hasChapters = false
                    hasSettings = true
                }
            }
            if (problem != null) {
                Column(Modifier.align(Alignment.Center).padding(horizontal = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(problem, color = Color.White, textAlign = TextAlign.Center, maxLines = 4, style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(said("Try again"), isStrong = true) { Playing.retry() }
                        if (Playing.next != null) Pill(said("Next"), Icons.Rounded.SkipNext) { Playing.playNext() }
                    }
                }
            } else {
                Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    Round(Icons.Rounded.Replay10, "Back 10 seconds") {
                        touched++
                        Playing.seek(Playing.seconds - 10)
                    }
                    var tapped by remember { mutableLongStateOf(0L) }
                    val round by animateDpAsState(if (Playing.wantsToPlay && !Playing.hasEnded) 22.dp else 34.dp, spring(0.6f, 500f), label = "play")
                    Box(
                        Modifier.size(68.dp).clip(RoundedCornerShape(round)).background(MaterialTheme.colorScheme.primary).clickable {
                            touched++
                            // It is in the middle of the video, too. The second tap also undoes the first.
                            val now = SystemClock.uptimeMillis()
                            val isSecond = now - tapped < 300
                            tapped = if (isSecond || Playing.hasEnded) 0 else now
                            Playing.toggle()
                            if (isSecond && Settings.likesByTap) like()
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (Playing.isWaiting) CircularProgressIndicator(Modifier.size(30.dp), MaterialTheme.colorScheme.onPrimary)
                        else Icon(playIcon(), said(if (Playing.wantsToPlay) "Pause" else "Play"), Modifier.size(34.dp), MaterialTheme.colorScheme.onPrimary)
                    }
                    Round(Icons.Rounded.Forward10, "Forward 10 seconds") {
                        touched++
                        Playing.seek(Playing.seconds + 10)
                    }
                }
                Timeline(Modifier.align(Alignment.BottomStart), fills, openChapters = {
                    hasChapters = true
                    hasSettings = true
                }) { touched++ }
            }
        }
    }
    if (Playing.isWaiting && !isShown && problem == null) CircularProgressIndicator(Modifier.align(Alignment.Center), Color.White)
    val hint = when {
        Playing.isHeld -> Settings.speedName(Playing.heldSpeed)
        jump != 0 -> "${if (jump > 0) "+" else "−"}${abs(jump)} s"
        else -> null
    }
    Liked(Modifier.align(Alignment.Center))
    if (asksAccount) Hint(said(if (Profiles.current.isAnonymous) "Likes need an account, and you are anonymous" else "Sign in to like"), Icons.Rounded.ThumbUp, Modifier.align(Alignment.TopCenter).padding(top = 14.dp))
    else if (hint != null) Hint(hint, null, Modifier.align(Alignment.TopCenter).padding(top = 14.dp))
    if (Level.isShown) Hint("${(Level.value * 100).toInt()} %", if (Level.isVolume) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Rounded.LightMode, Modifier.align(Alignment.Center))
    Sponsor.offer?.let { offer ->
        val name = Sponsor.name(offer.part.kind)
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = if (isShown) 64.dp else 12.dp)) {
            Pill(said(if (offer.isSkipped) "Skipped: %@" else "Skip: %@", name), if (offer.isSkipped) Icons.Rounded.Replay else Icons.Rounded.SkipNext) { Sponsor.answer() }
        }
    }
    if (hasSettings) if (fills) PlaybackSide(hasChapters) { hasSettings = false } else Themed(LocalContext.current) { PlaybackSheet(hasChapters) { hasSettings = false } }
}

@Composable
private fun Round(icon: ImageVector, words: String, action: () -> Unit) = IconButton(action) { Icon(icon, said(words), Modifier.size(28.dp), Color.White) }

/** A thumb jumps up where the video was tapped twice. */
@Composable
private fun Liked(modifier: Modifier) {
    val before = remember { Playing.liked }
    val part = remember { Animatable(0f) }
    LaunchedEffect(Playing.liked) {
        if (Playing.liked == before) return@LaunchedEffect
        part.snapTo(0f)
        part.animateTo(1f, spring(0.45f, 320f))
        part.animateTo(2f, tween(260))
    }
    if (part.value in 0.01f..1.99f) {
        Icon(
            Icons.Rounded.ThumbUp, null,
            modifier.size(84.dp).graphicsLayer {
                val size = part.value.let { if (it <= 1.4f) it else 1.4f }.coerceAtLeast(0f)
                scaleX = size
                scaleY = size
                rotationZ = -18f * (1f - part.value).coerceIn(-0.3f, 1f)
                alpha = (2f - part.value).coerceIn(0f, 1f)
            },
            MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun Hint(words: String, icon: ImageVector?, modifier: Modifier) = Row(
    modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 14.dp, vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    if (icon != null) Icon(icon, null, Modifier.size(20.dp), Color.White)
    Text(words, color = Color.White, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun Timeline(modifier: Modifier, fills: Boolean, openChapters: () -> Unit, touched: () -> Unit) = Column(modifier.fillMaxWidth()) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    val length = Playing.length
    val seconds = dragged?.let { it * length } ?: Playing.seconds
    Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        // Where the finger is, so that someone who looks for a chapter finds it before letting go.
        val chapter = if (Settings.showsChapters) Playing.chapterAt(seconds) else null
        val feel = LocalHapticFeedback.current
        LaunchedEffect(chapter) { if (dragged != null && chapter != null) feel.performHapticFeedback(HapticFeedbackType.SegmentTick) }
        val time = if (Playing.isLive) said("Live") else "${clock(seconds)} / ${clock(length)}"
        Text(time, color = Color.White, maxLines = 1, style = MaterialTheme.typography.labelMedium)
        Box(Modifier.weight(1f)) {
            if (chapter != null) {
                val all = said("Shows all chapters")
                Row(
                    Modifier.height(48.dp).clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = all, role = Role.Button) {
                        touched()
                        openChapters()
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(" · ${chapter.title}", Modifier.weight(1f, fill = false), Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), Color.White)
                }
            }
        }
        Round(if (fills) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, "Full screen") { Playing.isFull = !Playing.isFull }
    }
    if (Playing.isLive || length <= 0) return@Column
    val (front, back) = MaterialTheme.colorScheme.primary to Color.White.copy(alpha = 0.35f)
    val share = (seconds / length).toFloat().coerceIn(0f, 1f)
    val marks = Sponsor.parts
    val said = said("Position")
    Box(
        Modifier.fillMaxWidth().height(30.dp).padding(horizontal = 16.dp)
            .semantics {
                contentDescription = said
                progressBarRangeInfo = ProgressBarRangeInfo(share, 0f..1f)
                setProgress {
                    Playing.seek(it * length)
                    true
                }
            }
            .pointerInput(length) {
                detectTapGestures {
                    touched()
                    Playing.seek((it.x / size.width).coerceIn(0f, 1f) * length)
                }
            }
            .pointerInput(length) {
                detectHorizontalDragGestures(
                    onDragStart = { dragged = (it.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = {
                        dragged?.let { Playing.seek(it * length) }
                        dragged = null
                        touched()
                    },
                    onDragCancel = { dragged = null },
                ) { change, _ ->
                    touched()
                    dragged = (change.position.x / size.width).coerceIn(0f, 1f)
                    change.consume()
                }
            }
            .drawBehind {
                val (middle, thick) = size.height / 2 to 4.dp.toPx()
                val round = CornerRadius(thick)
                drawRoundRect(back, Offset(0f, middle - thick / 2), Size(size.width, thick), round)
                drawRoundRect(front, Offset(0f, middle - thick / 2), Size(size.width * share, thick), round)
                for (mark in marks) {
                    val start = (mark.start / length).toFloat() * size.width
                    val end = (mark.end / length).toFloat().coerceAtMost(1f) * size.width
                    drawRoundRect(Sponsor.color(mark.kind), Offset(start, middle + thick), Size((end - start).coerceAtLeast(3.dp.toPx()), 3.dp.toPx()), round)
                }
                val high = if (dragged != null) 24.dp.toPx() else 18.dp.toPx()
                drawRoundRect(front, Offset((size.width * share - thick / 2).coerceIn(0f, size.width - thick), middle - high / 2), Size(thick, high), round)
            }
    )
}

// Below the video

@Composable
private fun AboutVideo(item: Item, hasNext: Boolean) {
    val page = Playing.page
    var isUnfolded by remember(item.id) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { Text(page?.title ?: item.title, style = MaterialTheme.typography.headlineSmall) }
            (item.channel ?: page?.channel)?.let { channel -> item { ChannelLine(channel, page?.subscribers) } }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val opinion = Playing.standing?.opinion
                    val canThink = Playing.standing != null
                    item {
                        Pill(Playing.votes?.likes ?: page?.likes ?: said("Like"), if (opinion == "like") Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp, isStrong = opinion == "like", isEnabled = canThink) {
                            Playing.think(if (opinion == "like") "none" else "like")
                        }
                    }
                    item {
                        Pill(Playing.votes?.dislikes ?: said("Dislike"), if (opinion == "dislike") Icons.Rounded.ThumbDown else Icons.Outlined.ThumbDown, isStrong = opinion == "dislike", isEnabled = canThink) {
                            Playing.think(if (opinion == "dislike") "none" else "dislike")
                        }
                    }
                    if (Saving.isPossible) item { Pill(said("Save"), Icons.AutoMirrored.Rounded.PlaylistAdd) { Saving.open(item) } }
                    item {
                        Pill(said("Share"), Icons.Rounded.Share) {
                            // The address of the video and nothing else: no code that tells who shared it.
                            context.share("https://youtu.be/${item.id}")
                        }
                    }
                }
            }
            item {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.surfaceContainer).clickable { isUnfolded = !isUnfolded }.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val facts = listOfNotNull(page?.views ?: item.views, page?.date ?: item.age).joinToString(" · ")
                    if (facts.isNotEmpty()) Text(facts, style = MaterialTheme.typography.labelLarge)
                    page?.description?.takeIf { it.isNotEmpty() }?.let {
                        val words = @Composable { Text(it, maxLines = if (isUnfolded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
                        if (isUnfolded) SelectionContainer { words() } else words()
                    }
                }
            }
            if (page?.comments != null) {
                item {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.surfaceContainer).clickable { Playing.hasComments = true }.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(said("Comments"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                        Icon(Icons.Rounded.KeyboardArrowUp, null, tint = colors.outline)
                    }
                }
            }
            if (!page?.chapters.isNullOrEmpty()) {
                item {
                    val now = page.chapters.lastOrNull { it.start <= Playing.seconds + 0.5 }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(page.chapters) { chapter -> Chip(chapter.title, chapter == now) { Playing.seek(chapter.start) } } }
                }
            }
            if (hasNext) nextVideos()
        }
        // It takes the place of the page and never lies over the video.
        AnimatedVisibility(Playing.hasComments, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            page?.comments?.let { CommentsPanel(it) { Playing.hasComments = false } }
        }
        BackHandler(Playing.hasComments && Playing.isOpen && !Playing.isFull) { Playing.hasComments = false }
    }
}

@Composable
private fun NextVideos(room: PaddingValues) = LazyColumn(contentPadding = room, verticalArrangement = Arrangement.spacedBy(14.dp)) { nextVideos() }

private fun androidx.compose.foundation.lazy.LazyListScope.nextVideos() {
    val queue = Playing.queue
    if (queue.isNotEmpty()) {
        item { Text(said("Queue"), style = MaterialTheme.typography.headlineSmall) }
        items(queue, { "queue ${it.id}" }) { one ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                SmallCard(one, queue, Modifier.weight(1f))
                IconButton({ Playing.remove(one) }) { Icon(Icons.Rounded.Close, said("Remove from queue")) }
            }
        }
    }
    val page = Playing.page
    val problem = Playing.pageProblem
    when {
        page != null -> items(page.next.items.filter { !(Settings.hidesShorts && it.kind == Kind.SHORT) }, { "next ${it.kind} ${it.id}" }) { SmallCard(it, emptyList()) }
        problem != null -> item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(problem, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Pill(said("Try again")) { Playing.retryPage() }
            }
        }
        else -> item { Loader() }
    }
}

@Composable
private fun ChannelLine(channel: Channel, subscribers: String?) = Row(
    Modifier.fillMaxWidth().clickable { if (channel.id != null) Router.show(Place.OfChannel(channel)) },
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Avatar(channel, 44.dp)
    Column(Modifier.weight(1f)) {
        NameOf(channel)
        if (subscribers != null) Text(subscribers, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
    Playing.standing?.subscribed?.let { isOn ->
        Pill(said(if (isOn) "Subscribed" else "Subscribe"), if (isOn) Icons.Rounded.NotificationsActive else null, isStrong = !isOn) { Playing.subscribe(!isOn) }
    }
}

// Comments

@Composable
private fun CommentsPanel(token: String, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var count by remember { mutableStateOf<String?>(null) }
    var sorts by remember { mutableStateOf<List<CommentSort>>(emptyList()) }
    var all by remember { mutableStateOf<List<Comment>>(emptyList()) }
    var more by remember { mutableStateOf<String?>(token) }
    var problem by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableIntStateOf(0) }
    val replies = remember { mutableStateMapOf<String, Comments>() }

    suspend fun load() {
        val wanted = more ?: return
        problem = null
        try {
            val next = YouTube.comments(wanted)
            if (wanted != more) return
            count = next.count ?: count
            if (next.sorts.isNotEmpty()) sorts = next.sorts
            val seen = all.mapTo(HashSet()) { it.id }
            all = all + next.items.filter { seen.add(it.id) }
            more = next.more?.takeIf { it != wanted }
        } catch (failed: Problem) {
            problem = failed.message
        }
    }

    LaunchedEffect(round) { load() }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow).pointerInput(Unit) { detectTapGestures {} }.imePadding()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(count ?: said("Comments"), Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleLarge)
            for (sort in sorts) {
                Chip(sort.name, sort.chosen) {
                    if (!sort.chosen) {
                        sorts = sorts.map { it.copy(chosen = it == sort) }
                        all = emptyList()
                        replies.clear()
                        more = sort.token
                        round++
                    }
                }
            }
            IconButton(close) { Icon(Icons.Rounded.Close, said("Close")) }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            for (comment in all) {
                item(comment.id) { CommentRow(comment, 40.dp) }
                val open = replies[comment.id]
                if (open != null) {
                    items(open.items, { "${comment.id} ${it.id}" }) { Box(Modifier.padding(start = 52.dp)) { CommentRow(it, 28.dp) } }
                    // The first answer only has about ten.
                    open.more?.let { token ->
                        item("rest ${comment.id}") {
                            Link("Load more") {
                                scope.launch {
                                    val next = try {
                                        YouTube.comments(token)
                                    } catch (_: Problem) {
                                        return@launch
                                    }
                                    // Closed, or tapped twice
                                    val now = replies[comment.id]?.takeIf { it.more == token } ?: return@launch
                                    replies[comment.id] = now.copy(items = (now.items + next.items).distinctBy { it.id }, more = next.more?.takeIf { it != token })
                                }
                            }
                        }
                    }
                    item("less ${comment.id}") { Link("Hide replies") { replies -= comment.id } }
                } else if (comment.more != null) {
                    item("more ${comment.id}") {
                        Link(if (comment.replies == "1") said("1 reply") else comment.replies?.let { said("%@ replies", it) } ?: said("Replies")) {
                            scope.launch {
                                val found = try {
                                    YouTube.comments(comment.more)
                                } catch (_: Problem) {
                                    return@launch
                                }
                                replies[comment.id] = found.copy(items = found.items.distinctBy { it.id })
                            }
                        }
                    }
                }
            }
            when {
                problem != null -> item { Waiting(problem) { round++ } }
                more != null -> item("end $more") {
                    LaunchedEffect(more) { if (all.isNotEmpty()) round++ }
                    Loader()
                }
                all.isEmpty() -> item { Text(said("No comments yet."), Modifier.fillMaxWidth().padding(40.dp), MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
            }
        }
        Writing { all = listOf(it) + all }
    }
}

@Composable
private fun Link(words: String, action: () -> Unit) =
    Text(said(words), Modifier.padding(start = 52.dp).clickable(onClick = action).padding(vertical = 6.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)

@Composable
private fun CommentRow(comment: Comment, size: Dp) {
    var isUnfolded by remember { mutableStateOf(false) }
    val writer = Channel(comment.author, comment.channel, comment.avatar, comment.verified)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.clip(CircleShape).clickable { if (writer.id != null) Router.show(Place.OfChannel(writer)) }) { Avatar(writer, size) }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (comment.pinned) Text(said("Pinned"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
            Text(listOfNotNull(comment.author, comment.age).joinToString(" · "), maxLines = 1, color = if (comment.creator) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            Text(comment.text, Modifier.clickable { isUnfolded = !isUnfolded }, maxLines = if (isUnfolded) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            comment.likes?.let {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.ThumbUp, null, Modifier.size(14.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun Writing(add: (Comment) -> Unit) {
    // Turning the phone must not throw away what someone wrote.
    var text by Playing::draft
    var isSending by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    // The keyboard covers the bar at the bottom, and then there is no need for room above it.
    Column(Modifier.navigationBarsPadding().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (!Account.isSignedIn) {
            Text(said(if (Profiles.current.isAnonymous) "Comments need an account, and you are anonymous." else "Sign in under You to write a comment."), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(text, { text = it }, Modifier.weight(1f), placeholder = { Text(said("Add a public comment")) }, maxLines = 5, shape = RoundedCornerShape(24.dp))
            IconButton({
                val words = text.trim()
                isSending = true
                problem = null
                Playing.send(words) { failed ->
                    if (failed == null) add(Comment("own ${System.nanoTime()}", said("You"), text = words, age = said("Just now"))) else problem = failed
                    isSending = false
                }
            }, enabled = !isSending && text.isNotBlank()) {
                if (isSending) CircularProgressIndicator(Modifier.size(22.dp)) else Icon(Icons.AutoMirrored.Rounded.Send, said("Send"))
            }
        }
    }
}
