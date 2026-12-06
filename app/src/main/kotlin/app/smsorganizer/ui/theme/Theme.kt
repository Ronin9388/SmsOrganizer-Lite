package app.smsorganizer.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import app.smsorganizer.domain.ColorMath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import app.smsorganizer.data.AppSettings
import app.smsorganizer.data.ThemeMode

data class PersianColor(val name: String, val color: Color)

/** The only colors the slider / theme creator can pick: the Persian range. */
val PersianPalette = listOf(
    PersianColor("Persian red", Color(0xFFCC3333)),
    PersianColor("Persian orange", Color(0xFFD99058)),
    PersianColor("Persian green", Color(0xFF00A693)),
    PersianColor("Persian blue", Color(0xFF1C39BB)),
    PersianColor("Persian indigo", Color(0xFF32127A)),
    PersianColor("Persian plum", Color(0xFF701C1C)),
    PersianColor("Persian rose", Color(0xFFFE28A2)),
    PersianColor("Persian pink", Color(0xFFF77FBE)),
)

/** A colour from a hue slider (0..360). */
fun hueColor(hue: Float, sat: Float, value: Float): Color = ColorMath.hsv(hue, sat, value).let { Color(it[0], it[1], it[2]) }

/** How strong shadows are (0 = flat, 0.5 = normal, 1 = deep). Read with [shadowDp]. */
val LocalShadow = compositionLocalOf { 0.5f }

/** Scales a design shadow by the user's slider: 0 -> none, 0.5 -> [base], 1 -> double. */
@Composable
fun shadowDp(base: Dp): Dp = base * (LocalShadow.current * 2f)

fun persian(i: Int) = PersianPalette[i.coerceIn(0, PersianPalette.lastIndex)].color

/** Resolves (primary, accent) from either the quick slider or the active user-made theme. */
fun seedColors(s: AppSettings): Pair<Color, Color> {
    if (s.accentHue >= 0f) { val c = hueColor(s.accentHue, 0.72f, 0.80f); return c to c }
    val t = s.customThemes.getOrNull(s.activeCustomTheme)
    return if (t != null) persian(t.primaryIdx) to persian(t.accentIdx) else persian(s.persianIdx).let { it to it }
}

fun buildScheme(primary: Color, accent: Color, dark: Boolean, bgHue: Float = -1f, bgTint: Float = 0.5f): ColorScheme {
    var bg = if (dark) Color(0xFF141218) else Color(0xFFFEF7FF)
    var card = if (dark) Color(0xFF211F26) else Color(0xFFF3EDF7)
    if (bgHue >= 0f) {
        // The slider picks the colour of the background; a light tint in light mode, a deep one in dark mode.
        val t = bgTint.coerceIn(0f, 1f)
        bg = if (dark) hueColor(bgHue, 0.55f * t + 0.1f, 0.10f + 0.10f * t) else hueColor(bgHue, 0.06f + 0.30f * t, 1f)
        card = if (dark) lerp(bg, Color.White, 0.07f) else lerp(bg, Color.White, 0.55f)
    }
    val text = if (dark) Color(0xFFF2F2F2) else Color(0xFF1C1B1F)
    val sub = if (dark) Color(0xFFA4A4AC) else Color(0xFF6B6B72)
    val p = if (dark) lerp(primary, Color.White, 0.4f) else primary
    val a = if (dark) lerp(accent, Color.White, 0.4f) else accent
    fun on(c: Color) = if (c.luminance() > 0.45f) Color(0xFF1A1A1A) else Color.White
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = p, onPrimary = on(p),
        primaryContainer = lerp(bg, p, if (dark) 0.28f else 0.16f), onPrimaryContainer = text,
        secondary = a, onSecondary = on(a), secondaryContainer = lerp(bg, a, if (dark) 0.28f else 0.16f), onSecondaryContainer = text,
        background = bg, onBackground = text, surface = bg, onSurface = text, onSurfaceVariant = sub,
        surfaceVariant = card, surfaceContainer = card, surfaceContainerHigh = card, surfaceContainerHighest = card,
        outlineVariant = if (dark) Color(0x1AFFFFFF) else Color(0x14000000),
    )
}

@Composable
fun OrganizerTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val dark = when (settings.themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.AUTO -> isSystemInDarkTheme()
    }
    val (p, a) = seedColors(settings)
    val r = 16.dp
    val d = LocalDensity.current
    // "Text size" in Settings multiplies the system font scale, so it respects both.
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * settings.fontScale.coerceIn(0.7f, 1.6f)), LocalShadow provides settings.shadow.coerceIn(0f, 1f)) {
        MaterialTheme(
            colorScheme = buildScheme(p, a, dark, settings.bgHue, settings.bgTint),
            shapes = Shapes(small = RoundedCornerShape(r / 2), medium = RoundedCornerShape(r), large = RoundedCornerShape(r + 4.dp)),
            content = content,
        )
    }
}
