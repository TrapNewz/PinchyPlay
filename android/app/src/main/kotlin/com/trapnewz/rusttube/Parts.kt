// The pieces every page is made of.

package com.trapnewz.rusttube

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Buttons and words

/** Gives way a bit under a finger. */
@Composable
fun Modifier.soft(action: () -> Unit): Modifier {
    val touch = remember { MutableInteractionSource() }
    val isPressed by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) 0.97f else 1f, label = "press")
    return scale(scale).clickable(touch, indication = null, role = Role.Button, onClick = action)
}

@Composable
fun Chip(words: String, isOn: Boolean, action: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val back by animateColorAsState(if (isOn) colors.primary else colors.surfaceContainerHigh, label = "chip")
    Box(
        Modifier.clip(RoundedCornerShape(if (isOn) 18.dp else 10.dp)).background(back).selectable(isOn, role = Role.Tab, onClick = action)
            .height(36.dp).padding(horizontal = if (isOn) 18.dp else 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(words, style = MaterialTheme.typography.labelLarge, color = if (isOn) colors.onPrimary else colors.onSurface, maxLines = 1) }
}

@Composable
fun Pill(words: String, icon: ImageVector? = null, isStrong: Boolean = false, isEnabled: Boolean = true, action: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val (back, front) = if (isStrong) colors.primary to colors.onPrimary else colors.secondaryContainer to colors.onSecondaryContainer
    Row(
        Modifier.clip(CircleShape).background(if (isEnabled) back else back.copy(alpha = 0.4f)).clickable(isEnabled, role = Role.Button, onClick = action)
            .height(44.dp).padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), front)
        Text(words, style = MaterialTheme.typography.labelLarge, color = front, maxLines = 1)
    }
}

@Composable
fun Heading(words: String, modifier: Modifier = Modifier) =
    Text(words, modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)

@Composable
fun Loader(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

/** Something is loading, or did not work out. */
@Composable
fun Waiting(problem: String?, retry: () -> Unit) {
    if (problem == null) return Loader(Modifier.padding(vertical = 60.dp))
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AsyncImage(R.drawable.crab, null, Modifier.size(96.dp))
        Text(problem, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Pill(said("Try again"), isStrong = true, action = retry)
    }
}

// Rows for settings

@Composable
fun Rows(title: String?, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) {
            Text(said(title), Modifier.padding(start = 16.dp).semantics { heading() }, MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
        Column(Modifier.clip(RoundedCornerShape(24.dp)), verticalArrangement = Arrangement.spacedBy(2.dp), content = content)
    }
}

@Composable
fun SettingRow(name: String, words: String? = null, icon: ImageVector? = null, action: (() -> Unit)? = null, start: @Composable () -> Unit = {}, end: @Composable RowScope.() -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(colors.surfaceContainer).then(if (action != null) Modifier.clickable(onClick = action) else Modifier)
            .heightIn(min = 60.dp).padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        start()
        if (icon != null) Icon(icon, null, tint = colors.primary)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            if (!words.isNullOrEmpty()) Text(words, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        end()
    }
}

@Composable
fun SwitchRow(name: String, words: String?, isOn: Boolean, isEnabled: Boolean = true, change: (Boolean) -> Unit) =
    Box(Modifier.toggleable(isOn, isEnabled, role = Role.Switch, onValueChange = change)) { SettingRow(said(name), words?.let(::said)) { Switch(isOn, onCheckedChange = null, enabled = isEnabled) } }

@Composable
fun <T> ChoiceRow(name: String, words: String?, all: List<T>, chosen: T, color: Color? = null, title: (T) -> String, choose: (T) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    SettingRow(said(name), words?.let(::said), action = { isOpen = true }) {
        Box {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (color != null) Box(Modifier.size(12.dp).clip(CircleShape).background(color))
                Text(title(chosen), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
            DropdownMenu(isOpen, { isOpen = false }) {
                for (one in all) {
                    DropdownMenuItem({ Text(title(one), color = if (one == chosen) MaterialTheme.colorScheme.primary else Color.Unspecified) }, {
                        isOpen = false
                        choose(one)
                    })
                }
            }
        }
    }
}

// Cards

@Composable
fun Avatar(channel: Channel?, size: Dp, video: String? = null) {
    val picture = channel?.avatar ?: Subscribed.picture(channel) ?: Logos.picture(channel)
    // One of its videos helps with a list that doesn't even say which channel it is.
    if (picture == null && channel != null) LaunchedEffect(channel) { Logos.look(channel, video) }
    Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
        Text(channel?.name?.firstOrNull()?.uppercase().orEmpty(), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.titleMedium)
        if (picture != null) AsyncImage(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun Thumbnail(item: Item, modifier: Modifier, radius: Dp) {
    Box(modifier.clip(RoundedCornerShape(radius)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        AsyncImage(item.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        val words = if (item.live) said("Live") else item.length
        if (words != null) {
            Text(
                words, Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.75f)).padding(horizontal = 7.dp, vertical = 3.dp),
                Color.White, style = MaterialTheme.typography.labelMedium,
            )
        }
        val share = if (item.isVideo) Places.share(item) else null
        if (share != null) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.5f))) {
                Box(Modifier.fillMaxWidth(share.toFloat().coerceIn(0f, 1f)).height(4.dp).background(MaterialTheme.colorScheme.primary))
            }
        }
    }
}

/** What a tap on a card does. `all` is the list it is in, to go on with. */
fun open(item: Item, all: List<Item> = emptyList()) {
    when (item.kind) {
        Kind.VIDEO, Kind.SHORT -> Playing.open(item, all.dropWhile { it.id != item.id }.drop(1).filter { it.isVideo })
        Kind.PLAYLIST -> Router.show(Place.OfPlaylist(item))
        Kind.CHANNEL -> item.channel?.let { Router.show(Place.OfChannel(it)) }
    }
}

/** A tap opens it, a longer one offers more. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Touchable(item: Item, all: List<Item>, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    val touch = remember { MutableInteractionSource() }
    val isPressed by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) 0.975f else 1f, label = "card")
    val feel = LocalHapticFeedback.current
    val context = LocalContext.current
    // Part of the wait is over by the time the finger is lifted.
    LaunchedEffect(isPressed) { if (isPressed && item.isVideo) YouTube.prepare(item.id) }
    Box(
        modifier.scale(scale).combinedClickable(
            touch, indication = null, role = Role.Button,
            onLongClick = {
                if (item.kind != Kind.CHANNEL) {
                    feel.performHapticFeedback(HapticFeedbackType.LongPress)
                    isOpen = true
                }
            },
            onClick = { open(item, all) },
        )
    ) {
        content()
        DropdownMenu(isOpen, { isOpen = false }) {
            @Composable
            fun entry(words: String, icon: ImageVector, action: () -> Unit) = DropdownMenuItem(
                { Text(said(words)) }, {
                    isOpen = false
                    action()
                }, leadingIcon = { Icon(icon, null) }
            )
            if (item.isVideo) {
                entry("Play next", Icons.AutoMirrored.Rounded.PlaylistAdd) { Playing.add(item, isFirst = true) }
                entry("Add to queue", Icons.AutoMirrored.Rounded.QueueMusic) { Playing.add(item, isFirst = false) }
            }
            item.channel?.takeIf { it.id != null }?.let { channel -> entry("Go to channel", Icons.Rounded.AccountCircle) { Router.show(Place.OfChannel(channel)) } }
            if (item.isVideo && Saving.isPossible) {
                entry("Save to Watch later", Icons.Rounded.Schedule) { Saving.later(item) }
                entry("Save to playlist", Icons.AutoMirrored.Rounded.PlaylistPlay) { Saving.open(item) }
            }
            entry("Share", Icons.Rounded.Share) {
                // The address and nothing else: no code that tells who shared it.
                val address = if (item.isVideo) "https://youtu.be/${item.id}" else "https://www.youtube.com/playlist?list=${item.id}"
                context.share(address)
            }
        }
    }
}

/** Not as if someone left the app: that would open PiP on older phones. */
fun Context.share(address: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, address)
    startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION))
}

@Composable
fun LargeCard(item: Item, all: List<Item>) = Touchable(item, all, Modifier.onVisibilityChanged(minFractionVisible = 0.7f) { Ahead.shows(item, it) }) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Thumbnail(item, Modifier.fillMaxWidth().aspectRatio(16f / 9f), 22.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(item.channel, 40.dp, item.id.takeIf { item.kind == Kind.VIDEO })
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text(
                    listOfNotNull(item.channel?.name, item.details.ifEmpty { null }).joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
fun SmallCard(item: Item, all: List<Item>, modifier: Modifier = Modifier) = Touchable(item, all, modifier) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = if (item.kind == Kind.CHANNEL) Alignment.CenterVertically else Alignment.Top) {
        if (item.kind == Kind.CHANNEL) {
            Box(Modifier.width(100.dp), contentAlignment = Alignment.Center) { Avatar(item.channel, 72.dp) }
        } else {
            Thumbnail(item, Modifier.width(156.dp).aspectRatio(16f / 9f), 16.dp)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            if (item.kind != Kind.CHANNEL) item.channel?.let { Text(it.name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
            if (item.details.isNotEmpty()) Text(item.details, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ShortCard(item: Item, all: List<Item>) = Touchable(item, all) {
    Box(Modifier.width(150.dp).height(256.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        AsyncImage(item.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))).padding(12.dp).padding(top = 24.dp),
        ) {
            Text(item.title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            item.views?.let { Text(it, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall) }
        }
    }
}

/** A list that loads more by itself, with room for something on top. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedList(
    list: ListModel,
    scroll: LazyGridState,
    room: PaddingValues,
    /** Goes on with the next one of the same list. */
    isInOrder: Boolean = false,
    /** Without an account there is nothing to load. */
    isEmpty: Boolean = false,
    retry: () -> Unit,
    refresh: () -> Unit,
    more: () -> Unit,
    /** A card came onto the screen. */
    saw: (Item) -> Unit = {},
    top: @Composable () -> Unit,
) {
    val feed = list.feed
    // The open tab was tapped once more.
    var seen by remember { mutableIntStateOf(Router.refreshed) }
    LaunchedEffect(Router.refreshed) {
        if (seen == Router.refreshed) return@LaunchedEffect
        seen = Router.refreshed
        if (!list.isLoading && !isEmpty) refresh()
    }
    val hidesShorts = Settings.hidesShorts
    val blocks = remember(feed, hidesShorts) { if (hidesShorts) feed.only { it.kind != Kind.SHORT }.blocks else feed.blocks }
    val order = remember(blocks, isInOrder) { if (isInOrder) blocks.flatMap { it.items } else emptyList() }
    HidesDock(scroll)
    PullToRefreshBox(list.isLoading && !feed.isEmpty, refresh) {
        BoxWithConstraints {
            val columns = if (maxWidth > 600.dp) maxOf(((maxWidth.value - 12) / 340).toInt(), 2) else 1
            LazyVerticalGrid(
                GridCells.Fixed(columns), Modifier.fillMaxSize(), scroll, contentPadding = room,
                horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                val whole: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
                item("top", whole, "top") { top() }
                if (!isEmpty) {
                    // There is still something to see, but it is not new.
                    val problem = list.problem
                    if (problem != null && !feed.isEmpty) {
                        item("problem", whole) { Text(problem, Modifier.padding(horizontal = 20.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                    }
                    for ((place, block) in blocks.withIndex()) {
                        val title = block.title ?: if (block.items.firstOrNull()?.kind == Kind.SHORT) "Shorts" else null
                        if (title != null) {
                            item("title $place", whole, "title") {
                                Text(said(title), Modifier.padding(horizontal = 20.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                            }
                        }
                        if (block.layout == Layout.SHELF) {
                            item("shelf $place", whole, "shelf") {
                                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(block.items, { "${it.kind} ${it.id}" }) {
                                        LaunchedEffect(it.id) { saw(it) }
                                        if (it.kind == Kind.SHORT) ShortCard(it, order) else Box(Modifier.width(280.dp)) { LargeCard(it, order) }
                                    }
                                }
                            }
                        } else {
                            items(block.items, { "$place ${it.kind} ${it.id}" }, contentType = { it.kind }) {
                                LaunchedEffect(it.id) { saw(it) }
                                Box(Modifier.padding(horizontal = if (columns == 1) 16.dp else 8.dp)) { if (it.kind == Kind.CHANNEL) SmallCard(it, order) else LargeCard(it, order) }
                            }
                        }
                    }
                    when {
                        feed.isEmpty -> item("waiting", whole) { Waiting(list.problem, retry) }
                        list.hasStopped -> item("stopped", whole) { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Button(more) { Text(said("Load more")) } } }
                        // Asks by itself, also when a part had nothing in it that is shown.
                        feed.more != null -> item("more ${feed.more}", whole) {
                            LaunchedEffect(feed.more) { more() }
                            Loader()
                        }
                        blocks.isEmpty() -> item("hidden", whole) {
                            Text(
                                said("There are only Shorts here, and they are hidden."), Modifier.padding(40.dp), MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            }
            // Where the dock is, or where it was.
            val below by animateDpAsState((room.calculateBottomPadding() - if (Router.isDockHidden) 72.dp else 8.dp).coerceAtLeast(12.dp), label = "below")
            ToTop(scroll, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = below))
        }
    }
}

/** Far down in a list a button leads back up. */
@Composable
private fun ToTop(scroll: LazyGridState, modifier: Modifier) {
    val isFar by remember(scroll) { derivedStateOf { scroll.firstVisibleItemIndex > 8 } }
    val scope = rememberCoroutineScope()
    AnimatedVisibility(isFar && Settings.hasTopButton, modifier, enter = scaleIn(spring(0.6f, 500f)) + fadeIn(), exit = scaleOut() + fadeOut()) {
        SmallFloatingActionButton({ scope.launch { scroll.toTop() } }, containerColor = MaterialTheme.colorScheme.primaryContainer) {
            Icon(Icons.Rounded.KeyboardArrowUp, said("To the top"))
        }
    }
}

/** From far away the first part is a jump: the way through a hundred videos would take too long. */
suspend fun LazyGridState.toTop() {
    if (firstVisibleItemIndex > 6) scrollToItem(6)
    animateScrollToItem(0)
    Router.isDockHidden = false
}

val LazyGridState.isAtTop get() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset < 10

/** Comes up into its place, each a moment after the one before. */
@Composable
fun Modifier.rises(place: Int): Modifier {
    if (isStill()) return this
    val part = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(place * 35L)
        part.animateTo(1f, spring(0.8f, 380f))
    }
    return graphicsLayer {
        alpha = part.value.coerceIn(0f, 1f)
        translationY = (1 - part.value) * 24.dp.toPx()
    }
}

/** The dock goes away on the way down and comes back on the way up. */
@Composable
private fun HidesDock(scroll: LazyGridState) {
    var before by remember { mutableIntStateOf(0) }
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.firstVisibleItemIndex * 10_000 + scroll.firstVisibleItemScrollOffset }.collect { now ->
            when {
                now < 60 || !Settings.hidesDock -> Router.isDockHidden = false
                now - before > 24 -> Router.isDockHidden = true
                before - now > 24 -> Router.isDockHidden = false
                else -> return@collect
            }
            before = now
        }
    }
}

@Composable
fun NameOf(channel: Channel) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(channel.name, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
    if (channel.verified) Icon(Icons.Rounded.Verified, said("Verified"), Modifier.size(16.dp), MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun Gap(size: Dp) = Spacer(Modifier.size(size))

@Composable
fun Crab(size: Dp) = AsyncImage(R.drawable.crab, null, Modifier.size(size))
