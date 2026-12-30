package com.chipmullins.tablewhere.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chipmullins.tablewhere.R

/**
 * Tablewhere's colors and type, ported from Shared/UI/Theme.swift (1.2 sleek).
 * Every color has a light and a dark value; dark mode follows Settings → Appearance.
 */
@Immutable
data class Palette(
    val night: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val hairline: Color,
    val text: Color,
    val muted: Color,
    val accentText: Color,
    val brandOrange: Color,
    val accentSoft: Color,
    val track: Color,
    val trackFill: Color,
    val open: Color,
    val danger: Color,
    val ink: Color,
    val segmentTrack: Color,
    val segmentThumb: Color,
    val floating: Color,
    val isDark: Boolean,
) {
    val saffron: Color get() = Saffron
    val onSaffron: Color get() = OnSaffron
    val onInk: Color get() = Color.White
    val onInkMuted: Color get() = Color(0xFFB9BCC4)

    /** The screen's primary button: ink in light mode, saffron in dark (ink would vanish). */
    val primaryFill: Color get() = if (isDark) Saffron else ink
    val onPrimary: Color get() = if (isDark) OnSaffron else Color.White
}

val Saffron = Color(0xFFFFB23F)
val OnSaffron = Color(0xFF1B1306)

val LightPalette = Palette(
    night = Color(0xFFF7F4EE), surface = Color(0xFFFFFFFF), surfaceHigh = Color(0xFFEFEDE8),
    hairline = Color(0xFFECE7DE), text = Color(0xFF15171A), muted = Color(0xFF5C5F66),
    accentText = Color(0xFF9A5B00), brandOrange = Color(0xFFEE8400), accentSoft = Color(0xFFFFF1D9),
    track = Color(0xFFE4E2DC), trackFill = Color(0xFFA9A6AE), open = Color(0xFF1E7A4D), danger = Color(0xFFB3261E),
    ink = Color(0xFF15171A), segmentTrack = Color(0xFFF0ECE4), segmentThumb = Color(0xFFFFFFFF),
    floating = Color(0xFFFFFFFF), isDark = false,
)

val DarkPalette = Palette(
    night = Color(0xFF0B0B0F), surface = Color(0xFF16161D), surfaceHigh = Color(0xFF1F1F29),
    hairline = Color(0x12FFFFFF), text = Color(0xFFF5F3EE), muted = Color(0xFFA19FAA),
    accentText = Color(0xFFFFB23F), brandOrange = Color(0xFFFFB23F), accentSoft = Color(0xFF1F1A10),
    track = Color(0xFF23232E), trackFill = Color(0xFF5C5A66), open = Color(0xFF5ED39A), danger = Color(0xFFFF8A7A),
    ink = Color(0xFF1F1F29), segmentTrack = Color(0xFF1F1F29), segmentThumb = Color(0xFF2C2C38),
    floating = Color(0xFF1F1F29), isDark = true,
)

/** Corner radii: one family across the app. */
object Radius {
    val small = 14.dp
    val button = 18.dp
    val card = 22.dp
    val hero = 28.dp
    val sheet = 32.dp
}

/** Room kept clear at the bottom of each tab for the floating tab bar. */
val TabBarClearance = 78.dp

val Outfit = FontFamily(
    Font(R.font.outfit_semibold, FontWeight.SemiBold),
    Font(R.font.outfit_bold, FontWeight.Bold),
    Font(R.font.outfit_extrabold, FontWeight.ExtraBold),
)

val DMSans = FontFamily(
    Font(R.font.dmsans_regular, FontWeight.Normal),
    Font(R.font.dmsans_medium, FontWeight.Medium),
    Font(R.font.dmsans_semibold, FontWeight.SemiBold),
    Font(R.font.dmsans_bold, FontWeight.Bold),
)

/** Theme.display: Outfit ExtraBold for big titles (26+), Bold for smaller ones. */
fun display(size: Int, tracking: TextUnit = TextUnit.Unspecified): TextStyle = TextStyle(
    fontFamily = Outfit,
    fontWeight = if (size >= 26) FontWeight.ExtraBold else FontWeight.Bold,
    fontSize = size.sp,
    letterSpacing = tracking,
)

/** Theme.body: DM Sans. */
fun body(size: Int, weight: FontWeight = FontWeight.Normal): TextStyle =
    TextStyle(fontFamily = DMSans, fontWeight = weight, fontSize = size.sp)

/** Codes like "K7Q·4MZ". */
fun code(size: Int): TextStyle = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.Bold, fontSize = size.sp)

val LocalPalette = staticCompositionLocalOf { LightPalette }

/** Shorthand used everywhere: `T.text`, `T.saffron`. */
val T: Palette @Composable get() = LocalPalette.current

enum class Appearance(val id: String, val title: String) {
    SYSTEM("system", "System"), LIGHT("light", "Light"), DARK("dark", "Dark");
    companion object { fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: SYSTEM }
}

@Composable
fun TablewhereTheme(appearance: Appearance = Appearance.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (appearance) {
        Appearance.SYSTEM -> isSystemInDarkTheme()
        Appearance.LIGHT -> false
        Appearance.DARK -> true
    }
    val palette = if (dark) DarkPalette else LightPalette
    // Every role is set: anything left out falls back to Material's own lavender
    // (menus, the date and time pickers, switches).
    val menu = if (dark) palette.surfaceHigh else palette.surface
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = palette.primaryFill, onPrimary = palette.onPrimary,
        primaryContainer = palette.accentSoft, onPrimaryContainer = palette.accentText,
        inversePrimary = Saffron,
        secondary = Saffron, onSecondary = OnSaffron,
        secondaryContainer = palette.accentSoft, onSecondaryContainer = palette.accentText,
        tertiary = palette.accentText, onTertiary = palette.surface,
        tertiaryContainer = palette.accentSoft, onTertiaryContainer = palette.accentText,
        background = palette.night, onBackground = palette.text,
        surface = palette.surface, onSurface = palette.text,
        surfaceVariant = palette.surfaceHigh, onSurfaceVariant = palette.muted,
        surfaceTint = palette.surface,
        inverseSurface = palette.ink, inverseOnSurface = Color.White,
        error = palette.danger, onError = palette.surface,
        errorContainer = palette.surfaceHigh, onErrorContainer = palette.danger,
        outline = palette.hairline, outlineVariant = palette.hairline,
        surfaceBright = palette.surface, surfaceDim = palette.surfaceHigh,
        surfaceContainerLowest = palette.surface, surfaceContainerLow = palette.surface,
        surfaceContainer = menu, surfaceContainerHigh = palette.surface, surfaceContainerHighest = palette.surfaceHigh,
    )
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, shapes = Shapes(extraSmall = RoundedCornerShape(Radius.small)), typography = MaterialTheme.typography.copy(
            bodyLarge = body(16), bodyMedium = body(14), bodySmall = body(12),
            titleLarge = display(22), titleMedium = body(16, FontWeight.Bold), labelLarge = body(14, FontWeight.SemiBold),
            // Dialog titles, and the date and time pickers' big numbers.
            headlineSmall = display(22), headlineLarge = display(30), displayLarge = display(48), displayMedium = display(44),
            labelMedium = body(12, FontWeight.SemiBold), labelSmall = body(11, FontWeight.SemiBold), titleSmall = body(14, FontWeight.SemiBold),
        ), content = content)
    }
}

/** Tile colors, from a stable hash of the name (same hash as iOS, so tiles match). */
fun tileColors(name: String, dark: Boolean): Pair<Color, Color> {
    val palette = listOf(
        longArrayOf(0x3A2914, 0xFFB23F, 0xFCE9D2, 0x8A4A0B), longArrayOf(0x3A1A1A, 0xFF8A7A, 0xFBE1DE, 0x9A2B1E),
        longArrayOf(0x3A1620, 0xFF7A93, 0xFADDE5, 0x93203F), longArrayOf(0x1D2A1A, 0x9BE08A, 0xDDEFD8, 0x2F6A22),
        longArrayOf(0x332A10, 0xFFD25E, 0xF7ECC2, 0x6E5508), longArrayOf(0x2A2233, 0xD7B8FF, 0xECE3F7, 0x5B3A8C),
        longArrayOf(0x1B2433, 0x8FB4FF, 0xDCE8F7, 0x1F4E8C),
    )
    val p = palette[nameHash(name) % palette.size]
    fun c(v: Long) = Color(0xFF000000 or v)
    return if (dark) c(p[0]) to c(p[1]) else c(p[2]) to c(p[3])
}

/** iOS: unicodeScalars.reduce(0) { ($0 &* 31 &+ value) & 0x7fffffff }. */
fun nameHash(name: String): Int {
    var h = 0L
    var i = 0
    while (i < name.length) {
        val cp = name.codePointAt(i)
        h = (h * 31 + cp) and 0x7fffffff
        i += Character.charCount(cp)
    }
    return h.toInt()
}
