package app.grams.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.grams.R
import app.grams.data.settings.ThemeMode

/**
 * Monochrome palette modelled on HeroUI's neutral scale. "Ink" is the halftone dot colour:
 * black on paper in light mode, white on black in dark mode.
 */
@Immutable
data class GramsPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val surfaceHigh: Color,
    val border: Color,
    val divider: Color,
    val foreground: Color,
    val muted: Color,
    val faint: Color,
    val accent: Color,
    val onAccent: Color,
    val ink: Color,
    val scrim: Color,
    val shadow: Color,
)

val LightPalette = GramsPalette(
    isDark = false,
    background = Color(0xFFF7F7F8),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFF1F1F3),
    surfaceHigh = Color(0xFFE4E4E7),
    border = Color(0xFFE4E4E7),
    divider = Color(0x12000000),
    foreground = Color(0xFF09090B),
    muted = Color(0xFF71717A),
    faint = Color(0xFFA1A1AA),
    accent = Color(0xFF09090B),
    onAccent = Color(0xFFFFFFFF),
    ink = Color(0xFF09090B),
    scrim = Color(0x8C000000),
    shadow = Color(0x24000000),
)

val DarkPalette = GramsPalette(
    isDark = true,
    background = Color(0xFF000000),
    surface = Color(0xFF111113),
    surfaceAlt = Color(0xFF1B1B1E),
    surfaceHigh = Color(0xFF27272A),
    border = Color(0xFF27272A),
    divider = Color(0x17FFFFFF),
    foreground = Color(0xFFFAFAFA),
    muted = Color(0xFFA1A1AA),
    faint = Color(0xFF5B5B63),
    accent = Color(0xFFFAFAFA),
    onAccent = Color(0xFF09090B),
    ink = Color(0xFFFAFAFA),
    scrim = Color(0xB3000000),
    shadow = Color(0x00000000),
)

object GramsFonts {
    val Display = FontFamily(
        Font(
            R.font.archivo,
            weight = FontWeight.Black,
            variationSettings = FontVariation.Settings(FontVariation.weight(900), FontVariation.width(125f)),
        ),
        Font(
            R.font.archivo,
            weight = FontWeight.ExtraBold,
            variationSettings = FontVariation.Settings(FontVariation.weight(800), FontVariation.width(118f)),
        ),
        Font(
            R.font.archivo,
            weight = FontWeight.Bold,
            variationSettings = FontVariation.Settings(FontVariation.weight(700), FontVariation.width(112f)),
        ),
    )

    val Sans = FontFamily(
        Font(R.font.geist, weight = FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
        Font(R.font.geist, weight = FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
        Font(R.font.geist, weight = FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
        Font(R.font.geist, weight = FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
    )

    val Mono = FontFamily(
        Font(R.font.geist_mono, weight = FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
        Font(R.font.geist_mono, weight = FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
        Font(R.font.geist_mono, weight = FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    )
}

private val Tight = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both)

@Immutable
data class GramsType(
    val hero: TextStyle = TextStyle(fontFamily = GramsFonts.Display, fontWeight = FontWeight.Black, fontSize = 44.sp, lineHeight = 44.sp, letterSpacing = (-0.02).em, lineHeightStyle = Tight),
    val display: TextStyle = TextStyle(fontFamily = GramsFonts.Display, fontWeight = FontWeight.Black, fontSize = 32.sp, lineHeight = 34.sp, letterSpacing = (-0.015).em, lineHeightStyle = Tight),
    val headline: TextStyle = TextStyle(fontFamily = GramsFonts.Display, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, lineHeight = 26.sp, letterSpacing = (-0.01).em),
    val title: TextStyle = TextStyle(fontFamily = GramsFonts.Sans, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = (-0.01).em),
    val body: TextStyle = TextStyle(fontFamily = GramsFonts.Sans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp),
    val bodyStrong: TextStyle = TextStyle(fontFamily = GramsFonts.Sans, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 21.sp),
    val small: TextStyle = TextStyle(fontFamily = GramsFonts.Sans, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    val smallStrong: TextStyle = TextStyle(fontFamily = GramsFonts.Sans, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    val button: TextStyle = TextStyle(fontFamily = GramsFonts.Sans, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    val label: TextStyle = TextStyle(fontFamily = GramsFonts.Mono, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.12.em),
    val mono: TextStyle = TextStyle(fontFamily = GramsFonts.Mono, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    val number: TextStyle = TextStyle(fontFamily = GramsFonts.Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, lineHeight = 28.sp, letterSpacing = (-0.01).em),
)

/** HeroUI radii: small 8, medium 12, large 14, plus our extra-large card radius. */
object GramsShapes {
    val small = RoundedCornerShape(8.dp)
    val medium = RoundedCornerShape(12.dp)
    val large = RoundedCornerShape(16.dp)
    val xl = RoundedCornerShape(24.dp)
    val pill = RoundedCornerShape(50)
}

val LocalPalette = staticCompositionLocalOf { LightPalette }
val LocalType = staticCompositionLocalOf { GramsType() }

object Grams {
    val colors: GramsPalette
        @Composable get() = LocalPalette.current
    val type: GramsType
        @Composable get() = LocalType.current
}

@Composable
fun GramsTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val palette = if (dark) DarkPalette else LightPalette
    val scheme = if (dark) {
        darkColorScheme(
            primary = palette.accent, onPrimary = palette.onAccent,
            background = palette.background, onBackground = palette.foreground,
            surface = palette.surface, onSurface = palette.foreground,
            surfaceVariant = palette.surfaceAlt, onSurfaceVariant = palette.muted,
            surfaceContainer = palette.surface, surfaceContainerHigh = palette.surfaceAlt,
            outline = palette.border, outlineVariant = palette.divider,
            secondary = palette.foreground, onSecondary = palette.background,
            error = palette.foreground, onError = palette.background,
        )
    } else {
        lightColorScheme(
            primary = palette.accent, onPrimary = palette.onAccent,
            background = palette.background, onBackground = palette.foreground,
            surface = palette.surface, onSurface = palette.foreground,
            surfaceVariant = palette.surfaceAlt, onSurfaceVariant = palette.muted,
            surfaceContainer = palette.surface, surfaceContainerHigh = palette.surfaceAlt,
            outline = palette.border, outlineVariant = palette.divider,
            secondary = palette.foreground, onSecondary = palette.background,
            error = palette.foreground, onError = palette.background,
        )
    }
    CompositionLocalProvider(LocalPalette provides palette, LocalType provides GramsType()) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
