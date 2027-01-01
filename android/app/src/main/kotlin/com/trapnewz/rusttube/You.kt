// The account and the settings.

package com.trapnewz.rusttube

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Whether there was an app for it. */
fun Context.browse(address: String): Boolean =
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

@Composable
fun SettingsPage(title: String, page: Page, room: PaddingValues, hasBack: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.imePadding().verticalScroll(page.rows).padding(room).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Column {
            if (hasBack) Back()
            Heading(said(title), Modifier.padding(start = 16.dp, end = 16.dp, top = if (hasBack) 0.dp else 12.dp))
        }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(20.dp), content = content)
    }
}

@Composable
fun YouPage(page: Page, room: PaddingValues) = SettingsPage("You", page, room, hasBack = false) {
    @Composable
    fun row(name: String, icon: ImageVector, place: Place, words: String? = null) =
        SettingRow(said(name), words?.let(::said), icon, { Router.show(place) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline) }

    // Never without them while anonymous: the way back is in there.
    if (Profiles.roster.isShown || Profiles.current.isAnonymous) ProfilesCard()
    if (Account.isSignedIn) {
        Rows("YouTube account") {
            row("History", Icons.Rounded.History, Place.Mine("history", "History"))
            row("Subscribed channels", Icons.Rounded.Group, Place.Mine("channels", "Subscribed channels"))
            row("Playlists", Icons.AutoMirrored.Rounded.PlaylistPlay, Place.Mine("playlists", "Playlists"))
            row("Watch later", Icons.Rounded.Schedule, Place.OfPlaylist(Item.watchLater))
            row("Liked videos", Icons.Rounded.ThumbUp, Place.OfPlaylist(Item.liked))
        }
    } else {
        Box(Modifier.fillMaxWidth()) { SignInCard(hasRoom = false) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(said("Settings"), Modifier.padding(start = 16.dp).semantics { heading() }, MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        BoxWithConstraints {
            val columns = (maxWidth / 170.dp).toInt().coerceIn(2, folders.size)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for ((line, some) in folders.chunked(columns).withIndex()) {
                    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        for ((place, folder) in some.withIndex()) FolderTile(folder, Modifier.weight(1f).fillMaxHeight().rises(line * columns + place))
                        repeat(columns - some.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
    Rows("App") {
        row("Report a bug", Icons.Rounded.BugReport, Place.Report(isBug = true), "Something doesn't work")
        row("Request a feature", Icons.Rounded.Lightbulb, Place.Report(isBug = false), "Something you wish for")
        row("About PinchyPlay", Icons.Rounded.Info, Place.About, "Code and thanks")
    }
    if (Account.isSignedIn) Pill(said("Sign out")) { Account.signOut() }
}

/** A part of the settings, with some of what is in it. */
private class Folder(val name: String, val words: String, val place: Place, vararg val icons: ImageVector)

private val folders = listOf(
    Folder("Customization", "Colors, dark mode, tabs, crab", Place.Look, Icons.Rounded.Palette, Icons.Rounded.DarkMode, Icons.Rounded.Dashboard, Icons.Rounded.AutoAwesome),
    Folder("Watching", "Gestures, PiP, speed, quality", Place.Watching, Icons.Rounded.PlayArrow, Icons.Rounded.PictureInPictureAlt, Icons.Rounded.TouchApp, Icons.Rounded.Speed),
    Folder("SponsorBlock", "Skips paid parts and more", Place.SponsorBlock, Icons.Rounded.SkipNext, Icons.Rounded.Campaign, Icons.Rounded.Notifications, Icons.Rounded.MusicNote),
    Folder("Shorts", "Hiding and breaks", Place.Shorts, Icons.Rounded.Bolt, Icons.Rounded.VisibilityOff, Icons.Rounded.HourglassBottom, Icons.Rounded.LocalCafe),
    Folder("Home and search", "Suggestions, searches, lists", Place.Lists, Icons.Rounded.Home, Icons.Rounded.Search, Icons.Rounded.KeyboardArrowUp, Icons.Rounded.Schedule),
    Folder("Privacy", "History, and who gets to know what", Place.Privacy, Icons.Rounded.Security, Icons.Rounded.Lock, Icons.Rounded.History, Icons.Rounded.Person),
)

/** Looks like a folder on a home screen: small icons in a frame, and the name. */
@Composable
private fun FolderTile(folder: Folder, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.soft { Router.show(folder.place) }.clip(RoundedCornerShape(28.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.clip(RoundedCornerShape(20.dp)).background(colors.surfaceContainerHighest).padding(9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((line, two) in folder.icons.toList().chunked(2).withIndex()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((place, icon) in two.withIndex()) {
                        val isFirst = line == 0 && place == 0
                        Box(Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(if (isFirst) colors.primary else colors.primaryContainer), contentAlignment = Alignment.Center) {
                            Icon(icon, null, Modifier.size(17.dp), if (isFirst) colors.onPrimary else colors.onPrimaryContainer)
                        }
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(said(folder.name), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Text(said(folder.words), color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
    }
}

// Signing in

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignInCard(hasRoom: Boolean = true) {
    if (Profiles.current.isAnonymous) return AnonymousCard(Modifier.padding(horizontal = if (hasRoom) 16.dp else 0.dp))
    var isOpen by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.padding(horizontal = if (hasRoom) 16.dp else 0.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(colors.secondaryContainer).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(said("Your own YouTube"), color = colors.onSecondaryContainer, style = MaterialTheme.typography.titleLarge)
        Text(said("Sign in for your recommendations, subscriptions, likes and history."), color = colors.onSecondaryContainer, style = MaterialTheme.typography.bodyMedium)
        Pill(said("Sign in"), isStrong = true) {
            isOpen = true
            Account.signIn()
        }
    }
    if (isOpen) {
        // The code stays while someone is in the browser.
        LaunchedEffect(Account.isSignedIn) { if (Account.isSignedIn) isOpen = false }
        ModalBottomSheet({
            isOpen = false
            Account.stopSigningIn()
        }) { SignIn() }
    }
}

@Composable
private fun SignIn() {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text(said("Sign in with Google"), style = MaterialTheme.typography.headlineSmall)
        when (val state = Account.state) {
            is Account.State.Code -> {
                Text(said("Type this code in on Google's page. PinchyPlay never sees your password."), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    state.code.user, Modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 24.dp, vertical = 16.dp),
                    MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 32.sp, fontFamily = FontFamily.Monospace,
                )
                Pill(said("Copy code and open Google"), isStrong = true) {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, state.code.user))
                    context.browse(state.code.address)
                }
                Text(
                    said("Google will say that a TV wants access. That is this app: YouTube has no other sign-in for apps like it."),
                    textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                )
            }
            is Account.State.Failed -> Waiting(state.words) { Account.signIn() }
            else -> CircularProgressIndicator(Modifier.padding(40.dp))
        }
    }
}

// Settings

@Composable
fun WatchingPage(page: Page, room: PaddingValues) = SettingsPage("Watching", page, room) {
    Rows("Playing") {
        SwitchRow("Autoplay", "The next video starts by itself.", Settings.autoplays) { Settings.autoplays = it }
        SwitchRow("Go on where you stopped", "The places are kept on this phone.", Settings.goesOn) {
            Settings.goesOn = it
            if (!it) Profiles.forgetPlaces()
        }
        SwitchRow("Ambient mode", "On a black background, light in the colors of the video glows around it. Uses a little more battery, and stops while the phone saves power.", Settings.isAmbient) { Settings.isAmbient = it }
        SwitchRow("Swipe for brightness and volume", "In full screen, at the left and the right side. Turned off, a swipe down makes the video small.", Settings.slides) { Settings.slides = it }
        SwitchRow("Double tap to like", "In the middle of a video. Needs your account.", Settings.likesByTap) { Settings.likesByTap = it }
        SwitchRow("Chapters on the video", "The name beside the time. Tap it to see all chapters and jump to one.", Settings.showsChapters) { Settings.showsChapters = it }
    }
    Rows("Share and save") {
        SwitchRow("Share button on the video", "Also in full screen. The one below the video stays.", Settings.sharesOnVideo) { Settings.sharesOnVideo = it }
        SwitchRow("Save to playlists", "A button at the video, and in the menu when you hold one in a list. Needs your account.", Settings.saves) { Settings.saves = it }
    }
    Rows("PiP") {
        SwitchRow("PiP button", "A button over the video. The video then plays above your other apps.", Settings.hasPipButton) { Settings.hasPipButton = it }
        SwitchRow("Open PiP by itself", "When you leave the app while a video plays.", Settings.opensPip) { Settings.opensPip = it }
    }
    Rows("Speed and quality") {
        ChoiceRow("Speed", null, Settings.speeds, Settings.usualSpeed, title = Settings::speedName) { Settings.usualSpeed = it }
        ChoiceRow("Speed while you hold the video", null, listOf(1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f, 4f, 5f), Settings.holdSpeed, title = Settings::speedName) { Settings.holdSpeed = it }
        ChoiceRow("Quality", null, listOf(0, 2160, 1440, 1080, 720, 480, 360), Settings.height, title = ::heightName) { Settings.height = it }
        SwitchRow("Save internet", "With automatic quality: as sharp as the screen can show and not more, and less with the screen off. A quality you choose yourself is always loaded.", Settings.savesInternet) {
            Settings.savesInternet = it
            Playing.fit()
        }
        SwitchRow("Start sooner", "The video you will most likely tap is prepared already. Uses a little more internet.", Settings.startsSooner) { Settings.startsSooner = it }
        SwitchRow("Quick quality", "Automatic quality starts as sharp as your internet allowed last time, and gets sharper at once when the internet gets faster. Turned off, the player chooses alone. Counts from the next video on.", Settings.leadsQuality) { Settings.leadsQuality = it }
    }
    Rows("Language") {
        ChoiceRow("Sound", null, listOf("original", "phone") + Settings.languages, Settings.voice, title = {
            when (it) {
                "original" -> said("Original")
                "phone" -> said("Like this phone")
                else -> languageName(it)
            }
        }) {
            Settings.voice = it
            YouTube.forgetPlayers()
        }
    }
    Rows("Below the video") {
        SwitchRow("Dislikes", "From Return YouTube Dislike, which gets to know the video.", Settings.showsDislikes) { Settings.showsDislikes = it }
    }
}

@Composable
fun SponsorPage(page: Page, room: PaddingValues) = SettingsPage("SponsorBlock", page, room) {
    Rows(null) {
        SwitchRow("SponsorBlock", "Jumps over parts that other viewers have marked.", Sponsor.isOn) { Sponsor.isOn = it }
        Unfolding(Sponsor.isOn) {
            for (kind in Sponsor.kinds) {
                ChoiceRow(kind.name, kind.words, Sponsor.Way.entries, Sponsor.way(kind.id), kind.color, { said(it.title) }) { Sponsor.set(it, kind.id) }
            }
        }
    }
    if (Sponsor.isOn) Note("SponsorBlock only gets four letters of a scrambled video id, so it can't tell what you watch.")
}

/** Rows that belong to the switch above them. */
@Composable
private fun Unfolding(isOpen: Boolean, content: @Composable ColumnScope.() -> Unit) =
    AnimatedVisibility(isOpen, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { Column(verticalArrangement = Arrangement.spacedBy(2.dp), content = content) }

@Composable
fun ShortsPage(page: Page, room: PaddingValues) = SettingsPage("Shorts", page, room) {
    Rows(null) {
        SwitchRow("Hide Shorts", "Leaves them out of every list.", Settings.hidesShorts) { Settings.hidesShorts = it }
        ChoiceRow("Quality", null, listOf(0, 2160, 1440, 1080, 720, 480, 360), Settings.shortsHeight, title = ::heightName) { Settings.shortsHeight = it }
    }
    Rows("Break from Shorts") {
        SwitchRow("Remind me to take a break", "Asks after some Shorts if you want to go on. Turned off, you can watch as many as you like.", ShortsBreak.isOn) { ShortsBreak.isOn = it }
        Unfolding(ShortsBreak.isOn) {
            // While it folds away the number is gone already.
            ChoiceRow("Ask me after", null, listOf(10, 20, 30, 50, 100), if (Settings.breakAfter > 0) Settings.breakAfter else Settings.breakLast, title = { said("%lld Shorts", it) }) { Settings.breakAfter = it }
            ChoiceRow("How long a break is", null, listOf(1, 5, 10, 15, 30, 60), Settings.breakMinutes, title = ShortsBreak::name) { Settings.breakMinutes = it }
        }
    }
    if (ShortsBreak.isOn) Note("After that many Shorts PinchyPlay asks if you want to go on. If you take the break, the app is covered until it is over.")
}

@Composable
fun ListsPage(page: Page, room: PaddingValues) = SettingsPage("Home and search", page, room) {
    Rows("Subscriptions") {
        SwitchRow("Newest first", "Sorted by when a video came out. Turned off, YouTube decides the order.", Settings.newestFirst) { Settings.newestFirst = it }
    }
    Rows("Search") {
        SwitchRow("Suggestions while you search", "YouTube gets the letters while you type, without your name, and says what fits.", Settings.suggests) { Settings.suggests = it }
        SwitchRow("Remember searches", "The last 12, on this phone only. Turning it off forgets them.", Searches.isKept, isEnabled = !Profiles.current.isAnonymous) { Searches.isKept = it }
    }
    Rows("Lists") {
        SwitchRow("Tap again for new videos", "A tap on the open tab goes to the top. At the top already, it loads new videos.", Settings.tapsRefresh) { Settings.tapsRefresh = it }
        SwitchRow("Button to the top", "Shows up far down in a list.", Settings.hasTopButton) { Settings.hasTopButton = it }
    }
}

fun heightName(height: Int) = if (height == 0) said("Automatic") else "${height}p"

@Composable
private fun Note(words: String) = Text(said(words), Modifier.padding(horizontal = 16.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LookPage(page: Page, room: PaddingValues) = SettingsPage("Customization", page, room) {
    val isDark = isDark()
    val choices = remember(Colors.video) { Colors.choices(false, Colors.video) }
    Rows("Color") {
        FlowRow(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalArrangement = Arrangement.spacedBy(14.dp), maxItemsInEachRow = 4,
        ) {
            for (choice in choices) {
                val colors = if (isDark) choice.dark else choice.light
                val isOn = Settings.color == choice.id
                Column(Modifier.width(78.dp).soft { Settings.color = choice.id }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val (front, back) = Colors.parse(colors["on-primary"]) to Colors.parse(colors["primary"])
                    val edge = if (isOn) RoundedCornerShape(18.dp) else CircleShape
                    if (choice.isAlwaysBlack) {
                        // Half white and half black. One of them is always as bright or as dark as what is behind.
                        Box(
                            Modifier.size(56.dp).clip(edge).background(Brush.horizontalGradient(0.5f to back, 0.5f to front))
                                .border(1.dp, MaterialTheme.colorScheme.outline, edge),
                            contentAlignment = Alignment.Center,
                        ) { if (isOn) Icon(Icons.Rounded.Check, null, Modifier.clip(CircleShape).background(back).padding(3.dp), front) }
                    } else {
                        Box(Modifier.size(56.dp).clip(edge).background(back), contentAlignment = Alignment.Center) { if (isOn) Icon(Icons.Rounded.Check, null, tint = front) }
                    }
                    Text(said(choice.name), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    if (Colors.isAlwaysBlack(Settings.color)) Note("Always black, day and night. The other colors can be light, too.") else Rows("Light or dark") {
        ChoiceRow("Light or dark", null, listOf("system", "light", "dark"), Settings.mode, title = {
            when (it) {
                "light" -> said("Light")
                "dark" -> said("Dark")
                else -> said("Like this phone")
            }
        }) { Settings.mode = it }
        if (Settings.mode != "light") {
            SwitchRow("Black", "Real black instead of dark grey. Saves battery on screens that turn black pixels off.", Settings.isBlack) { Settings.isBlack = it }
        }
    }
    Rows("App icon") { IconChoice() }
    Note("The new icon comes when you leave the app. Some home screens put it in a new place.")
    Rows("Tabs") {
        for ((tab, name) in listOf(Router.Tab.HOME to "Home", Router.Tab.SEARCH to "Search", Router.Tab.SUBSCRIPTIONS to "Subscriptions")) {
            SwitchRow(name, null, Router.has(tab)) { Router.set(tab, it) }
        }
    }
    Note("Turn off the tabs you don't need. You always stays, because the settings are in there.")
    Rows("Profiles") { ShowsProfiles() }
    Rows("Dock") {
        SwitchRow("Hide it while scrolling", "It goes away on the way down and comes back on the way up.", Settings.hidesDock) {
            Settings.hidesDock = it
            Router.isDockHidden = false
        }
    }
    Rows("Animation") { SwitchRow("Dancing crab", "Next to the search on Home. Tap it and it jumps.", Settings.crabDances) { Settings.crabDances = it } }
}

@Composable
fun PrivacyPage(page: Page, room: PaddingValues) = SettingsPage("Privacy", page, room) {
    @Composable
    fun fact(name: String, words: String) = SettingRow(said(name), said(words))
    Rows("History") {
        if (Profiles.current.isAnonymous) {
            fact("Nothing to choose while anonymous", "Nobody is signed in, and no video, search or place in a video is saved. All of it is gone when you leave or close the app.")
        } else if (Account.isSignedIn) {
            SwitchRow("Watch history", "Videos you watch go into your YouTube history and shape your recommendations, as usual. Only with an account.", Settings.keepsHistory) { Settings.keepsHistory = it }
        } else {
            SwitchRow("Remember on this phone", "The last 30 videos, for recommendations without an account. They never leave the phone as a list.", Settings.keepsWatched) {
                Settings.keepsWatched = it
                if (!it) {
                    Watched.clear()
                    // What was recommended because of them goes, too.
                    HomeStore.forgetSaved()
                    HomeStore.load()
                }
            }
        }
    }
    Rows("Never sent") {
        fact("Reports about how you use the app", "YouTube's own app reports what you tap, scroll past and look at. PinchyPlay has no such reports.")
        fact("Ads and ad tracking", "Ads are never asked for, so nobody measures whether you saw one.")
        fact("Cookies", "None are kept. YouTube gets a new visitor code each time PinchyPlay starts, and another one for each profile.")
        fact("Profiles", "Each one has its own sign-in, history and searches, and none sees those of another. YouTube can still tell that they come from the same internet address.")
        fact("Your account, where it isn't needed", "Searching and loading videos happen without your name. Only whether you like a video and are subscribed is asked with it, and without a history only for the channel.")
    }
    Rows("Other services that are asked") {
        fact("Return YouTube Dislike", "Counts the dislikes. It gets the id of each video you open, but not your name. You can turn it off under Watching.")
        fact("SponsorBlock", "Only when you turn it on under Watching. It gets four letters of a scrambled video id, so it can't tell what you watch, and sees your internet address.")
        fact("GitHub", "Is asked once a day whether there is a new version. It sees your internet address, as every website does. You can turn it off under About PinchyPlay.")
    }
    Rows("Good to know") {
        fact("What YouTube still sees", "Your internet address, as every website does, and with an account what you like, subscribe to and watch. Return YouTube Dislike sees your internet address, too.")
    }
}

@Composable
fun AboutPage(page: Page, room: PaddingValues) = SettingsPage("About PinchyPlay", page, room) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    @Composable
    fun link(name: String, words: String, address: String) =
        SettingRow(name, said(words), action = { context.browse(address) }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = MaterialTheme.colorScheme.outline) }

    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Crab(72.dp)
        Column {
            Text("PinchyPlay ${Updates.mine}", style = MaterialTheme.typography.titleLarge)
            Text(said("Unofficial. Not connected to YouTube or Google."), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
    Rows("Updates") {
        SettingRow(said("Check for updates"), Updates.words, action = { scope.launch { Updates.check() } })
        SwitchRow("Tell me about updates", "Looks once a day and shows each new version once.", Settings.tellsUpdates) { Settings.tellsUpdates = it }
    }
    Rows("On GitHub") { link("PinchyPlay", "This app. Open source, GPL-3.0", "https://github.com/TrapNewz/PinchyPlay") }
    Rows("Thanks to") {
        link("Opaline by verback2308", "Showed how to play videos and sign in. GPL-3.0", "https://github.com/verback2308/Opaline")
        link("SponsorBlock", "Its community marks the parts to skip. CC BY-NC-SA 4.0", "https://sponsor.ajay.app")
        link("YTKACE", "Showed how to reach YouTube's streams. MIT", "https://github.com/itzzace/ytkace")
        link("Google Sans Flex", "The font. SIL Open Font License", "https://fonts.google.com/specimen/Google+Sans+Flex")
    }
}
