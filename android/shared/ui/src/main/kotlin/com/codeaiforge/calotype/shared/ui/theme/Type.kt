// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.codeaiforge.calotype.shared.ui.R

// Bundled variable fonts (SIL OFL 1.1, see FONTS-OFL.txt): no network font loading.
private fun variable(res: Int, weight: FontWeight) =
    Font(res, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

/** Inter: body text. */
val Inter =
    FontFamily(
        variable(R.font.inter, FontWeight.Normal),
        variable(R.font.inter, FontWeight.Medium),
        variable(R.font.inter, FontWeight.SemiBold)
    )

/** Space Grotesk: every exposure reading. */
val SpaceGrotesk =
    FontFamily(
        variable(R.font.space_grotesk, FontWeight.Normal),
        variable(R.font.space_grotesk, FontWeight.Bold)
    )

private fun style(family: FontFamily, size: Int, weight: FontWeight) =
    TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = size.sp, fontWeight = weight)

/** Figma text styles `Text/…` (Inter) and `Readout/…` (Space Grotesk); line height 100 %. */
object CalotypeType {
    /** Text/11 Regular */
    val Text11Regular = style(Inter, 11, FontWeight.Normal)

    /** Text/12 Regular */
    val Text12Regular = style(Inter, 12, FontWeight.Normal)

    /** Text/12 Semibold */
    val Text12Semibold = style(Inter, 12, FontWeight.SemiBold)

    /** Text/12 Medium */
    val Text12Medium = style(Inter, 12, FontWeight.Medium)

    /** Text/13 Regular */
    val Text13Regular = style(Inter, 13, FontWeight.Normal)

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

    /** Text/18 Semibold */
    val Text18Semibold = style(Inter, 18, FontWeight.SemiBold)

    /** Readout/11 Semibold (Figma style uses Space Grotesk Bold 700) */
    val Readout11Semibold = style(SpaceGrotesk, 11, FontWeight.Bold)

    /** Readout/12 Semibold (Figma style uses Space Grotesk Bold 700) */
    val Readout12Semibold = style(SpaceGrotesk, 12, FontWeight.Bold)

    /** Readout/12 Regular */
    val Readout12Regular = style(SpaceGrotesk, 12, FontWeight.Normal)

    /** Readout/13 Regular */
    val Readout13Regular = style(SpaceGrotesk, 13, FontWeight.Normal)

    /** Readout/16 Regular */
    val Readout16Regular = style(SpaceGrotesk, 16, FontWeight.Normal)

    /** Readout/22 Semibold (Figma style uses Space Grotesk Bold 700) */
    val Readout22Semibold = style(SpaceGrotesk, 22, FontWeight.Bold)

    /** Readout/24 Semibold (Figma style uses Space Grotesk Bold 700): page titles */
    val Readout24Semibold = style(SpaceGrotesk, 24, FontWeight.Bold)
}
