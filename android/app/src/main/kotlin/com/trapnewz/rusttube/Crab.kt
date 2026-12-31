// The crab next to the search dances. It is drawn out of shapes and not a picture, so that
// claws, eyes and legs can move on their own. A tap makes it jump and turn around once. The
// moves are the ones of the iPhone app, see app/Sources/CrabDance.swift.

package com.trapnewz.rusttube

import android.provider.Settings.Global
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Someone told the phone that nothing should move. */
@Composable
fun isStill(): Boolean {
    val context = LocalContext.current
    return remember { Global.getFloat(context.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** It rests while nobody can see it, and that costs nothing. */
@Composable
fun DancingCrab(size: Dp, isSeen: Boolean = true) {
    if (!Settings.crabDances || isStill()) return Crab(size)
    val start = remember { android.os.SystemClock.uptimeMillis() }
    var now by remember { mutableLongStateOf(start) }
    var jumped by remember { mutableLongStateOf(0L) }
    val feel = LocalHapticFeedback.current
    LaunchedEffect(isSeen) {
        // Only the drawing reads it, so nothing else is made anew. In the background no pictures come.
        while (isSeen) withFrameMillis { now = android.os.SystemClock.uptimeMillis() }
    }
    Box(
        Modifier.size(size).clearAndSetSemantics {}.clickable(remember { MutableInteractionSource() }, indication = null) {
            if (now - jumped < 800) return@clickable
            jumped = now
            feel.performHapticFeedback(HapticFeedbackType.ContextClick)
        },
        contentAlignment = Alignment.Center,
    ) {
        // It needs some room around it to move in.
        Canvas(Modifier.requiredSize(size * 1.5f)) {
            val time = (now - start) / 1000.0
            val unit = size.toPx() / 300f
            translate((this.size.width - size.toPx()) / 2, (this.size.height - size.toPx()) / 2) {
                scale(unit, unit, Offset.Zero) { crab(Pose.at(time).jumping((now - jumped) / 1000.0), time) }
            }
        }
    }
}

/** Where everything is at one moment, in a square of 300. All zero is how it stands still. */
class Pose(
    val x: Double = 0.0, val y: Double = 0.0, val turn: Double = 0.0, val wide: Double = 1.0, val high: Double = 1.0,
    /** 1 from the front, -1 from behind. */
    val flip: Double = 1.0,
    val left: Double = 0.0, val right: Double = 0.0, val open: Double = 0.0,
    val lookX: Double = 0.0, val lookY: Double = 0.0, val leftEye: Double = 0.0, val rightEye: Double = 0.0, val legs: Double = 0.0,
) {
    private fun mixed(next: Pose, part: Double): Pose {
        fun mix(from: Double, to: Double) = from * (1 - part) + to * part
        return Pose(
            mix(x, next.x), mix(y, next.y), mix(turn, next.turn), mix(wide, next.wide), mix(high, next.high), mix(flip, next.flip),
            mix(left, next.left), mix(right, next.right), mix(open, next.open), mix(lookX, next.lookX), mix(lookY, next.lookY),
            mix(leftEye, next.leftEye), mix(rightEye, next.rightEye), mix(legs, next.legs),
        )
    }

    /** Someone touched it, that many seconds ago. */
    fun jumping(since: Double): Pose {
        if (since < 0 || since >= 0.8) return this
        val part = smooth(since / 0.8)
        val height = sin(PI * part)
        return Pose(
            x, y - 45 * height, turn, wide, high, flip * cos(2 * PI * part), left - 20 * height, right + 20 * height, max(open, height),
            lookX, lookY, leftEye, rightEye, legs,
        )
    }

    companion object {
        private const val LENGTH = 4.0

        private fun smooth(x: Double) = x.coerceIn(0.0, 1.0).let { it * it * (3 - 2 * it) }

        /** One move after the other, each flows into the next. */
        fun at(time: Double): Pose {
            val number = (time / LENGTH).toInt()
            val inside = time - number * LENGTH
            val now = move(number % 5, inside)
            val part = smooth((inside - 3.4) / 0.6)
            return if (part > 0) now.mixed(move((number + 1) % 5, inside - LENGTH), part) else now
        }

        private fun move(number: Int, time: Double): Pose {
            // Two beats a second
            val beat = time * 2 * PI
            val swing = sin(beat)
            val other = cos(beat)
            val hop = (1 - cos(2 * beat)) / 2
            return when (number) {
                // Sways from side to side.
                0 -> Pose(x = 9 * swing, y = -9 * hop, turn = 11 * swing, high = 0.95 + 0.05 * hop, left = 16 * swing, right = 16 * swing, lookX = 6 * swing, legs = 0.6)
                // Waves, and snaps with its claws.
                1 -> Pose(
                    turn = 4 * swing, high = 1 + 0.05 * cos(2 * beat), left = -10 + 24 * other, right = 10 + 24 * other, open = hop,
                    lookY = -3.0, leftEye = 5 * swing, rightEye = -5 * swing,
                )
                // Runs sideways, as crabs do.
                2 -> sin(beat / 2).let { way ->
                    Pose(
                        x = 22 * way, y = -5 * hop, turn = -7 * cos(beat / 2), left = 12 * sin(2 * beat), right = -12 * sin(2 * beat), open = 0.4,
                        lookX = 8 * way, legs = 1.0,
                    )
                }
                // Jumps and turns around.
                3 -> {
                    val part = smooth((time - 1) / 1.2)
                    val height = sin(PI * part)
                    Pose(
                        y = -30 * height - 5 * hop * (1 - height), flip = cos(2 * PI * part), left = -18 * height + 6 * swing, right = 18 * height + 6 * swing,
                        open = height, legs = 0.5,
                    )
                }
                // Wobbles like jelly, and rolls its eyes.
                else -> Pose(
                    turn = 3 * other, wide = 1 - 0.09 * swing, high = 1 + 0.09 * swing, left = 8 * swing, right = -8 * swing, open = (1 + other) / 2,
                    lookX = 6 * other, lookY = 6 * swing, leftEye = 7 * swing, rightEye = -7 * swing,
                )
            }
        }
    }
}

private val clawColor = Color(0xffff8f5e)
private val shellColor = Color(0xffd9521f)
private val legColor = Color(0xff9c3410)
private val faceColor = Color(0xffffe7d8)
private val darkColor = Color(0xff3a1206)

/** With twelve soft waves, like the one in the icon */
private val shell = Path().apply {
    for (step in 0 until 240) {
        val turn = step / 240.0 * 2 * PI
        val far = 1 + 0.035 * cos(12 * turn)
        val (x, y) = (150 + 104 * far * sin(turn)).toFloat() to (194 - 84 * far * cos(turn)).toFloat()
        if (step == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

private val play = Path().apply {
    moveTo(134f, 166f)
    lineTo(134f, 223f)
    lineTo(181f, 194.5f)
    close()
}

private fun DrawScope.disc(x: Double, y: Double, radius: Double, color: Color) = drawCircle(color, radius.toFloat(), Offset(x.toFloat(), y.toFloat()))

fun DrawScope.crab(pose: Pose, time: Double) {
    // It stands on its feet, so it turns and stretches from there.
    val feet = Offset(150f, 288f)
    translate(pose.x.toFloat(), pose.y.toFloat()) {
        scale(pose.flip.toFloat(), 1f, feet) {
            rotate(pose.turn.toFloat(), feet) {
                scale(pose.wide.toFloat(), pose.high.toFloat(), feet) {
                    side(pose, time, isLeft = true)
                    // The right one is the left one in a mirror.
                    scale(-1f, 1f, Offset(150f, 0f)) { side(pose, time, isLeft = false) }
                    for ((x, lift) in listOf(120.0 to pose.leftEye, 180.0 to pose.rightEye)) {
                        drawRect(shellColor, Offset((x - 11).toFloat(), (80 - lift).toFloat()), Size(22f, (50 + lift).toFloat()))
                        disc(x, 68 - lift, 30.5, shellColor)
                    }
                    drawPath(shell, shellColor)
                    for ((x, lift, inwards) in listOf(Triple(120.0, pose.leftEye, 5), Triple(180.0, pose.rightEye, -5))) {
                        disc(x, 69 - lift, 21.3, Color.White)
                        disc(x + inwards * (1 - abs(pose.lookX) / 8) + pose.lookX, 72 - lift + pose.lookY, 12.0, darkColor)
                    }
                    drawPath(play, faceColor)
                    drawPath(play, faceColor, style = Stroke(20f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}

private fun DrawScope.side(pose: Pose, time: Double, isLeft: Boolean) {
    val step = time * 4 * PI + if (isLeft) 0.0 else PI
    val outer = max(0.0, sin(step)) * 12 * pose.legs
    val inner = max(0.0, sin(step + PI)) * 12 * pose.legs
    drawLine(legColor, Offset(75f, 236f), Offset(34f, (256 - outer).toFloat()), 21f, StrokeCap.Round)
    drawLine(legColor, Offset(98f, 258f), Offset(72f, (284 - inner).toFloat()), 21f, StrokeCap.Round)
    // Around the shoulder, which is behind the shell.
    rotate((if (isLeft) pose.left else -pose.right).toFloat(), Offset(60f, 172f)) {
        val arm = Path().apply {
            moveTo(46f, 108f)
            quadraticTo(30f, 142f, 62f, 174f)
        }
        drawPath(arm, clawColor, style = Stroke(28f, cap = StrokeCap.Round))
        // A circle with a piece cut out of it. Snapping makes the piece bigger.
        val gap = (pose.open * 16).toFloat()
        val claw = Path().apply {
            moveTo(46f, 76f)
            arcTo(Rect(Offset(45.5f, 77.5f), 42.3f), -46 + gap, 314 - gap * 1.4f, forceMoveTo = false)
            close()
        }
        drawPath(claw, clawColor)
    }
}
