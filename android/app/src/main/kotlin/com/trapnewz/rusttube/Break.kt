// A break from Shorts: after as many as someone chose the app asks whether to go on. Whoever
// takes the break finds the app covered until it is over. Off until someone turns it on.

package com.trapnewz.rusttube

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

object ShortsBreak {
    /** The question is on the screen. */
    var asks by mutableStateOf(false)
        private set
    /** The break, from when to when. Ending the app doesn't end it. */
    var from by mutableLongStateOf(Settings.store.getLong("breakFrom", 0))
        private set
    var to by mutableLongStateOf(Settings.store.getLong("breakTo", 0))
        private set
    /** Shorts since the last question. */
    var count by mutableIntStateOf(0)
        private set
    private var last = 0L

    val isResting get() = to > 0
    val isInTheWay get() = asks || isResting

    /** The switch. It remembers the number for the next time. */
    var isOn: Boolean
        get() = Settings.breakAfter > 0
        set(on) {
            if (Settings.breakAfter > 0) Settings.breakLast = Settings.breakAfter
            Settings.breakAfter = if (on) Settings.breakLast else 0
            count = 0
        }

    /** Another Short was opened. */
    fun watched() {
        if (!isOn || isInTheWay) return
        val now = System.currentTimeMillis()
        // Half an hour without any was a break already.
        if (now - last > 1_800_000) count = 0
        last = now
        count++
        if (count >= Settings.breakAfter) asks = true
    }

    fun goOn() {
        count = 0
        asks = false
        if (Playing.item != null) Playing.player.play()
    }

    fun rest() {
        count = 0
        Playing.close()
        Router.goHome()
        val now = System.currentTimeMillis()
        set(now, now + Settings.breakMinutes * 60_000L)
        asks = false
    }

    fun end() = set(0, 0)

    /** Someone may have set the clock back, too. */
    fun look() {
        if (isResting && System.currentTimeMillis() !in from - 60_000 until to) end()
    }

    private fun set(from: Long, to: Long) {
        this.from = from
        this.to = to
        Settings.store.edit {
            putLong("breakFrom", from)
            putLong("breakTo", to)
        }
    }

    fun name(minutes: Int) = if (minutes == 1) said("1 minute") else said("%lld minutes", minutes)
}

/** Lies over the whole app while it asks and while the break lasts. */
@Composable
fun BreakCover() {
    val activity = LocalActivity.current
    BackHandler(ShortsBreak.isInTheWay) { if (ShortsBreak.asks) ShortsBreak.goOn() else activity?.moveTaskToBack(true) }
    // While it fades away it still shows what it was.
    val last = remember { Shown() }
    if (ShortsBreak.isInTheWay) {
        last.rests = ShortsBreak.isResting
        last.count = ShortsBreak.count
    }
    LaunchedEffect(ShortsBreak.to) {
        while (ShortsBreak.isResting) {
            ShortsBreak.look()
            delay(1000)
        }
    }
    AnimatedVisibility(ShortsBreak.isInTheWay, enter = fadeIn(), exit = fadeOut()) {
        Box(
            // Nothing below it can be touched. Before Android 12 nothing can be blurred, so there it hides more.
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = if (Build.VERSION.SDK_INT >= 31) 0.8f else 0.97f)).pointerInput(Unit) { detectTapGestures {} },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(if (ShortsBreak.isInTheWay) ShortsBreak.isResting else last.rests, transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.92f)) togetherWith fadeOut() }, label = "break") { rests ->
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(28.dp).widthIn(max = 420.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
                ) { if (rests) Resting() else Question(last) }
            }
        }
    }
}

private class Shown(var rests: Boolean = false, var count: Int = 0)

@Composable
private fun Question(shown: Shown) {
    val colors = MaterialTheme.colorScheme
    Breathing(220.dp) { 1f }
    Text(said("Time for a break?"), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineLarge)
    Text(said("You watched %lld Shorts in a row.", ShortsBreak.count.takeIf { it > 0 } ?: shown.count), color = colors.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Pill(said("Take a break, %@", ShortsBreak.name(Settings.breakMinutes)), isStrong = true) { ShortsBreak.rest() }
        Pill(said("Continue")) { ShortsBreak.goOn() }
    }
}

@Composable
private fun Resting() {
    val colors = MaterialTheme.colorScheme
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(250)
        }
    }
    Breathing(270.dp) { ((ShortsBreak.to - now).toFloat() / (ShortsBreak.to - ShortsBreak.from).coerceAtLeast(1)).coerceIn(0f, 1f) }
    Text(said("Take a breath"), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineLarge)
    Text(clock(((ShortsBreak.to - now + 999) / 1000.0).coerceAtLeast(0.0)), color = colors.primary, style = MaterialTheme.typography.headlineLarge.copy(fontSize = 34.sp))
    Text(
        said("Look away from the screen for a while. PinchyPlay is back when the ring is empty."),
        color = colors.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
    )
    HoldToEnd()
}

/** The way out for whoever really needs it. Holding takes long enough to think again. */
@Composable
private fun HoldToEnd() {
    var isHeld by remember { mutableStateOf(false) }
    val share by animateFloatAsState(if (isHeld) 1f else 0f, if (isHeld) tween(3000, easing = LinearEasing) else tween(250), label = "hold")
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.clip(CircleShape).background(colors.surfaceContainerHigh).heightIn(min = 44.dp)
            .semantics {
                role = Role.Button
                onClick {
                    ShortsBreak.end()
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    isHeld = true
                    // Nothing comes back when the finger stayed for the whole time.
                    val wasLifted = withTimeoutOrNull(3000) {
                        tryAwaitRelease()
                        true
                    }
                    isHeld = false
                    if (wasLifted == null) ShortsBreak.end()
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize()) { Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(colors.secondaryContainer)) }
        Text(said("Hold to end the break"), Modifier.padding(horizontal = 22.dp, vertical = 10.dp), colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
    }
}

/** The crab breathes, slowly, and a wavy ring rolls around it. `share` is how much of the ring is there. */
@Composable
private fun Breathing(size: Dp, share: () -> Float) {
    val isStill = isStill()
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(isStill) { while (!isStill) withFrameMillis { now = it } }
    val color = MaterialTheme.colorScheme.primary
    // In and out take four seconds each.
    // Read only where it is drawn, so that nothing is made anew for each picture.
    fun breath() = if (isStill) 0.5f else ((1 - cos(now / 8000.0 * 2 * PI)) / 2).toFloat()
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val breath = breath()
            val middle = Offset(this.size.width / 2, this.size.height / 2)
            val glow = this.size.width * 0.5f * (0.8f + breath * 0.2f)
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.4f), Color.Transparent), middle, glow), glow, middle)
            val radius = this.size.width * (0.36f + breath * 0.03f)
            val line = Stroke(7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(wave(middle, radius, 0.0, 1f), color.copy(alpha = 0.18f), style = line)
            val rest = share()
            if (rest > 0.002f) drawPath(wave(middle, radius, now / 1000.0 % (60 * PI) * 0.8, rest), color, style = line)
        }
        val layer = Modifier.graphicsLayer {
            scaleX = 0.94f + breath() * 0.12f
            scaleY = scaleX
            rotationZ = (sin(now / 8000.0 * 2 * PI) * 3).toFloat()
        }
        Box(layer) { Crab(size * 0.36f) }
    }
}

private fun wave(middle: Offset, radius: Float, phase: Double, share: Float) = Path().apply {
    val steps = max((share * 240).toInt(), 2)
    for (step in 0..steps) {
        val turn = step.toDouble() / steps * share * 2 * PI
        val far = radius + sin(turn * 14 + phase) * radius * 0.035
        // From the top, like a clock
        val (x, y) = (middle.x + far * sin(turn)).toFloat() to (middle.y - far * cos(turn)).toFloat()
        if (step == 0) moveTo(x, y) else lineTo(x, y)
    }
}
