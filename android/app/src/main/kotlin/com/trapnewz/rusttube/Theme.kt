// Colors and letters. The colors come from the Rust core, the same ones as on the iPhone.

package com.trapnewz.rusttube

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.scale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

object Colors {
    @Serializable
    data class Choice(
        val id: String, val name: String, val light: Map<String, String>, val dark: Map<String, String>,
        /** Without a light side, whatever the phone says. */
        @SerialName("always_black") val isAlwaysBlack: Boolean = false,
    )

    @Serializable
    private data class Painted(@SerialName("choices") val choices: List<Choice>)

    private const val NO_VIDEO = "#4285f4"

    /** The color of the video someone watches. */
    var video by mutableStateOf(NO_VIDEO)
        private set

    /** Another profile is open, and its colors tell nothing about what the last one watched. */
    fun forgetVideo() {
        video = NO_VIDEO
    }

    /** Takes the color that suits the picture of a video best. */
    fun follow(picture: Bitmap) {
        val small = picture.scale(96, 54)
        val pixels = IntArray(96 * 54).also { small.getPixels(it, 0, 96, 0, 0, 96, 54) }
        val bytes = ByteArray(pixels.size * 4) { at -> (pixels[at / 4] shr intArrayOf(16, 8, 0, 24)[at % 4]).toByte() }
        Core.text("seed", bytes)?.let { video = it }
    }

    fun choices(isBlack: Boolean, video: String): List<Choice> {
        val wish = fields("color" to "blue", "custom" to "#00897b", "video" to video, "black" to isBlack)
        // Choosing a color of one's own comes later.
        return Core.value<Painted>("theme", wish.toString().encodeToByteArray())?.choices.orEmpty().filter { it.id != "custom" }
    }

    private val alwaysBlack by lazy { choices(false, video).filter { it.isAlwaysBlack }.map { it.id } }

    fun isAlwaysBlack(color: String) = color in alwaysBlack

    fun parse(hex: String?): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Magenta)

    fun scheme(from: Map<String, String>, isDark: Boolean): ColorScheme {
        fun of(name: String) = parse(from[name])
        val start = if (isDark) darkColorScheme() else lightColorScheme()
        return start.copy(
            primary = of("primary"), onPrimary = of("on-primary"),
            primaryContainer = of("primary-container"), onPrimaryContainer = of("on-primary-container"),
            inversePrimary = of("primary-container"),
            secondary = of("on-surface-variant"), onSecondary = of("surface"),
            secondaryContainer = of("secondary-container"), onSecondaryContainer = of("on-secondary-container"),
            tertiary = of("tertiary"), onTertiary = of("surface"),
            tertiaryContainer = of("secondary-container"), onTertiaryContainer = of("on-secondary-container"),
            background = of("surface"), onBackground = of("on-surface"),
            surface = of("surface"), onSurface = of("on-surface"),
            surfaceVariant = of("surface-highest"), onSurfaceVariant = of("on-surface-variant"),
            surfaceTint = of("primary"),
            inverseSurface = of("inverse-surface"), inverseOnSurface = of("inverse-on-surface"),
            outline = of("outline"), outlineVariant = of("outline-variant"),
            surfaceDim = of("surface"), surfaceBright = of("surface-highest"),
            surfaceContainerLowest = of("surface"), surfaceContainerLow = of("surface-low"),
            surfaceContainer = of("surface-container"), surfaceContainerHigh = of("surface-high"),
            surfaceContainerHighest = of("surface-highest"),
        )
    }
}

/** Google Sans Flex, from the files of the iPhone app. */
@OptIn(ExperimentalTextApi::class)
private fun letters(context: Context): FontFamily {
    val weights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
    return runCatching {
        FontFamily(weights.map { Font("GoogleSansFlex.ttf", context.assets, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight))) })
    }.getOrDefault(FontFamily.SansSerif)
}

private var family: FontFamily? = null

private fun typography(context: Context): Typography {
    val family = family ?: letters(context).also { family = it }
    fun style(size: Int, weight: FontWeight, height: Int) = TextStyle(fontFamily = family, fontSize = size.sp, fontWeight = weight, lineHeight = height.sp)
    return Typography(
        headlineLarge = style(30, FontWeight.Bold, 36), headlineMedium = style(26, FontWeight.Bold, 32), headlineSmall = style(22, FontWeight.Bold, 28),
        titleLarge = style(20, FontWeight.SemiBold, 26), titleMedium = style(16, FontWeight.SemiBold, 21), titleSmall = style(14, FontWeight.SemiBold, 19),
        bodyLarge = style(16, FontWeight.Normal, 22), bodyMedium = style(14, FontWeight.Normal, 20), bodySmall = style(13, FontWeight.Normal, 17),
        labelLarge = style(14, FontWeight.Medium, 18), labelMedium = style(12, FontWeight.SemiBold, 16), labelSmall = style(11, FontWeight.SemiBold, 14),
    )
}

@Composable
fun isDark() = Colors.isAlwaysBlack(Settings.color) || when (Settings.mode) {
    "light" -> false
    "dark" -> true
    else -> isSystemInDarkTheme()
}

@Composable
fun Themed(context: Context, isDark: Boolean = isDark(), content: @Composable () -> Unit) {
    val (black, video, color) = Triple(Settings.isBlack, Colors.video, Settings.color)
    val choices = remember(black, video) { Colors.choices(black, video) }
    val choice = choices.firstOrNull { it.id == color } ?: choices.firstOrNull()
    val scheme = remember(choice, isDark) { choice?.let { Colors.scheme(if (isDark) it.dark else it.light, isDark) } ?: if (isDark) darkColorScheme() else lightColorScheme() }
    MaterialTheme(
        colorScheme = scheme,
        typography = remember { typography(context) },
        shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(32.dp)),
    ) {
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface, content = content)
    }
}
