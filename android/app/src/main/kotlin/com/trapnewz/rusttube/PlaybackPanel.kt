// What can be changed while a video plays: every row shows what is chosen, and every choice
// says what it means. In full screen it lies at the right, otherwise it comes from below.

package com.trapnewz.rusttube

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Topic(val title: String, val icon: ImageVector) {
    QUALITY("Quality", Icons.Rounded.Tune),
    SPEED("Speed", Icons.Rounded.Speed),
    CAPTIONS("Captions", Icons.Rounded.ClosedCaption),
    CHAPTERS("Chapters", Icons.AutoMirrored.Rounded.FormatListBulleted),
    SLEEP("Sleep timer", Icons.Rounded.Bedtime),
}

/** One line in a list to choose from. */
private class Choice(val name: String, val words: String?, val isOn: Boolean, val tag: String? = null, val choose: () -> Unit)

/** From below. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybackSheet(hasChapters: Boolean, close: () -> Unit) = ModalBottomSheet(close, containerColor = MaterialTheme.colorScheme.background) {
    PlaybackPanel(Modifier.padding(bottom = 24.dp), hasChapters, close)
}

/** Beside the picture in full screen, so that a new quality can be seen at once. */
@Composable
fun PlaybackSide(hasChapters: Boolean, close: () -> Unit) {
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    LaunchedEffect(shown.isIdle, shown.currentState) { if (shown.isIdle && !shown.currentState) close() }
    fun leave() {
        shown.targetState = false
    }
    BackHandler { leave() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = (maxWidth / 2).coerceIn(320.dp, 400.dp)
        AnimatedVisibility(shown, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)).pointerInput(Unit) { detectTapGestures { leave() } })
        }
        AnimatedVisibility(shown, Modifier.align(Alignment.CenterEnd), enter = slideInHorizontally { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut()) {
            Box(
                Modifier.padding(12.dp).width(wide).fillMaxHeight().clip(RoundedCornerShape(28.dp))
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f)).pointerInput(Unit) { detectTapGestures {} },
            ) { PlaybackPanel(Modifier, hasChapters, ::leave) }
        }
    }
}

@Composable
private fun PlaybackPanel(modifier: Modifier, hasChapters: Boolean, close: () -> Unit) {
    var topic by remember { mutableStateOf(if (hasChapters) Topic.CHAPTERS else null) }
    // What is on the screen and the time left change by themselves.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2000)
            now = System.currentTimeMillis()
        }
    }
    BackHandler(topic != null) { topic = null }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(topic != null) { IconButton({ topic = null }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, said("Back")) } }
            Text(said(topic?.title ?: "Playback"), Modifier.weight(1f).padding(start = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            IconButton(close) { Icon(Icons.Rounded.Close, said("Close")) }
        }
        AnimatedContent(topic, transitionSpec = {
            val way = if (targetState != null) 1 else -1
            (slideInHorizontally { it / 4 * way } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 * way } + fadeOut())
        }, label = "topic") { open ->
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp).padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (open == null) Overview(now) { topic = it } else Choices(open, now) {
                    // Whoever jumped wants to watch.
                    if (open == Topic.CHAPTERS) close() else topic = null
                }
            }
        }
    }
}

@Composable
private fun Overview(now: Long, show: (Topic) -> Unit) {
    val colors = MaterialTheme.colorScheme

    @Composable
    fun row(topic: Topic, value: String) = SettingRow(said(topic.title), null, topic.icon, { show(topic) }) {
        Text(value, color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.outline)
    }
    Rows(null) {
        if (Playing.heights.isNotEmpty()) {
            val shown = Playing.shownHeight
            row(Topic.QUALITY, if (Playing.limit > 0) heightName(Playing.limit) else said("Automatic") + if (shown > 0) " · ${shown}p" else "")
        }
        row(Topic.SPEED, Settings.speedName(Playing.speed))
        if (Playing.captions.isNotEmpty()) row(Topic.CAPTIONS, Playing.caption?.name ?: said("Off"))
        if (!Playing.page?.chapters.isNullOrEmpty()) row(Topic.CHAPTERS, Playing.chapterAt(Playing.seconds)?.title.orEmpty())
        val sleep = Playing.sleepsAt
        row(Topic.SLEEP, when {
            sleep == 0L -> said("Off")
            sleep < 0 -> said("End of the video")
            // `now` can be a moment old, and then 15 minutes would be 16.
            else -> said("%lld min left", ((sleep - maxOf(now, System.currentTimeMillis()) + 59_999) / 60_000).coerceAtLeast(1))
        })
    }
    Rows(null) {
        SettingRow(said("Loop"), said("Starts again at the end."), Icons.Rounded.Repeat, { Playing.loops = !Playing.loops }) { Switch(Playing.loops, onCheckedChange = null) }
    }
}

@Composable
private fun Choices(topic: Topic, now: Long, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    val time = android.text.format.DateFormat.getTimeFormat(LocalContext.current)
    Rows(null) {
        for (choice in choices(topic, now, time)) {
            Line(choice, isLong = topic == Topic.CHAPTERS) {
                choice.choose()
                // Back to where the new value can be seen.
                scope.launch {
                    delay(320)
                    back()
                }
            }
        }
    }
    if (topic == Topic.SPEED) {
        Text(
            said("The sound stays whole at every speed. Very fast, a phone may leave out some pictures."), Modifier.padding(horizontal = 16.dp),
            MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun Line(choice: Choice, isLong: Boolean, choose: () -> Unit) {
    // A long video can have fifty chapters.
    val here = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) { if (isLong && choice.isOn) here.bringIntoView() }
    val colors = MaterialTheme.colorScheme
    val back by animateColorAsState(if (choice.isOn) colors.primary.copy(alpha = 0.16f) else Color.Transparent, label = "chosen")
    Row(
        Modifier.bringIntoViewRequester(here).fillMaxWidth().background(colors.surfaceContainer).padding(4.dp).clip(RoundedCornerShape(18.dp)).background(back)
            .semantics { selected = choice.isOn }.clickable(role = Role.RadioButton, onClick = choose).heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(choice.name, color = if (choice.isOn) colors.primary else colors.onSurface, maxLines = if (isLong) 3 else 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                if (choice.tag != null) {
                    Text(
                        choice.tag, Modifier.clip(CircleShape).background(colors.primaryContainer).padding(horizontal = 7.dp, vertical = 2.dp),
                        colors.onPrimaryContainer, style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            if (choice.words != null) Text(choice.words, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Mark(choice.isOn)
    }
}

private fun choices(topic: Topic, now: Long, time: DateFormat): List<Choice> = when (topic) {
    Topic.QUALITY -> {
        val shown = Playing.shownHeight
        val words = if (shown > 0) said("Fits your internet, %@p right now", shown) else said("Fits your internet")
        listOf(Choice(said("Automatic"), words, Playing.limit == 0) { Playing.choose(0) }) + Playing.heights.map { height ->
            val cost = Playing.cost(height)
            val data = cost?.let { (megabytes, fps) -> said("About %lld MB a minute", megabytes) + if (fps > 30) " · $fps fps" else "" }
            Choice("${height}p", data, Playing.limit == height, tag(height)) { Playing.choose(height) }
        }
    }
    Topic.SPEED -> Settings.speeds.map { speed ->
        val rest = if (Playing.isLive || Playing.length <= 0) null else said("%@ left", clock((Playing.length - Playing.seconds) / speed))
        Choice(Settings.speedName(speed), rest, Playing.speed == speed) { Playing.choose(speed) }
    }
    Topic.CAPTIONS -> listOf(Choice(said("Off"), null, Playing.caption == null) { Playing.choose(null as Caption?) }) + Playing.captions.map { caption ->
        Choice(caption.name, if (caption.automatic) said("Made by YouTube, with mistakes") else null, Playing.caption == caption) { Playing.choose(caption) }
    }
    Topic.CHAPTERS -> {
        val current = Playing.chapterAt(Playing.seconds)
        Playing.page?.chapters.orEmpty().map { Choice(it.title, clock(it.start), it == current) { Playing.seek(it.start) } }
    }
    Topic.SLEEP -> listOf(0, 15, 30, 45, 60, -1).map { minutes ->
        val name = when (minutes) {
            0 -> said("Off")
            -1 -> said("End of the video")
            else -> said("%lld minutes", minutes)
        }
        val isOn = if (minutes <= 0) Playing.sleepsAt == minutes.toLong() else Playing.sleepsAt > 0 && Playing.sleepsFor == minutes
        val end = if (isOn && minutes > 0) Playing.sleepsAt else now + minutes * 60_000L
        Choice(name, if (minutes > 0) said("Stops at %@", time.format(Date(end))) else null, isOn) { Playing.sleep(minutes) }
    }
}

/** What people call it */
private fun tag(height: Int) = when {
    height >= 4320 -> "8K"
    height >= 2160 -> "4K"
    height >= 1440 -> "2K"
    height >= 1080 -> "Full HD"
    height >= 720 -> "HD"
    else -> null
}
