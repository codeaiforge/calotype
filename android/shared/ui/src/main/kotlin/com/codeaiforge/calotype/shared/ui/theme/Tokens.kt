// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/*
 * Design tokens from the Figma file "Calotype — App UI" (ADR-0014, docs/ui-design.md).
 * Each token carries its Figma variable name, so it can be traced both ways.
 * Change a value in Figma first, then here.
 */

/** Figma `color/…` variables. */
object CalotypeColor {
    /** color/bg/canvas */
    val BgCanvas = Color(0xFF0B0B0C)

    /** color/surface/1 */
    val Surface1 = Color(0xFF151518)

    /** color/surface/2 */
    val Surface2 = Color(0xFF1A1A1D)

    /** color/surface/3 */
    val Surface3 = Color(0xFF1C1C21)

    /** color/surface/4 */
    val Surface4 = Color(0xFF1F1F23)

    /** color/surface/5: dividers inside cards */
    val Surface5 = Color(0xFF232328)

    /** color/surface/6 */
    val Surface6 = Color(0xFF26262B)

    /** color/text/primary */
    val TextPrimary = Color(0xFFF2F2F2)

    /** color/text/secondary */
    val TextSecondary = Color(0xFFA1A1AA)

    /** color/text/body: longer paragraphs */
    val TextBody = Color(0xFFC9C9CF)

    /** color/text/tertiary */
    val TextTertiary = Color(0xFF8A8A93)

    /** color/border/default */
    val BorderDefault = Color(0xFF2A2A30)

    /** color/border/muted */
    val BorderMuted = Color(0xFF2E2E34)

    /** color/border/strong */
    val BorderStrong = Color(0xFF3A3A42)

    /** color/accent/default: used only for what is active. */
    val AccentDefault = Color(0xFFFFB020)

    /** color/accent/subtle: amber-tinted cards (re-develop banner, Working status). */
    val AccentSubtle = Color(0xFF2A2410)

    /** color/accent/tint-12 */
    val AccentTint12 = Color(0x1FFFB020)

    /** color/text/disabled */
    val TextDisabled = Color(0xFF52525B)

    /** color/paper: the "What leaves your phone" receipt */
    val Paper = Color(0xFFF2EFE6)

    /** color/status/danger: the confirm button of destructive dialogs */
    val StatusDanger = Color(0xFFDC2626)

    /** `color/status/danger-text`: destructive labels on dark (Delete). */
    val DangerText = Color(0xFFFCA5A5)

    /** color/white */
    val White = Color(0xFFFFFFFF)

    /** color/black: Assist's background */
    val Black = Color(0xFF000000)

    /** color/neutral/600: labels on Assist's white cards */
    val Neutral600 = Color(0xFF4A4A4A)

    /** color/status/positive */
    val StatusPositive = Color(0xFF4ADE80)

    /** color/status/positive-16: areas already covered (calibration). */
    val StatusPositive16 = Color(0x294ADE80)

    /** Content Credentials card (Figma node 8:207; raw values, no variable yet): fill, border, title, body. */
    val PositiveSurface = Color(0xFF0F1A12)
    val PositiveBorder = Color(0xFF1F4D2C)
    val PositiveText = Color(0xFFBBF7D0)
    val PositiveBody = Color(0xFFC9E9D2)

    /** color/scrim/60 */
    val Scrim60 = Color(0x990B0B0C)

    /** color/scrim/75 */
    val Scrim75 = Color(0xBF0B0B0C)

    /** color/scrim/80 */
    val Scrim80 = Color(0xCC0B0B0C)

    /** color/scrim/85 */
    val Scrim85 = Color(0xD90B0B0C)

    /** color/status/warning */
    val StatusWarning = Color(0xFFFDBA74)

    /** color/status/warning-subtle */
    val StatusWarningSubtle = Color(0xFFFFE4CC)

    /** "Frames could not be combined" banner (Figma node 39:556; raw values): fill, border, body. */
    val WarningSurface = Color(0xFF3A1D0A)
    val WarningBorder = Color(0xFF8A4A12)
    val WarningBody = Color(0xFFF5CBA7)

    /** color/white/20 */
    val White20 = Color(0x33FFFFFF)

    /** color/white/25 */
    val White25 = Color(0x40FFFFFF)
}

/** Figma `radius/…` variables. */
object CalotypeRadius {
    /** radius/2 */
    val R2 = 2.dp

    /** radius/6 */
    val R6 = 6.dp

    /** radius/8 */
    val R8 = 8.dp

    /** radius/12 */
    val R12 = 12.dp

    /** radius/14 */
    val R14 = 14.dp

    /** radius/16 */
    val R16 = 16.dp

    /** radius/22 */
    val R22 = 22.dp

    /** radius/24 */
    val R24 = 24.dp

    /** radius/28 */
    val R28 = 28.dp

    /** radius/40: screen corners */
    val R40 = 40.dp
}

/** Smallest touch target for any control (docs/architecture/fsd-guide.md rule 7). */
val MinTouchTarget = 48.dp
