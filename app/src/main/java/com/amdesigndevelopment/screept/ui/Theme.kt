package com.amdesigndevelopment.screept.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import kotlin.math.abs

/** The colours of the secure chat of ScreepT, from the same formulas (ChatStyle.java of the desktop) */
class Palette(val dark: Boolean) {
    val panel = if (dark) Color(0xFF2B2D30) else Color(0xFFF2F2F2)
    val chatBg = mix(panel, Color.Black, if (dark) 0.28f else 0.04f)
    val accent = if (dark) Color(0xFF2FB5A8) else Color(0xFF1B8F84)
    val bubbleIn = if (dark) mix(chatBg, Color.White, 0.07f) else mix(Color.White, Color.Black, 0.02f)
    val bubbleOut = if (dark) mix(chatBg, accent, 0.24f) else mix(Color.White, accent, 0.14f)
    val text = if (dark) Color(0xFFDFE1E5) else Color(0xFF1E1F22)
    /** A little nearer to the text than on the desktop: a phone is read in the sun too */
    val muted = mix(text, chatBg, 0.36f)
    val line = mix(chatBg, text, 0.12f)
    val field = mix(panel, text, 0.06f)
    val onAccent = Color.White
    val amber = Color(0xFFE0A53C)
    val star = Color(0xFFF2B84B)
    val green = Color(0xFF3FAE6A)
    val danger = if (dark) Color(0xFFE0766A) else Color(0xFFB3392B)

    companion object {
        fun mix(a: Color, b: Color, toB: Float) =
            Color(a.red + (b.red - a.red) * toB, a.green + (b.green - a.green) * toB, a.blue + (b.blue - a.blue) * toB)

        private val avatars = listOf(0xFF2FB5A8, 0xFFE0A53C, 0xFF6FA39C, 0xFF5B8FD6, 0xFFD9776A, 0xFF8C86D9, 0xFF7DAF54).map { Color(it) }

        /** The same colour a contact has on the desktop */
        fun avatar(id: String) = avatars[abs(id.hashCode() % avatars.size)]
    }
}

val LocalPalette = staticCompositionLocalOf { Palette(true) }
val colors @Composable get() = LocalPalette.current

@Composable
fun ScreepTTheme(light: Boolean, content: @Composable () -> Unit) {
    val p = Palette(!light)
    val scheme = (if (light) lightColorScheme() else darkColorScheme()).copy(
        primary = p.accent, onPrimary = p.onAccent, secondary = p.accent, onSecondary = p.onAccent, background = p.panel, onBackground = p.text,
        surface = p.panel, onSurface = p.text, surfaceVariant = p.field, onSurfaceVariant = p.muted, outline = p.muted, outlineVariant = p.line,
        surfaceContainer = p.field, surfaceContainerHigh = p.field, surfaceContainerHighest = p.field, surfaceContainerLow = p.panel, error = p.danger,
        primaryContainer = p.bubbleOut, onPrimaryContainer = p.text, secondaryContainer = p.bubbleOut, onSecondaryContainer = p.text,
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(scheme) { ProvideTextStyle(TextStyle.Default, content) }
    }
}
