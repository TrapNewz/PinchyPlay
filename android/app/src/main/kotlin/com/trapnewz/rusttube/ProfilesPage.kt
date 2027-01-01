// The profiles: on the page You, on a page of their own, and the question at the start.

package com.trapnewz.rusttube

import android.view.inputmethod.EditorInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Material has none. */
val Sunglasses: ImageVector by lazy {
    ImageVector.Builder("Sunglasses", 24.dp, 24.dp, 24f, 24f).addPath(
        addPathNodes(
            "M1.9 6.8h20.2c.5 0 .9.4.9.9v.8c0 .4-.3.8-.7.9v2.5c0 2.6-2.1 4.7-4.7 4.7s-4.7-2.1-4.7-4.7v-1.7c0-.5-.4-.8-.9-.8s-.9.3-.9.8v1.7c0 2.6-2.1 4.7-4.7 4.7" +
                "s-4.7-2.1-4.7-4.7v-2.5c-.4-.1-.7-.5-.7-.9v-.8c0-.5.4-.9.9-.9z"
        ),
        fill = SolidColor(Color.Black),
    ).build()
}

// The start

/**
 * Who is there comes first, then everything else. The app is built anew for each profile, so that no page can keep
 * something of the last one.
 */
@Composable
fun Entrance(main: @Composable () -> Unit) = Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    if (Profiles.isAsking) {
        Chooser()
    } else if (!Profiles.isChanging) {
        key(Profiles.round) {
            val part = remember { Animatable(if (Profiles.round == 0) 1f else 0f) }
            LaunchedEffect(Unit) { part.animateTo(1f, tween(220)) }
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = part.value }) { if (Profiles.current.isAnonymous) Forgetful(main) else main() }
        }
    }
}

/** Keyboards learn from what is typed, and this asks them not to. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Forgetful(content: @Composable () -> Unit) = InterceptPlatformTextInput({ request, next ->
    next.startInputMethod(
        object : PlatformTextInputMethodRequest {
            override fun createInputConnection(outAttributes: EditorInfo) =
                request.createInputConnection(outAttributes).also { outAttributes.imeOptions = outAttributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING }
        }
    )
}, content)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chooser() {
    var chosen by remember { mutableStateOf<String?>(null) }
    val activity = LocalActivity.current
    // Whoever leaves here has not opened anything. The question is still there when they come back.
    BackHandler {
        Profiles.forgetLink()
        activity?.moveTaskToBack(true)
    }
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = 12.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(36.dp, Alignment.CenterVertically),
        ) {
            Text(said("Who's watching?"), Modifier.semantics { heading() }, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineLarge)
            FlowRow(Modifier.widthIn(max = 520.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(28.dp)) {
                for ((place, profile) in (Profiles.roster.all + Profile.anonymous).withIndex()) {
                    FaceWithName(profile, 84.dp, Modifier.width(wide(106.dp)).rises(place), isWaiting = Profiles.isChanging && chosen == profile.id) {
                        chosen = profile.id
                        Profiles.choose(profile)
                    }
                }
            }
        }
    }
}

// The picture of a profile

/** Its color and the first letter of its name. */
@Composable
fun Face(profile: Profile, size: Dp) {
    // Black and white has no other color at all.
    val isPlain = Colors.isAlwaysBlack(Settings.color)
    val colors = MaterialTheme.colorScheme
    val back by animateColorAsState(if (isPlain) colors.surfaceContainerHighest else Colors.parse(profile.paint), label = "face")
    val front = if (isPlain) colors.onSurface else Color.White
    Box(Modifier.size(size).clip(CircleShape).background(back).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        if (profile.isAnonymous) {
            Icon(Sunglasses, null, Modifier.size(size * 0.6f), front)
        } else {
            // As large as the picture is, whatever size the phone's letters have.
            val letters = with(LocalDensity.current) { (size * 0.44f).toSp() }
            Text(profile.letter, color = front, maxLines = 1, style = MaterialTheme.typography.titleLarge.copy(fontSize = letters, lineHeight = letters, fontWeight = FontWeight.SemiBold))
        }
    }
}

/** A name needs more room with larger letters. */
@Composable
private fun wide(width: Dp) = width * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)

/** The open one has a ring. Where none is open yet, TalkBack doesn't speak of that. */
@Composable
private fun FaceWithName(profile: Profile, size: Dp, modifier: Modifier, isOpen: Boolean? = null, isWaiting: Boolean = false, action: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column((if (isOpen != null) modifier.semantics { selected = isOpen } else modifier).soft(action), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.border(3.dp, if (isOpen == true) colors.primary else Color.Transparent, CircleShape).padding(6.dp), contentAlignment = Alignment.Center) {
            Face(profile, size)
            if (isWaiting) Box(Modifier.size(size).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(size / 2), Color.White) }
        }
        Text(
            profile.title, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, color = if (isOpen != false) colors.onSurface else colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = if (isOpen == true) FontWeight.SemiBold else FontWeight.Normal),
        )
    }
}

// On the page You

/** All of them in a row. A tap opens one, a tap on the open one changes its name or color. */
@Composable
fun ProfilesCard() {
    var edited by remember { mutableStateOf<Edited?>(null) }
    val colors = MaterialTheme.colorScheme
    Rows("Profiles") {
        Row(Modifier.fillMaxWidth().background(colors.surfaceContainer).horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val width = Modifier.width(wide(78.dp))
            for (profile in Profiles.roster.all + Profile.anonymous) {
                val isOpen = profile.id == Profiles.current.id
                FaceWithName(profile, 54.dp, width, isOpen) {
                    if (!isOpen) Profiles.choose(profile) else if (profile.isAnonymous) Router.show(Place.Profiles) else edited = Edited(profile)
                }
            }
            if (Profiles.roster.hasRoom) {
                Column(
                    width.soft { edited = Edited.new() }.clearAndSetSemantics { contentDescription = said("New profile") },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val edge = colors.outline
                    Box(
                        Modifier.padding(6.dp).size(54.dp).drawBehind {
                            val line = 2.dp.toPx()
                            drawCircle(edge, size.minDimension / 2 - line / 2, Offset(size.width / 2, size.height / 2), style = Stroke(line, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()))))
                        },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Add, null, tint = colors.primary) }
                    Text(said("New"), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        SettingRow(said("Manage profiles"), said("Names, colors, and who is asked at the start"), Icons.Rounded.ManageAccounts, { Router.show(Place.Profiles) }) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.outline)
        }
    }
    edited?.let { ProfileSheet(it) { edited = null } }
}

/** In place of the card for signing in. */
@Composable
fun AnonymousCard(modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(colors.secondaryContainer).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Sunglasses, null, Modifier.size(28.dp), colors.onSecondaryContainer)
            Text(said("You are anonymous"), color = colors.onSecondaryContainer, style = MaterialTheme.typography.titleLarge)
        }
        Text(
            said("Nobody is signed in, and nothing you search for or watch is saved here. YouTube and your network still see your connection."),
            color = colors.onSecondaryContainer, style = MaterialTheme.typography.bodyMedium,
        )
        val before = Profiles.roster.before
        Pill(said("Back to %@", before.name), isStrong = true) { Profiles.choose(before) }
    }
}

// Making and changing one

private class Edited(val profile: Profile, val isNew: Boolean = false) {
    companion object {
        fun new() = Edited(Profile("", Profiles.roster.freeName, Profiles.roster.freeColor), isNew = true)
    }
}

/** Half an emoji is none. */
private fun short(name: String) = name.take(24).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ProfileSheet(edited: Edited, close: () -> Unit) {
    val (old, isNew) = edited.profile to edited.isNew
    // The name it would get anyway is only shown, so that nobody has to delete it first.
    var name by remember { mutableStateOf(if (isNew) "" else old.name) }
    var color by remember { mutableIntStateOf(old.color) }
    var isRemoving by remember { mutableStateOf(false) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme

    /** The sheet goes first: the app is built anew under it. */
    fun end(then: () -> Unit) {
        scope.launch {
            sheet.hide()
            close()
            then()
        }
    }

    fun save() {
        // Somebody who types nothing still gets a profile with a name.
        val wanted = name.trim().ifEmpty { old.name }
        if (isNew) end { Profiles.choose(Profiles.roster.add(wanted, color), stays = true) } else end { Profiles.roster.change(old.copy(name = wanted, color = color)) }
    }

    ModalBottomSheet(close, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 24.dp).padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(said(if (isNew) "New profile" else "Change profile"), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                Pill(said("Save"), isStrong = true) { save() }
            }
            Face(Profile(old.id, name.ifBlank { old.name }, color), 84.dp)
            OutlinedTextField(
                name, { name = short(it) }, Modifier.fillMaxWidth(), label = { Text(said("Name")) }, placeholder = { Text(old.name) }, singleLine = true, shape = RoundedCornerShape(24.dp),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save() }),
            )
            if (!Colors.isAlwaysBlack(Settings.color)) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalArrangement = Arrangement.spacedBy(10.dp), maxItemsInEachRow = 4) {
                    for ((place, paint) in Profile.colors.withIndex()) {
                        val isOn = place == color
                        Box(
                            Modifier.clip(CircleShape).selectable(isOn, role = Role.RadioButton) { color = place }.semantics { contentDescription = said("Color %lld", place + 1) }
                                .border(2.dp, if (isOn) colors.primary else Color.Transparent, CircleShape).padding(5.dp).size(44.dp).clip(CircleShape).background(Colors.parse(paint)),
                            contentAlignment = Alignment.Center,
                        ) { if (isOn) Icon(Icons.Rounded.Check, null, tint = Color.White) }
                    }
                }
            }
            if (isNew) {
                Text(said("It gets its own YouTube sign-in, history, searches and recommendations."), textAlign = TextAlign.Center, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            } else if (Profiles.roster.canRemove(old)) {
                Pill(said("Remove profile")) { isRemoving = true }
            }
        }
    }
    if (isRemoving) {
        AlertDialog(
            { isRemoving = false },
            confirmButton = {
                TextButton({
                    isRemoving = false
                    end { Profiles.remove(old) }
                }) { Text(said("Remove"), color = colors.error) }
            },
            dismissButton = { TextButton({ isRemoving = false }) { Text(said("Cancel")) } },
            title = { Text(said("Remove %@?", old.name)) },
            text = { Text(said("Its sign-in, history, searches and places in videos are deleted from this phone. What is in its YouTube account stays there.")) },
        )
    }
}

// The page

@Composable
fun ProfilesPage(page: Page, room: PaddingValues) = SettingsPage("Profiles", page, room) {
    var edited by remember { mutableStateOf<Edited?>(null) }
    val colors = MaterialTheme.colorScheme
    val roster = Profiles.roster

    @Composable
    fun choice(start: Roster.Start, name: String, words: String) {
        val isOn = roster.start == start
        Box(Modifier.selectable(isOn, role = Role.RadioButton) { roster.start = start }) { SettingRow(said(name), said(words)) { Mark(isOn) } }
    }

    Rows("Who uses PinchyPlay") {
        for (profile in roster.all) {
            val account = said(if (Account.isSignedIn(roster.drawer(profile))) "Signed in to YouTube" else "Not signed in")
            SettingRow(profile.name, if (profile.id == Profiles.current.id) "${said("Open now")} · $account" else account, action = { edited = Edited(profile) }, start = { Face(profile, 44.dp) }) {
                Icon(Icons.Rounded.Edit, said("Change profile"), Modifier.size(20.dp), colors.outline)
            }
        }
        if (roster.hasRoom) {
            SettingRow(said("New profile"), action = { edited = Edited.new() }, start = { Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, null, tint = colors.primary) } })
        }
    }
    AnimatedVisibility(roster.isShown, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Rows("When PinchyPlay starts") {
            choice(Roster.Start.LAST, "Use the last profile", "Opens the one you used last, also the anonymous one.")
            choice(Roster.Start.ASK, "Ask which profile", "Only after the app was really closed, not each time you come back to it.")
        }
    }
    Rows("On the page You") { ShowsProfiles() }
    Rows("Good to know") {
        SettingRow(said("What each profile has for itself"), said("Its YouTube sign-in, history, searches, recommendations, and where videos were left. The look of the app and the player are the same for all."))
        SettingRow(
            said("Anonymous"),
            said("Nobody is signed in there, and the app keeps nothing: no history, no searches, no places in videos. YouTube, your internet provider and your network still see your connection, so it doesn't hide you from them."),
        )
    }
    edited?.let { ProfileSheet(it) { edited = null } }
}

/** Also under Customization: without the profiles on the page You nobody would find it here again. */
@Composable
fun ShowsProfiles() = SwitchRow(
    "Profiles on the You page", "Turned off, they are out of the way and nobody is asked at the start. Nothing in them is lost.", Profiles.roster.isShown,
) { Profiles.roster.isShown = it }
