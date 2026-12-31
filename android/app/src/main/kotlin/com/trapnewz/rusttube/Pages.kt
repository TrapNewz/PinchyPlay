// Home, search, subscriptions, channels and playlists.

package com.trapnewz.rusttube

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The page on top of a tab. */
@Composable
fun Show(page: Page, tab: Router.Tab, room: PaddingValues) {
    when (val place = page.place) {
        null -> when (tab) {
            Router.Tab.HOME -> HomePage(page, room)
            Router.Tab.SEARCH -> SearchPage(page, room)
            Router.Tab.SUBSCRIPTIONS -> MinePage(page, "subscriptions", "Subscriptions", isStart = true, room)
            Router.Tab.YOU -> YouPage(page, room)
        }
        is Place.OfChannel -> ChannelPage(page, place.channel, room)
        is Place.OfPlaylist -> PlaylistPage(page, place.item, room)
        is Place.Mine -> MinePage(page, place.page, place.title, isStart = false, room)
        Place.Watching -> WatchingPage(page, room)
        Place.Look -> LookPage(page, room)
        Place.SponsorBlock -> SponsorPage(page, room)
        Place.Shorts -> ShortsPage(page, room)
        Place.Lists -> ListsPage(page, room)
        Place.Privacy -> PrivacyPage(page, room)
        Place.About -> AboutPage(page, room)
        is Place.Report -> ReportPage(place.isBug, page, room)
    }
}

@Composable
fun Back() = IconButton({ Router.back() }, Modifier.padding(start = 6.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, said("Back")) }

@Composable
private fun HomePage(page: Page, room: PaddingValues) {
    LaunchedEffect(Account.round) { HomeStore.begin() }
    FeedList(HomeStore.list, page.scroll, room, retry = { HomeStore.load() }, refresh = { HomeStore.load(keeps = true) }, more = { HomeStore.more() }, saw = { HomeStore.saw(it) }) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                DancingCrab(40.dp, isSeen = !Playing.isOpen && !ShortsBreak.isInTheWay)
                Row(
                    Modifier.weight(1f).height(50.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable { Router.open(Router.Tab.SEARCH) {} }.padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(said("Search YouTube"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (HomeStore.hasOwn) item { Chip(said("For you"), HomeStore.topic == null) { HomeStore.choose(null) } }
                items(HomeStore.topics) { Chip(said(it), HomeStore.topic == it) { HomeStore.choose(it) } }
            }
            if (!Account.isSignedIn) SignInCard()
            val unfinished = Places.unfinished
            if (unfinished.isNotEmpty() && HomeStore.topic == null) {
                Text(said("Continue watching"), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.headlineSmall)
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(unfinished, { it.id }) { SmallCard(it, emptyList(), Modifier.width(330.dp)) }
                }
            }
        }
    }
}

private var searches: List<String>
    get() = Settings.store.getString("searches", null)?.split("\n")?.filter { it.isNotEmpty() }.orEmpty()
    set(all) = Settings.store.edit { putString("searches", all.joinToString("\n")) }

fun forgetSearches() {
    searches = emptyList()
}

@Composable
private fun SearchPage(page: Page, room: PaddingValues) {
    var words by page::words
    var asked by page::asked
    // Coming back in the middle of a word goes on with it.
    var isTyping by remember { mutableStateOf(words != asked) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var recent by remember { mutableStateOf(searches) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val field = remember { FocusRequester() }

    fun search(query: String) {
        val wanted = query.trim()
        if (wanted.isEmpty()) return
        words = wanted
        asked = wanted
        isTyping = false
        focus.clearFocus()
        keyboard?.hide()
        // On this phone only.
        if (Settings.keepsSearches) {
            recent = (listOf(wanted) + recent.filter { it != wanted }).take(12)
            searches = recent
        }
        page.list.load { YouTube.search(wanted) }
    }

    LaunchedEffect(Unit) { if (asked.isEmpty()) runCatching { field.requestFocus() } }
    LaunchedEffect(words, isTyping) {
        if (!isTyping || words.isBlank() || !Settings.suggests) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        // Wait for a short pause between two letters.
        delay(200)
        suggestions = YouTube.suggestions(words)
    }
    val below = room.calculateBottomPadding()
    // Always at the same place: whoever changes a search must not lose the keyboard when the results go away.
    Column(Modifier.padding(top = room.calculateTopPadding())) {
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp).fillMaxWidth().height(54.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 18.dp, end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            BasicTextField(
                words, {
                    words = it
                    isTyping = true
                },
                Modifier.weight(1f).focusRequester(field), singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search(words) }),
                decorationBox = { inside ->
                    if (words.isEmpty()) Text(said("Search YouTube"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    inside()
                },
            )
            if (words.isNotEmpty()) {
                IconButton({
                    words = ""
                    asked = ""
                    isTyping = true
                    page.list.clear()
                    field.requestFocus()
                }) { Icon(Icons.Rounded.Close, said("Empty the search")) }
            }
        }
        if (asked.isNotEmpty() && !isTyping) {
            FeedList(page.list, page.scroll, PaddingValues(bottom = below), retry = { search(asked) }, refresh = { page.list.load(keeps = true) { YouTube.search(asked) } }, more = { page.list.more("searchmore") }) {}
        } else {
            LazyColumn(Modifier.imePadding(), contentPadding = PaddingValues(top = 14.dp, bottom = below)) {
                val proposals = if (words.isBlank()) recent else suggestions
                items(proposals) { proposal ->
                    Row(
                        Modifier.fillMaxWidth().clickable { search(proposal) }.padding(horizontal = 24.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(if (words.isBlank()) Icons.Rounded.History else Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(proposal, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                if (words.isBlank() && recent.isNotEmpty()) {
                    item {
                        Box(Modifier.padding(16.dp)) {
                            Pill(said("Clear searches")) {
                                recent = emptyList()
                                searches = emptyList()
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Subscriptions, history, playlists or the channels someone subscribed to. */
@Composable
private fun MinePage(page: Page, name: String, title: String, isStart: Boolean, room: PaddingValues) {
    val isSignedIn = Account.isSignedIn
    var channel by page::channel
    val single = page.single
    val isPlaylist = { item: Item -> item.kind == Kind.PLAYLIST }

    fun load(keeps: Boolean = false) {
        if (name == "subscriptions") Subscribed.load(again = keeps)
        page.list.load(keeps) { if (name == "playlists") YouTube.playlists(Account.key()) else YouTube.mine(name, Account.key()) }
    }

    fun loadSingle(of: Channel, keeps: Boolean = false) = single.load(keeps) { YouTube.channel(of.id ?: throw Problem.Unreadable()).named(of) }

    // Kept with the page: the switch is on another one.
    LaunchedEffect(isSignedIn, Account.round, Settings.newestFirst) {
        val isOtherOrder = page.newestFirst != Settings.newestFirst
        page.newestFirst = Settings.newestFirst
        if (isOtherOrder && name == "subscriptions" && isSignedIn && !page.list.feed.isEmpty) return@LaunchedEffect load()
        if (!isSignedIn) {
            channel = null
            page.list.clear()
        } else if (page.list.feed.isEmpty) load() else if (name == "subscriptions") Subscribed.load()
    }
    val only = channel
    FeedList(
        if (only != null) single else page.list, page.scroll, room, isEmpty = !isSignedIn,
        retry = { if (only != null) loadSingle(only) else load() },
        refresh = { if (only != null) loadSingle(only, keeps = true) else load(keeps = true) },
        more = {
            if (only != null) single.more("browsemore") { it.named(only) }
            else page.list.more("minemore", account = true) { if (name == "playlists") it.only(isPlaylist) else it }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (!isStart) Back()
            Heading(said(title), Modifier.padding(start = 16.dp, end = 16.dp, top = if (isStart) 12.dp else 0.dp))
            if (!isSignedIn) SignInCard()
            if (isSignedIn && name == "subscriptions") {
                ChannelRow(only) { new ->
                    channel = new
                    if (new != null) loadSingle(new) else single.clear()
                }
            }
            if (only != null) Box(Modifier.padding(horizontal = 16.dp)) { Pill(said("Go to %@", only.name)) { Router.show(Place.OfChannel(only)) } }
        }
    }
}

/** The channels someone subscribed to. A tap shows only the videos of that one, a second tap all of them again. */
@Composable
private fun ChannelRow(chosen: Channel?, choose: (Channel?) -> Unit) {
    val channels = Subscribed.channels
    if (channels.isEmpty()) return
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(channels) { channel ->
            val isOn = chosen?.isSame(channel) == true
            Column(
                Modifier.width(68.dp).alpha(if (chosen == null || isOn) 1f else 0.5f).soft { choose(if (isOn) null else channel) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.border(3.dp, if (isOn) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape).padding(4.dp)) { Avatar(channel, 56.dp) }
                Text(channel.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = if (isOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ChannelPage(page: Page, channel: Channel, room: PaddingValues) {
    val scope = rememberCoroutineScope()
    var isSubscribed by remember { mutableStateOf<Boolean?>(null) }

    // A link has no name of it, but the page says "@TED".
    fun named(feed: Feed) = channel.copy(name = channel.name.ifEmpty { feed.about?.firstOrNull().orEmpty() })
    fun load(keeps: Boolean = false) = page.list.load(keeps) { YouTube.channel(channel.id ?: throw Problem.Unreadable()).let { it.named(named(it)) } }

    LaunchedEffect(Unit) { if (page.list.feed.isEmpty) load() }
    LaunchedEffect(Account.round) {
        isSubscribed = null
        if (!Account.isSignedIn || channel.id == null) return@LaunchedEffect
        val key = try {
            Account.key()
        } catch (_: Problem) {
            return@LaunchedEffect
        }
        // No answer doesn't mean no.
        YouTube.standing(null, channel.id, key)?.let { isSubscribed = it.subscribed ?: false }
    }
    // Changed in the player above this page
    val heard = Playing.standing?.subscribed?.takeIf { channel.id != null && Playing.item?.channel?.id == channel.id }
    LaunchedEffect(heard) { if (heard != null && isSubscribed != null) isSubscribed = heard }
    FeedList(page.list, page.scroll, room, retry = { load() }, refresh = { load(keeps = true) }, more = { page.list.more("browsemore") { it.named(named(page.list.feed)) } }) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth()) { Back() }
            Avatar(channel, 88.dp)
            Text(named(page.list.feed).name, Modifier.padding(horizontal = 24.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineMedium)
            page.list.feed.about?.takeIf { it.isNotEmpty() }?.let {
                Text(it.joinToString(" · "), Modifier.padding(horizontal = 24.dp), MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            }
            val isOn = isSubscribed
            if (isOn != null && channel.id != null) {
                Pill(said(if (isOn) "Subscribed" else "Subscribe"), if (isOn) Icons.Rounded.NotificationsActive else null, isStrong = !isOn) {
                    isSubscribed = !isOn
                    scope.launch {
                        try {
                            YouTube.subscribe(channel.id, !isOn, Account.key())
                            Playing.heard(channel.id, !isOn)
                            Subscribed.changed(named(page.list.feed), !isOn)
                        } catch (_: Problem) {
                            isSubscribed = isOn
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistPage(page: Page, item: Item, room: PaddingValues) {
    fun load(keeps: Boolean = false) = page.list.loadPlaylist(item.id, keeps)
    LaunchedEffect(Unit) { if (page.list.feed.isEmpty) load() }
    FeedList(page.list, page.scroll, room, isInOrder = true, retry = { load() }, refresh = { load(keeps = true) }, more = { page.list.morePlaylist() }) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Back()
            Heading(item.title, Modifier.padding(horizontal = 16.dp))
            // The page itself knows more than the card did.
            val about = listOfNotNull(item.channel?.name) + (page.list.feed.about?.takeIf { it.isNotEmpty() } ?: listOfNotNull(item.length))
            if (about.isNotEmpty()) Text(about.joinToString(" · "), Modifier.padding(horizontal = 16.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
