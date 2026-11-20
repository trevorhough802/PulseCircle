package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.local.ThemeMode

private val PulseDarkColorScheme = darkColorScheme(
    primary = CyanPulse,
    onPrimary = ObsidianMidnight,
    primaryContainer = Color(0xFF123842),
    onPrimaryContainer = Color(0xFF99F6E4),
    secondary = SapphireGlow,
    onSecondary = ObsidianMidnight,
    secondaryContainer = Color(0xFF122C47),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = VioletOrbit,
    onTertiary = ObsidianMidnight,
    background = ObsidianMidnight,
    onBackground = TextDarkPrimary,
    surface = DeepSlate,
    onSurface = TextDarkPrimary,
    surfaceVariant = ElevatedSlate,
    onSurfaceVariant = TextDarkSecondary,
    outline = GlassDarkBorderSubtle,
    error = CoralAlert,
    onError = ObsidianMidnight
)

private val PulseLightColorScheme = lightColorScheme(
    primary = CyanPulseDeep,
    onPrimary = IceSurface,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF042F2E),
    secondary = SapphireDeep,
    onSecondary = IceSurface,
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF082F49),
    tertiary = Color(0xFF6D28D9),
    onTertiary = IceSurface,
    background = FrostPearl,
    onBackground = TextLightPrimary,
    surface = IceSurface,
    onSurface = TextLightPrimary,
    surfaceVariant = SoftIceContainer,
    onSurfaceVariant = TextLightSecondary,
    outline = Color(0x330F172A),
    error = Color(0xFFE11D48),
    onError = IceSurface
)

data class LiquidGlassPalette(
    val isDark: Boolean,
    val fillTop: Color,
    val fillBottom: Color,
    val borderHighlight: Color,
    val borderSubtle: Color,
    val liveGreen: Color,
    val offlineAmber: Color,
    val urgentCoral: Color
)

val LocalLiquidGlass = staticCompositionLocalOf {
    LiquidGlassPalette(
        isDark = true,
        fillTop = GlassDarkFillTop,
        fillBottom = GlassDarkFillBottom,
        borderHighlight = GlassDarkBorderHighlight,
        borderSubtle = GlassDarkBorderSubtle,
        liveGreen = EmeraldLive,
        offlineAmber = AmberOffline,
        urgentCoral = CoralAlert
    )
}

private val PulseShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp)
)

@Composable
fun PulseCircleTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = if (useDark) PulseDarkColorScheme else PulseLightColorScheme
    val glassPalette = if (useDark) {
        LiquidGlassPalette(
            isDark = true,
            fillTop = GlassDarkFillTop,
            fillBottom = GlassDarkFillBottom,
            borderHighlight = GlassDarkBorderHighlight,
            borderSubtle = GlassDarkBorderSubtle,
            liveGreen = EmeraldLive,
            offlineAmber = AmberOffline,
            urgentCoral = CoralAlert
        )
    } else {
        LiquidGlassPalette(
            isDark = false,
            fillTop = GlassLightFillTop,
            fillBottom = GlassLightFillBottom,
            borderHighlight = GlassLightBorderHighlight,
            borderSubtle = GlassLightBorderSubtle,
            liveGreen = Color(0xFF059669),
            offlineAmber = Color(0xFFD97706),
            urgentCoral = Color(0xFFE11D48)
        )
    }

    CompositionLocalProvider(LocalLiquidGlass provides glassPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = PulseShapes,
            content = content
        )
    }
}
