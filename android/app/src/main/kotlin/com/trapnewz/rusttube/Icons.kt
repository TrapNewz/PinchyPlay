// The icon on the home screen. Android has no way to change one, but an app can have several
// entries there, each with its own icon, and turn all of them off but one.

package com.trapnewz.rusttube

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

enum class AppIcon(val title: String, private val entry: String, val front: Int, val back: Int) {
    PINCHY("Pinchy", "MainActivity", R.drawable.icon_pinchy, R.color.icon_pinchy),
    BADGE("Badge", "BadgeIcon", R.drawable.icon_badge, R.color.icon_badge),
    CLAWS("Claws up", "ClawsIcon", R.drawable.icon_claws, R.color.icon_claws);

    private fun name(context: Context) = ComponentName(context, "com.trapnewz.rusttube.$entry")

    private fun isOn(context: Context) = when (context.packageManager.getComponentEnabledSetting(name(context))) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        // As the app came
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> this == PINCHY
        else -> false
    }

    /** The new one first: without any the app would be gone from the phone for a moment. */
    private fun turnOn(context: Context) {
        fun set(icon: AppIcon, isOn: Boolean) = context.packageManager.setComponentEnabledSetting(
            icon.name(context), if (isOn) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP,
        )
        set(this, true)
        for (icon in entries) if (icon != this) set(icon, false)
    }

    companion object {
        /** What someone chose, also when the home screen doesn't have it yet. */
        fun chosen(context: Context) = entries.firstOrNull { it.name == Settings.icon } ?: entries.firstOrNull { it.isOn(context) } ?: PINCHY

        /** Android closes an app whose entry is turned off. So this waits until nobody looks and nothing plays. */
        fun apply(context: Context) {
            if (Playing.wantsToPlay || Playing.isInPip) return
            val icon = chosen(context)
            if (!icon.isOn(context)) icon.turnOn(context)
        }
    }
}

@Composable
fun IconChoice() {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var chosen by remember { mutableStateOf(AppIcon.chosen(context)) }
    Row(Modifier.fillMaxWidth().background(colors.surfaceContainer).padding(vertical = 16.dp, horizontal = 8.dp), Arrangement.SpaceEvenly) {
        for (icon in AppIcon.entries) {
            val isOn = icon == chosen
            Column(
                Modifier.weight(1f).semantics { selected = isOn }.soft {
                    Settings.icon = icon.name
                    chosen = icon
                },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.border(3.dp, if (isOn) colors.primary else Color.Transparent, RoundedCornerShape(22.dp)).padding(5.dp)) {
                    Box(Modifier.size(64.dp).clip(RoundedCornerShape(17.dp)).background(colorResource(icon.back)), contentAlignment = Alignment.Center) {
                        // Launchers show the middle 72 of 108 parts.
                        Image(painterResource(icon.front), null, Modifier.requiredSize(96.dp))
                    }
                }
                Text(said(icon.title), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
