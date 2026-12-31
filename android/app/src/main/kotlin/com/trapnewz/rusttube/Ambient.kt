// Ambient mode: on a black page some light from the video falls on what is around it.

package com.trapnewz.rusttube

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.PowerManager
import android.os.SystemClock
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.view.children
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.nio.ByteBuffer
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

object Ambient {
    /** The video in the middle of the light it throws. Tiny, the screen makes it large and soft. */
    var light by mutableStateOf<ImageBitmap?>(null)
        private set
    private var changed = 0L

    /** Rarely, because it is only light, and each look needs power. */
    private const val PAUSE = 2000L

    /** The same numbers as in core/src/glow.rs: the video, and the light with 16 squares around it. */
    private const val WIDTH = 32
    private const val HEIGHT = 18
    const val WIDE = 64
    const val HIGH = 50

    /** The thumbnail is there before the video is. */
    suspend fun begin(picture: Bitmap) {
        if (Settings.isAmbient) show(picture.scale(WIDTH, HEIGHT).copy(Bitmap.Config.ARGB_8888, false) ?: return)
    }

    fun end() {
        light = null
    }

    /** Looks at the video from time to time, as long as nobody stops it. */
    suspend fun follow(screen: View, isStill: Boolean) {
        while (true) {
            // Whoever wants things to stay still gets one light for each video.
            if (isStill && light != null) return
            val rest = changed + PAUSE - SystemClock.uptimeMillis()
            delay(rest.coerceAtLeast(400))
            if (rest > 400) continue
            // The graphics chip makes it small, so only a handful of pixels has to be read.
            screen.video()?.getBitmap(createBitmap(WIDTH, HEIGHT))?.let { show(it) }
        }
    }

    private suspend fun show(picture: Bitmap) {
        changed = SystemClock.uptimeMillis()
        val pixels = ByteBuffer.allocate(WIDTH * HEIGHT * 4).also(picture::copyPixelsToBuffer).array()
        val answer = withContext(Dispatchers.Default) { Core.run("glow", pixels) } ?: return
        light = createBitmap(WIDE, HIGH).apply { copyPixelsFromBuffer(ByteBuffer.wrap(answer)) }.asImageBitmap()
    }

    /** Media3 keeps the view it draws the video on to itself. */
    private fun View.video(): TextureView? = this as? TextureView ?: (this as? ViewGroup)?.children?.firstNotNullOfOrNull { it.video() }
}

/** Any black page, whichever theme made it black. Light only shows on that. */
@Composable
fun hasAmbient(): Boolean = Settings.isAmbient && MaterialTheme.colorScheme.background.luminance() < 0.001f && !savesPower()

@Composable
private fun savesPower(): Boolean {
    val context = LocalContext.current
    val power = remember { context.getSystemService(PowerManager::class.java) }
    var saves by remember { mutableStateOf(power.isPowerSaveMode) }
    DisposableEffect(Unit) {
        val listener = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                saves = power.isPowerSaveMode
            }
        }
        ContextCompat.registerReceiver(context, listener, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(listener) }
    }
    return saves
}

/** The light behind the page. The video is `wide` and starts at `top`. */
@Composable
fun Glow(wide: Dp, top: Dp, modifier: Modifier) {
    var before by remember { mutableStateOf<ImageBitmap?>(null) }
    var now by remember { mutableStateOf<ImageBitmap?>(null) }
    var part by remember { mutableFloatStateOf(1f) }
    val isStill = isStill()
    LaunchedEffect(Ambient.light) {
        before = now
        now = Ambient.light
        part = if (isStill) 1f else 0f
        // Slow light needs few steps, and each one draws the page again.
        while (part < 1f) {
            delay(66)
            part = (part + 0.04f).coerceAtMost(1f)
        }
    }
    val screen = LocalView.current
    val activity = LocalActivity.current as? AppWindow
    val isLooking = Playing.isOpen && Playing.isPlaying && Playing.hasPicture
    LaunchedEffect(isLooking, isStill) {
        if (isLooking) activity?.repeatOnLifecycle(Lifecycle.State.STARTED) { Ambient.follow(screen, isStill) }
    }
    Canvas(modifier.fillMaxSize()) {
        // The light reaches half the width of the video further on each side.
        val side = wide.toPx()
        val place = IntOffset((-side / 2).roundToInt(), (top.toPx() - side / 2).roundToInt())
        val size = IntSize((side * 2).roundToInt(), (side * 2 * Ambient.HIGH / Ambient.WIDE).roundToInt())
        before?.let { drawImage(it, dstOffset = place, dstSize = size, alpha = if (now == null) 1 - part else 1f) }
        now?.let { drawImage(it, dstOffset = place, dstSize = size, alpha = part) }
    }
}
