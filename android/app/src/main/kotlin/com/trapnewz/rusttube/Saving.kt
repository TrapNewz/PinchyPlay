// Saving a video in Watch later or in a playlist of the account.

package com.trapnewz.rusttube

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object Saving {
    /** Tells for a moment what happened, where there is no sheet to show it. */
    class Notice(val words: String, val icon: ImageVector)

    private val scope = MainScope()

    /** The video someone chooses playlists for. */
    var item by mutableStateOf<Item?>(null)
        private set
    var lists by mutableStateOf<List<Save>>(emptyList())
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var notice by mutableStateOf<Notice?>(null)
        private set
    private var asking: Job? = null
    /** One change at a time, so that the last tap also arrives last. */
    private val changes = Mutex()

    val isPossible get() = Account.isSignedIn && Settings.saves

    fun open(new: Item) {
        item = new
        lists = emptyList()
        load()
    }

    fun close() {
        asking?.cancel()
        item = null
    }

    fun load() {
        val video = item?.id ?: return
        problem = null
        asking?.cancel()
        val session = Account.session
        asking = scope.launch {
            try {
                val all = YouTube.saves(video, session.key())
                // Every account has this one, also when YouTube leaves it out.
                val later = all.firstOrNull { it.id == Item.watchLater.id } ?: Save(Item.watchLater.id, Item.watchLater.title, false)
                if (item?.id == video) lists = listOf(later) + all.filter { it.id != later.id }
            } catch (stop: CancellationException) {
                throw stop
            } catch (failed: Exception) {
                if (item?.id == video) problem = failed.message
            }
        }
    }

    /** Shows it at once, and takes it back if YouTube says no. */
    fun set(list: Save, isIn: Boolean) {
        val video = item?.id ?: return
        problem = null
        mark(list.id, isIn)
        val session = Account.session
        scope.launch {
            try {
                changes.withLock { YouTube.save(video, list.id, isIn, session.key()) }
            } catch (failed: Problem) {
                // Another profile is open, and it has nothing to do with that.
                if (session !== Account.session) return@launch
                // The sheet can be closed already, but it must not look as if it had worked.
                if (item?.id != video) return@launch tell(failed.message.orEmpty(), Icons.Rounded.WarningAmber)
                // Whoever tapped again meanwhile keeps that.
                if (lists.any { it.id == list.id && it.has == isIn }) mark(list.id, !isIn)
                problem = failed.message
            }
        }
    }

    private fun mark(id: String, isIn: Boolean) {
        lists = lists.map { if (it.id == id) it.copy(has = isIn) else it }
    }

    fun later(item: Item) {
        val session = Account.session
        scope.launch {
            val (words, icon) = try {
                YouTube.save(item.id, Item.watchLater.id, true, session.key())
                said("Saved to Watch later") to Icons.Rounded.Check
            } catch (failed: Problem) {
                failed.message.orEmpty() to Icons.Rounded.WarningAmber
            }
            if (session === Account.session) tell(words, icon)
        }
    }

    /** Another profile is open, and the sheet was about the playlists of the last one. */
    fun leaveProfile() {
        close()
        lists = emptyList()
        problem = null
        notice = null
    }

    fun tell(words: String, icon: ImageVector) {
        val new = Notice(words, icon)
        notice = new
        scope.launch {
            delay(2400)
            if (notice === new) notice = null
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveSheet() {
    if (Saving.item == null) return
    ModalBottomSheet({ Saving.close() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(said("Save to"), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.headlineSmall)
                Pill(said("Done")) { Saving.close() }
            }
            if (Saving.lists.isEmpty()) {
                Waiting(Saving.problem) { Saving.load() }
            } else {
                Saving.problem?.let { Text(it, Modifier.padding(horizontal = 16.dp), MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Rows(null) {
                    for (list in Saving.lists) {
                        val icon = if (list.id == Item.watchLater.id) Icons.Rounded.Schedule else Icons.AutoMirrored.Rounded.PlaylistPlay
                        Box(Modifier.toggleable(list.has, role = Role.Checkbox) { Saving.set(list, it) }) { SettingRow(list.title, null, icon) { Mark(list.has) } }
                    }
                }
            }
        }
    }
}

/** A round mark that jumps a bit when it is chosen. */
@Composable
fun Mark(isOn: Boolean) {
    val colors = MaterialTheme.colorScheme
    val size by animateFloatAsState(if (isOn) 1f else 0.86f, spring(0.4f, 600f), label = "mark")
    Icon(if (isOn) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(26.dp).scale(size), if (isOn) colors.primary else colors.outline)
}

@Composable
fun SaveNotice(modifier: Modifier) {
    // What it said stays while it goes away.
    var last by remember { mutableStateOf<Saving.Notice?>(null) }
    Saving.notice?.let { last = it }
    AnimatedVisibility(Saving.notice != null, modifier, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
        val notice = last ?: return@AnimatedVisibility
        val colors = MaterialTheme.colorScheme
        Row(
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }.clip(CircleShape).background(colors.inverseSurface).padding(horizontal = 18.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(notice.icon, null, Modifier.size(20.dp), colors.inverseOnSurface)
            Text(notice.words, color = colors.inverseOnSurface, style = MaterialTheme.typography.labelLarge)
        }
    }
}
