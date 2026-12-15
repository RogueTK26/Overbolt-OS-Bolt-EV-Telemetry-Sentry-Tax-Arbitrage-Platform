package com.example.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * =========================================================================================
 * OVERBOLT OS — PRECISION AUTOMOTIVE COCKPIT COLOR PALETTE
 * =========================================================================================
 *
 * BEGINNER NOTE:
 * In Jetpack Compose, colors are stored as 32-bit hex values: 0xAARRGGBB
 * (AA = Alpha/Opacity FF means 100% solid, RR = Red, GG = Green, BB = Blue).
 * Keeping all colors centralized here makes it easy to stay consistent across every screen
 * and avoids hardcoding hex strings inside UI widgets.
 */

// Deep Carbon & Gunmetal Cockpit Surfaces (Easy on the eyes inside a dark car cabin at night)
val CarbonObsidian       = Color(0xFF0B0F14) // Main background matching launcher icon & hero HUD
val SlateCockpit         = Color(0xFF121821) // Primary card surface
val ElevatedGunmetal     = Color(0xFF19222F) // Elevated widget / modal surface
val SurfaceHighlight     = Color(0xFF222E3F) // Chips, input backgrounds, pill tracks
val HairlineSlateBorder  = Color(0xFF2B394D) // Crisp 1.dp technical divider lines

// Signature OverBolt EV Telemetry Accents
val BoltElectricCyan     = Color(0xFF00E5FF) // Primary brand accent: HV battery, telemetry, active nav
val BoltCyanContainer    = Color(0xFF00363D) // Soft dark cyan pill container
val RegenEmerald         = Color(0xFF00E676) // Regenerative braking, coasting sweet-spot, free work charge
val RegenEmeraldDark     = Color(0xFF003B1F) // Dark green badge container
val ArbitrageGold        = Color(0xFFFFD54F) // IRS $0.725/mi tax deduction & net EV arbitrage profit
val ArbitrageGoldDark    = Color(0xFF3D3100) // Dark gold badge container
val ThermalAmber         = Color(0xFFFF9100) // Cabin heater parasitic draw, 55% DCFC step-down, frost alert
val FaultCrimson         = Color(0xFFFF5252) // Hard braking >0.6G, >40mV cell delta, 12V low warning
val FaultCrimsonDark     = Color(0xFF421010) // Critical alert background
val FrostIceBlue         = Color(0xFF64B5F6) // Windshield frost & dew-point predictor accent

// High-Contrast Automotive Typography Colors (Readable at a glance on 10.2" dash or phone mount)
val CockpitTextPrimary   = Color(0xFFF0F5FA) // Crisp off-white primary text
val CockpitTextSecondary = Color(0xFF9EB0C4) // Cool steel muted labels
val CockpitTextDim       = Color(0xFF6B7D92) // Subtle metadata / timestamps
