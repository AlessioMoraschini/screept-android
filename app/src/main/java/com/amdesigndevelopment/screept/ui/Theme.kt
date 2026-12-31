package com.amdesigndevelopment.screept.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import com.amdesigndevelopment.screept.Look
import com.amdesigndevelopment.screept.Mode
import kotlin.math.abs

/** The colours of the secure chat of ScreepT, from the same formulas (ChatStyle.java of the desktop), with what the user changed */
class Palette(val dark: Boolean, val look: Look = Look()) {
    val panel = if (look.mode == Mode.BLACK) Color.Black else if (dark) Color(0xFF2B2D30) else Color(0xFFF2F2F2)
    val text = if (dark) Color(0xFFDFE1E5) else Color(0xFF1E1F22)
    val chatBg = mix(panel, Color.Black, if (dark) 0.28f else 0.04f).let { if (look.tint == 0) it else mix(it, Color(look.tint), if (dark) 0.22f else 0.20f) }
    /** Whatever colour is chosen, it is moved towards the text until it can be read on the panel */
    val accent = readable(if (look.accent != 0) Color(look.accent) else if (dark) Color(0xFF2FB5A8) else Color(0xFF1B8F84))
    val bubbleIn = if (dark) mix(chatBg, Color.White, if (look.mode == Mode.BLACK) 0.12f else 0.07f) else mix(Color.White, Color.Black, 0.02f)
    val bubbleOut = quiet((if (look.bubble != 0) Color(look.bubble) else accent).let { if (dark) mix(chatBg, it, if (look.bubble != 0) 0.38f else 0.24f) else mix(Color.White, it, if (look.bubble != 0) 0.26f else 0.14f) })
    /** A little nearer to the text than on the desktop: a phone is read in the sun too */
    val muted = mix(text, chatBg, 0.36f)
    val line = mix(chatBg, text, 0.12f)
    val field = mix(panel, text, if (look.mode == Mode.BLACK) 0.11f else 0.06f)
    val onAccent = if (contrast(Color.White, accent) >= 2.4f) Color.White else Color(0xFF16181A)
    val amber = if (dark) Color(0xFFE0A53C) else Color(0xFF8A5A00)
    val star = Color(0xFFF2B84B)
    val green = if (dark) Color(0xFF3FAE6A) else Color(0xFF1F7A45)
    val danger = if (dark) Color(0xFFE0766A) else Color(0xFFB3392B)

    private fun readable(wanted: Color): Color {
        var c = wanted
        repeat(12) { if (contrast(c, panel) < 3f) c = mix(c, text, 0.12f) }
        return c
    }

    /** A strong colour under the text is weakened until the text can be read */
    private fun quiet(wanted: Color): Color {
        var c = wanted
        repeat(12) { if (contrast(c, text) < 4.5f) c = mix(c, if (dark) Color.Black else Color.White, 0.15f) }
        return c
    }

    companion object {
        fun mix(a: Color, b: Color, toB: Float) =
            Color(a.red + (b.red - a.red) * toB, a.green + (b.green - a.green) * toB, a.blue + (b.blue - a.blue) * toB)

        fun contrast(a: Color, b: Color): Float {
            val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
            return (high + 0.05f) / (low + 0.05f)
        }

        private val avatars = listOf(0xFF2FB5A8, 0xFFE0A53C, 0xFF6FA39C, 0xFF5B8FD6, 0xFFD9776A, 0xFF8C86D9, 0xFF7DAF54).map { Color(it) }

        /** The same colour a contact has on the desktop */
        fun avatar(id: String) = avatars[abs(id.hashCode() % avatars.size)]
    }
}

val LocalPalette = staticCompositionLocalOf { Palette(true) }
val colors @Composable get() = LocalPalette.current

@Composable
fun ScreepTTheme(look: Look, content: @Composable () -> Unit) {
    val system = isSystemInDarkTheme()
    val p = remember(look, system) { Palette(if (look.mode == Mode.SYSTEM) system else look.mode != Mode.LIGHT, look) }
    val scheme = remember(p) {
        (if (p.dark) darkColorScheme() else lightColorScheme()).copy(
            primary = p.accent, onPrimary = p.onAccent, secondary = p.accent, onSecondary = p.onAccent, background = p.panel, onBackground = p.text,
            surface = p.panel, onSurface = p.text, surfaceVariant = p.field, onSurfaceVariant = p.muted, outline = p.muted, outlineVariant = p.line,
            surfaceContainer = p.field, surfaceContainerHigh = p.field, surfaceContainerHighest = p.field, surfaceContainerLow = p.panel, error = p.danger,
            primaryContainer = p.bubbleOut, onPrimaryContainer = p.text, secondaryContainer = p.bubbleOut, onSecondaryContainer = p.text,
        )
    }
    val screen = LocalDensity.current
    CompositionLocalProvider(LocalPalette provides p, LocalDensity provides Density(screen.density, screen.fontScale * look.textPercent / 100f)) {
        MaterialTheme(scheme) { ProvideTextStyle(TextStyle.Default, content) }
    }
}
