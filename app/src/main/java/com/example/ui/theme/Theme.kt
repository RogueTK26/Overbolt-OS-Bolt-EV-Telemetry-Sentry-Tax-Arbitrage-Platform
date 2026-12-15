package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

/**
 * =========================================================================================
 * OVERBOLT OS — MATERIAL 3 AUTOMOTIVE DARK THEME
 * =========================================================================================
 *
 * BEGINNER NOTE:
 * OverBolt OS intentionally locks into a high-contrast Automotive Cockpit Dark theme
 * (similar to modern EV infotainment systems) so your OnePlus 13 and 10.2" Bolt dash
 * never blind you during night drives or morning frost commutes.
 */

private val OverBoltDarkColorScheme = darkColorScheme(
    primary = BoltElectricCyan,
    onPrimary = CarbonObsidian,
    primaryContainer = BoltCyanContainer,
    onPrimaryContainer = BoltElectricCyan,
    secondary = RegenEmerald,
    onSecondary = CarbonObsidian,
    secondaryContainer = RegenEmeraldDark,
    onSecondaryContainer = RegenEmerald,
    tertiary = ArbitrageGold,
    onTertiary = CarbonObsidian,
    tertiaryContainer = ArbitrageGoldDark,
    onTertiaryContainer = ArbitrageGold,
    error = FaultCrimson,
    onError = CarbonObsidian,
    errorContainer = FaultCrimsonDark,
    onErrorContainer = FaultCrimson,
    background = CarbonObsidian,
    onBackground = CockpitTextPrimary,
    surface = SlateCockpit,
    onSurface = CockpitTextPrimary,
    surfaceVariant = ElevatedGunmetal,
    onSurfaceVariant = CockpitTextSecondary,
    outline = HairlineSlateBorder,
    outlineVariant = SurfaceHighlight
)

val OverBoltShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun OverBoltTheme(
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
                WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = false
            }
        }
    }

    MaterialTheme(
        colorScheme = OverBoltDarkColorScheme,
        typography = Typography,
        shapes = OverBoltShapes,
        content = content
    )
}

/** Backwards-compatible alias in case any template test references MyApplicationTheme. */
@Composable
fun MyApplicationTheme(content: @Composable () -> Unit) = OverBoltTheme(content)
