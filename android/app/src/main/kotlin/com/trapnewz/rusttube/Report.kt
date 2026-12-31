// "Report a bug" and "Request a feature". Someone writes here, and GitHub's page opens with
// it filled in. They send it there with their own account: a key for GitHub inside the app
// could be taken out by anyone.

package com.trapnewz.rusttube

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
private class Report(val kind: String, val title: String, val what: String, val device: String)

@Serializable
private class ReportAddress(val address: String, @SerialName("is_cut") val isCut: Boolean)

@Composable
fun ReportPage(isBug: Boolean, page: Page, room: PaddingValues) = SettingsPage(if (isBug) "Report a bug" else "Request a feature", page, room) {
    val context = LocalContext.current
    // Only what helps to find a bug. No name, no account, nothing that was watched.
    var device by rememberSaveable { mutableStateOf("PinchyPlay ${Updates.mine}, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}") }
    var wasCut by rememberSaveable { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }
    // Kept until someone deletes it: GitHub can ask for a password first, or be left again.
    val title = if (isBug) Settings.bugTitle else Settings.ideaTitle
    val what = if (isBug) Settings.bugWords else Settings.ideaWords
    fun setTitle(words: String) = if (isBug) Settings.bugTitle = words else Settings.ideaTitle = words
    fun setWhat(words: String) = if (isBug) Settings.bugWords = words else Settings.ideaWords = words

    @Composable
    fun field(name: String, words: String, lines: Int, most: Int, change: (String) -> Unit) =
        OutlinedTextField(words, change, Modifier.fillMaxWidth(), label = { Text(said(name)) }, minLines = lines, maxLines = most, shape = RoundedCornerShape(24.dp))

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        field("Title", title, 1, 3, ::setTitle)
        field(if (isBug) "What did you do, and what happened?" else "What should it do, and what do you need it for?", what, 6, 16, ::setWhat)
        field("Version and device", device, 1, 3) { device = it }
    }
    Text(
        said("GitHub opens with this filled in. You send it there with your own account, and everybody can read it. Nothing is sent before that."),
        Modifier.padding(horizontal = 16.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Pill(said("Open GitHub"), Icons.AutoMirrored.Rounded.OpenInNew, isStrong = true, isEnabled = what.isNotBlank()) {
            val report = Report(if (isBug) "bug" else "idea", title, what, device)
            val answer = Core.value<ReportAddress>("issue", json.encodeToString(report).encodeToByteArray())
            if (answer?.isCut == true) context.copy(what)
            wasCut = answer?.isCut == true
            failed = answer == null || !context.browse(answer.address)
        }
        AnimatedVisibility(title.isNotEmpty() || what.isNotEmpty()) {
            Pill(said("Delete")) {
                setTitle("")
                setWhat("")
                wasCut = false
                failed = false
            }
        }
    }
    AnimatedVisibility(wasCut || failed) {
        Text(
            said(if (failed) "GitHub can't be opened right now." else "That is too long for GitHub's page. The whole text is copied: paste it there."),
            Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun Context.copy(words: String) = getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, words))
