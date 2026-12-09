// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

/**
 * "An honest instrument": dark, quiet chrome; one amber accent used only for what is active.
 * Material 3 roles are mapped onto the Figma tokens; prefer [CalotypeColor] and
 * [CalotypeType] directly in new code.
 */
private val colors =
    darkColorScheme(
        primary = CalotypeColor.AccentDefault,
        onPrimary = CalotypeColor.BgCanvas,
        background = CalotypeColor.BgCanvas,
        onBackground = CalotypeColor.TextPrimary,
        surface = CalotypeColor.Surface2,
        onSurface = CalotypeColor.TextPrimary,
        surfaceVariant = CalotypeColor.Surface4,
        onSurfaceVariant = CalotypeColor.TextSecondary,
        outline = CalotypeColor.BorderDefault,
        outlineVariant = CalotypeColor.BorderStrong,
        scrim = CalotypeColor.Scrim75
    )

private val typography =
    Typography(
        bodySmall = CalotypeType.Text12Regular,
        bodyMedium = CalotypeType.Text13Regular,
        labelSmall = CalotypeType.Text11Regular,
        labelMedium = CalotypeType.Text12Medium,
        labelLarge = CalotypeType.Text14Medium,
        titleSmall = CalotypeType.Text14Semibold
    )

@Composable
fun CalotypeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}
