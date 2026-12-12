// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.compareslider.api

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

private const val PERCENT = 100

/**
 * Before/after comparison (Figma: Review — before/after / Compare, node 4:108): the merged photo,
 * with the single frame shown left of an amber divider. Drag or tap anywhere to move the divider;
 * TalkBack adjusts it as a slider. Both images are cropped the same way, so they line up.
 * Without a single frame (e.g. it failed to develop) only the merged photo is shown.
 * [merged] false: the photo is itself one frame, the frames could not be combined (screen 37,
 * node 39:528: "Not merged").
 */
@Composable
fun CompareSlider(before: ImageBitmap?, after: ImageBitmap?, modifier: Modifier = Modifier, merged: Boolean = true) {
    var split by remember { mutableFloatStateOf(0.5f) }
    BoxWithConstraints(
        modifier
            .background(CalotypeColor.Surface4)
            .clipToBounds()
            .then(
                if (before == null) {
                    Modifier
                } else {
                    Modifier
                        .pointerInput(Unit) { detectTapGestures { split = (it.x / size.width).coerceIn(0f, 1f) } }
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures { change, _ -> split = (change.position.x / size.width).coerceIn(0f, 1f) }
                        }.semantics {
                            contentDescription = compareDescription(merged)
                            stateDescription = "${(split * PERCENT).toInt()} percent single frame"
                            progressBarRangeInfo = ProgressBarRangeInfo(split, 0f..1f)
                            setProgress {
                                split = it.coerceIn(0f, 1f)
                                true
                            }
                        }
                }
            )
    ) {
        after?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        if (before != null) {
            Image(
                before,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().drawWithContent {
                    clipRect(right = size.width * split) { this@drawWithContent.drawContent() }
                }
            )
            val x = maxWidth * split
            Box(Modifier.offset(x = x - 1.dp).width(2.dp).fillMaxHeight().background(CalotypeColor.AccentDefault))
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = x - 22.dp)
                    .size(44.dp)
                    .background(CalotypeColor.AccentDefault, CircleShape)
            ) {
                Icon(
                    painterResource(R.drawable.ic_drag_horizontal),
                    contentDescription = null,
                    tint = Color.Unspecified,
                    modifier = Modifier.size(20.dp)
                )
            }
            Label("Single frame", CalotypeType.Text12Regular.copy(color = CalotypeColor.TextPrimary), Modifier.align(Alignment.TopStart))
        }
        Label(afterLabel(merged), CalotypeType.Text12Regular.copy(color = CalotypeColor.AccentDefault), Modifier.align(Alignment.TopEnd))
    }
}

private fun afterLabel(merged: Boolean) = if (merged) "Merged" else "Not merged"

private fun compareDescription(merged: Boolean) =
    if (merged) "Compare single frame and merged photo" else "Compare single frame and photo, not merged"

@Composable
private fun Label(text: String, style: TextStyle, modifier: Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        modifier
            .padding(12.dp)
            .height(23.dp)
            .background(CalotypeColor.Scrim75, RoundedCornerShape(CalotypeRadius.R8))
            .padding(horizontal = 8.dp)
    ) {
        Text(text, style = style, maxLines = 1)
    }
}

@Preview
@Composable
private fun CompareSliderPreview() = CalotypeTheme {
    CompareSlider(before = ImageBitmap(4, 4), after = ImageBitmap(4, 4), modifier = Modifier.width(390.dp).height(440.dp))
}
