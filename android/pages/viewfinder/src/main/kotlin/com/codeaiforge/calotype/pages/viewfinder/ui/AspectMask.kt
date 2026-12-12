// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import kotlin.math.abs

/** Shapes closer than this (width / height) are the same: 4:3 on a 4:3 preview draws no mask. */
private const val SAME_SHAPE = 0.01f

/**
 * The window of a [box]-sized view that keeps a picture of [contentAspect] (width / height),
 * fitted and centred as the GL preview draws it, cropped to [cropAspect] (width / height) and
 * centred, as the develop's aspect_crop step does.
 */
internal fun aspectWindow(box: Size, contentAspect: Float, cropAspect: Float): Rect {
    val viewAspect = box.width / box.height
    val content =
        if (viewAspect > contentAspect) Size(box.height * contentAspect, box.height) else Size(box.width, box.width / contentAspect)
    val crop =
        if (contentAspect >
            cropAspect
        ) {
            Size(content.height * cropAspect, content.height)
        } else {
            Size(content.width, content.width / cropAspect)
        }
    return Rect(Offset((box.width - crop.width) / 2, (box.height - crop.height) / 2), crop)
}

/**
 * Dims the parts of the live preview that the chosen shape crops away (#73), so what is framed
 * is what is saved. Draws nothing when the shape is the preview's own.
 */
@Composable
internal fun AspectMask(contentAspect: Float, cropAspect: Float, modifier: Modifier = Modifier, color: Color = CalotypeColor.Scrim80) {
    if (abs(contentAspect - cropAspect) < SAME_SHAPE) return
    Canvas(modifier) {
        val window = aspectWindow(size, contentAspect, cropAspect)
        if (window.top > 0.5f) {
            drawRect(color, Offset.Zero, Size(size.width, window.top))
            drawRect(color, Offset(0f, window.bottom), Size(size.width, size.height - window.bottom))
        }
        if (window.left > 0.5f) {
            drawRect(color, Offset.Zero, Size(window.left, size.height))
            drawRect(color, Offset(window.right, 0f), Size(size.width - window.right, size.height))
        }
    }
}
