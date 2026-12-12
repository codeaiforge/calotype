// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.codeaiforge.calotype.shared.ui.R

// Bundled fonts (SIL OFL 1.1, see FONTS-OFL.txt): no network font loading. One static file per
// weight, cut from the variable fonts with fontTools (Inter at opsz 14): some phones (seen on the
// Redmi Note 14 5G, HyperOS) stop applying variable-font weight settings, and every weight then
// draws as the font's default.

/** Inter: body text. */
val Inter =
    FontFamily(
        Font(R.font.inter_regular, FontWeight.Normal),
        Font(R.font.inter_medium, FontWeight.Medium),
        Font(R.font.inter_semibold, FontWeight.SemiBold)
    )

/** Space Grotesk: every exposure reading. */
val SpaceGrotesk =
    FontFamily(
        Font(R.font.space_grotesk_regular, FontWeight.Normal),
        Font(R.font.space_grotesk_bold, FontWeight.Bold)
    )

private fun style(family: FontFamily, size: Int, weight: FontWeight) =
    TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = size.sp, fontWeight = weight)

/** Figma text styles `Text/…` (Inter) and `Readout/…` (Space Grotesk); line height 100 %. */
object CalotypeType {
    /** Text/11 Regular */
    val Text11Regular = style(Inter, 11, FontWeight.Normal)

    /** Text/11 Semibold */
    val Text11Semibold = style(Inter, 11, FontWeight.SemiBold)

    /** Text/12 Regular */
    val Text12Regular = style(Inter, 12, FontWeight.Normal)

    /** Text/12 Semibold */
    val Text12Semibold = style(Inter, 12, FontWeight.SemiBold)

    /** Text/12 Medium */
    val Text12Medium = style(Inter, 12, FontWeight.Medium)

    /** Text/13 Regular */
    val Text13Regular = style(Inter, 13, FontWeight.Normal)

    /** Inter 13 Medium: no Figma text style yet (used by the Front camera label, node 21:253). */
    val Text13Medium = style(Inter, 13, FontWeight.Medium)

    /** Text/13 Semibold */
    val Text13Semibold = style(Inter, 13, FontWeight.SemiBold)

    /** Text/14 Regular */
    val Text14Regular = style(Inter, 14, FontWeight.Normal)

    /** Text/14 Medium */
    val Text14Medium = style(Inter, 14, FontWeight.Medium)

    /** Text/14 Semibold */
    val Text14Semibold = style(Inter, 14, FontWeight.SemiBold)

    /** Text/15 Semibold */
    val Text15Semibold = style(Inter, 15, FontWeight.SemiBold)

    /** Text/20 Semibold */
    val Text20Semibold = style(Inter, 20, FontWeight.SemiBold)

    /** Text/16 Semibold: large buttons */
    val Text16Semibold = style(Inter, 16, FontWeight.SemiBold)

    /** Text/15 Regular, 1.5 line height: paragraphs */
    val Text15Body = style(Inter, 15, FontWeight.Normal).copy(lineHeight = 22.5.sp)

    /** Text/18 Semibold */
    val Text18Semibold = style(Inter, 18, FontWeight.SemiBold)

    /** Assist (screens 5, 15): large, high-contrast text. Text/14 Bold: card labels ("SURE"). */
    val Text14Bold = style(Inter, 14, FontWeight.Bold)

    /** Text/17 Semibold: Assist buttons */
    val Text17Semibold = style(Inter, 17, FontWeight.SemiBold)

    /** Text/17 Bold: Assist's primary buttons */
    val Text17Bold = style(Inter, 17, FontWeight.Bold)

    /** Text/17 Regular, 22.95 line height: Assist's detail lines */
    val Text17Body = style(Inter, 17, FontWeight.Normal).copy(lineHeight = 22.95.sp)

    /** Text/20 Bold: Assist's title */
    val Text20Bold = style(Inter, 20, FontWeight.Bold)

    /** Text/20 Bold, 26 line height: Assist's sure description */
    val Text20BoldBody = style(Inter, 20, FontWeight.Bold).copy(lineHeight = 26.sp)

    /** Text/26 Bold, 31.2 line height: Assist's spoken guidance */
    val Text26Bold = style(Inter, 26, FontWeight.Bold).copy(lineHeight = 31.2.sp)

    /** Space Grotesk 10 Regular: no Figma text style yet (Lens switcher focal lengths, node 2:84). */
    val Readout10Regular = style(SpaceGrotesk, 10, FontWeight.Normal)

    /** Readout/11 Semibold (Figma style uses Space Grotesk Bold 700) */
    val Readout11Semibold = style(SpaceGrotesk, 11, FontWeight.Bold)

    /** Readout/11 Regular (zoom ruler labels, Figma screen 31) */
    val Readout11Regular = style(SpaceGrotesk, 11, FontWeight.Normal)

    /** Readout/12 Semibold (Figma style uses Space Grotesk Bold 700) */
    val Readout12Semibold = style(SpaceGrotesk, 12, FontWeight.Bold)

    /** Readout/12 Regular */
    val Readout12Regular = style(SpaceGrotesk, 12, FontWeight.Normal)

    /** Readout/13 Regular */
    val Readout13Regular = style(SpaceGrotesk, 13, FontWeight.Normal)

    /** Readout/14 Bold */
    val Readout14Bold = style(SpaceGrotesk, 14, FontWeight.Bold)

    /** Readout/16 Regular */
    val Readout16Regular = style(SpaceGrotesk, 16, FontWeight.Normal)

    /** Readout/22 Semibold (Figma style uses Space Grotesk Bold 700) */
    val Readout22Semibold = style(SpaceGrotesk, 22, FontWeight.Bold)

    /** Readout/26 Semibold (Figma style uses Space Grotesk Bold 700) */
    val Readout26Semibold = style(SpaceGrotesk, 26, FontWeight.Bold)

    /** First-launch headline: Space Grotesk Bold 34, 1.12 line height (no Figma text style). */
    val Headline34 = style(SpaceGrotesk, 34, FontWeight.Bold).copy(lineHeight = 38.08.sp)

    /** Explanation headline: Space Grotesk Bold 28, 1.15 line height (screen 18; no Figma text style). */
    val Headline28 = style(SpaceGrotesk, 28, FontWeight.Bold).copy(lineHeight = 32.2.sp)

    /** Readout/24 Semibold (Figma style uses Space Grotesk Bold 700): page titles */
    val Readout24Semibold = style(SpaceGrotesk, 24, FontWeight.Bold)

    /** Readout/48 Semibold (Figma style uses Space Grotesk Bold 700): Storage's size (screen 28) */
    val Readout48Semibold = style(SpaceGrotesk, 48, FontWeight.Bold)
}
