package ru.maxzet2.client

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import nexo.resources.Res
import nexo.resources.golos
import nexo.resources.manrope
import nexo.resources.plex
import nexo.resources.pt_serif
import org.jetbrains.compose.resources.Font

@Immutable
internal data class NexoPalette(
    val background: Color, val sidebar: Color, val panel: Color, val raised: Color,
    val line: Color, val ink: Color, val muted: Color, val accent: Color, val onAccent: Color,
    val soft: Color, val softLine: Color, val success: Color, val error: Color,
)

private fun paletteOf(
    background: Long, sidebar: Long, panel: Long, raised: Long, line: Long, ink: Long,
    muted: Long, accent: Long, onAccent: Long, soft: Long, softLine: Long, success: Long, error: Long,
) = NexoPalette(Color(background), Color(sidebar), Color(panel), Color(raised), Color(line), Color(ink),
    Color(muted), Color(accent), Color(onAccent), Color(soft), Color(softLine), Color(success), Color(error))

internal val ThemeKit.palette: NexoPalette get() = when (this) {
    ThemeKit.Lavender -> paletteOf(0xFF14141B, 0xFF1A1A23, 0xFF1E1E29, 0xFF282837, 0xFF373748,
        0xFFF6F4FC, 0xFFAEADC2, 0xFFD4C5FF, 0xFF23183D, 0xFF322744, 0xFF5A4878, 0xFFA8E8CF, 0xFFFFB4BE)
    ThemeKit.Ocean -> paletteOf(0xFF0E191E, 0xFF14232B, 0xFF182B34, 0xFF213742, 0xFF304853,
        0xFFEFF8FA, 0xFFA9C0CA, 0xFF82E4D0, 0xFF073D36, 0xFF1D3D40, 0xFF356C69, 0xFFA5EAC2, 0xFFFFB4BA)
    ThemeKit.Amber -> paletteOf(0xFF1B1514, 0xFF241C19, 0xFF2A211E, 0xFF372923, 0xFF493A32,
        0xFFFFF5EB, 0xFFDBC0AB, 0xFFF9C477, 0xFF462906, 0xFF423022, 0xFF73543A, 0xFFB9E4BC, 0xFFFFB0AC)
    ThemeKit.Porcelain -> paletteOf(0xFFF6F7FE, 0xFFEBEDF9, 0xFFFFFFFF, 0xFFEEF0FB, 0xFFD8DCEE,
        0xFF212341, 0xFF555C77, 0xFF5144A7, 0xFFFFFFFF, 0xFFE5E3FF, 0xFFC4BEF1, 0xFF1B6E52, 0xFFA12943)
    ThemeKit.Sage -> paletteOf(0xFFF5F8F1, 0xFFE5EDE2, 0xFFFEFFF9, 0xFFEAF1E7, 0xFFCADACD,
        0xFF1B332C, 0xFF486258, 0xFF246B57, 0xFFFFFFFF, 0xFFDCEEE1, 0xFFAFCFB9, 0xFF1E674A, 0xFF9A3145)
    ThemeKit.Peach -> paletteOf(0xFFFFF6ED, 0xFFF8E8DA, 0xFFFFFCF6, 0xFFF9EBE1, 0xFFE7D2C4,
        0xFF3B2A25, 0xFF705449, 0xFFA04636, 0xFFFFFFFF, 0xFFF8DFD2, 0xFFE6B7A7, 0xFF366942, 0xFF9B3044)
}

internal fun ThemeKit.name(english: Boolean): String = when (this) {
    ThemeKit.Lavender -> if (english) "Lavender" else "Лаванда"
    ThemeKit.Ocean -> if (english) "North" else "Север"
    ThemeKit.Amber -> if (english) "Amber" else "Янтарь"
    ThemeKit.Porcelain -> if (english) "Porcelain" else "Фарфор"
    ThemeKit.Sage -> if (english) "Sage" else "Шалфей"
    ThemeKit.Peach -> if (english) "Peach" else "Персик"
}

internal fun AppLanguage.isEnglish(systemLanguage: String) =
    this == AppLanguage.English || this == AppLanguage.System && systemLanguage != "ru"

internal val LocalPalette = staticCompositionLocalOf { ThemeKit.Lavender.palette }
internal val LocalEnglish = staticCompositionLocalOf { false }

@Composable
internal fun tr(ru: String, en: String): String = if (LocalEnglish.current) en else ru

@Composable
internal fun ReadingFont.family(): FontFamily = when (this) {
    ReadingFont.Manrope -> FontFamily(Font(Res.font.manrope))
    ReadingFont.Golos -> FontFamily(Font(Res.font.golos))
    ReadingFont.Plex -> FontFamily(Font(Res.font.plex))
    ReadingFont.Serif -> FontFamily(Font(Res.font.pt_serif))
    ReadingFont.System -> FontFamily.Default
}

@Composable
internal fun ClientPreferences.readingStyle(): TextStyle = MaterialTheme.typography.bodyLarge.copy(
    fontFamily = readingFont.family(),
    fontSize = readingSize.sp,
    lineHeight = (readingSize * when (lineSpacing) {
        Spacing.Compact -> 1.36f
        Spacing.Normal -> 1.55f
        Spacing.Relaxed -> 1.8f
    }).sp,
)

@Composable
internal fun fieldColors(focusOutline: Boolean) = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = if (focusOutline) LocalPalette.current.accent else LocalPalette.current.line,
    unfocusedBorderColor = LocalPalette.current.line,
)

@Composable
internal fun NexoTheme(prefs: ClientPreferences, content: @Composable () -> Unit) {
    val kit = prefs.kit(isSystemInDarkTheme())
    val base = kit.palette
    val p = if (prefs.highContrast) base.copy(muted = base.ink, line = base.muted, softLine = base.accent) else base
    val scheme = (if (kit.dark) darkColorScheme() else lightColorScheme()).copy(
        primary = p.accent, onPrimary = p.onAccent, primaryContainer = p.soft, onPrimaryContainer = p.ink,
        secondary = p.accent, onSecondary = p.onAccent, secondaryContainer = p.soft, onSecondaryContainer = p.ink,
        tertiary = p.success, background = p.background, onBackground = p.ink, surface = p.background,
        onSurface = p.ink, surfaceVariant = p.raised, onSurfaceVariant = p.muted,
        surfaceContainer = p.panel, surfaceContainerHigh = p.raised, surfaceContainerHighest = p.raised,
        outline = p.line, outlineVariant = p.line, error = p.error,
        inverseSurface = p.ink, inverseOnSurface = p.background,
    )
    val english = prefs.language.isEnglish(Locale.current.language)
    val d = LocalDensity.current
    val font = ReadingFont.Manrope.family()
    val baseTypes = Typography()
    val type = Typography(
        headlineLarge = baseTypes.headlineLarge.copy(fontFamily = font),
        headlineMedium = baseTypes.headlineMedium.copy(fontFamily = font),
        headlineSmall = baseTypes.headlineSmall.copy(fontFamily = font),
        titleLarge = baseTypes.titleLarge.copy(fontFamily = font),
        titleMedium = baseTypes.titleMedium.copy(fontFamily = font),
        titleSmall = baseTypes.titleSmall.copy(fontFamily = font),
        bodyLarge = baseTypes.bodyLarge.copy(fontFamily = font),
        bodyMedium = baseTypes.bodyMedium.copy(fontFamily = font),
        bodySmall = baseTypes.bodySmall.copy(fontFamily = font),
        labelLarge = baseTypes.labelLarge.copy(fontFamily = font),
        labelMedium = baseTypes.labelMedium.copy(fontFamily = font),
        labelSmall = baseTypes.labelSmall.copy(fontFamily = font),
    )
    CompositionLocalProvider(
        LocalPalette provides p, LocalEnglish provides english,
        LocalDensity provides if (prefs.systemTextScale) d else Density(d.density, 1f),
    ) {
        MaterialTheme(colorScheme = scheme, typography = type, content = content)
    }
}
