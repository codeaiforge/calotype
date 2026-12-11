// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.assist.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/** The description card's two parts (screen 15). */
data class ResultText(val sure: String, val notSure: String?)

/** Which way the direction cue points. */
enum class Cue(val degrees: Float, val align: Alignment) {
    Left(HALF_TURN, Alignment.CenterStart),
    Right(0f, Alignment.CenterEnd),
    Up(-QUARTER_TURN, Alignment.TopCenter),
    Down(QUARTER_TURN, Alignment.BottomCenter)
}

private const val QUARTER_TURN = 90f
private const val HALF_TURN = 180f

/**
 * The main face's box, 0..1 of the upright image whose width / height is [aspect]; the live view
 * shows that image cropped to fill, centred (shared/gl), and the box is mapped the same way.
 */
data class FaceFrame(val left: Float, val top: Float, val right: Float, val bottom: Float, val aspect: Float)

/** What screen 5 shows: the guidance card's lines, the cue, the face box, and the switches. */
data class AssistState(
    val headline: String,
    val detail: String,
    val cue: Cue?,
    val face: FaceFrame?,
    val voiceAndHaptics: Boolean,
    val autoShoot: Boolean,
    val busy: Boolean = false
)

private val PreviewHeight = 400.dp
private const val HALF = 0.5f

/** Figma screen 5, Assist — low-vision mode. [preview] fills the 400 dp viewfinder. */
@Composable
fun AssistScreen(
    state: AssistState,
    onDescribe: () -> Unit,
    onAutoShoot: () -> Unit,
    onShutter: () -> Unit,
    preview: @Composable BoxScope.() -> Unit = {}
) {
    Column(Modifier.fillMaxSize().background(CalotypeColor.Black).statusBarsPadding().navigationBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp)) {
            Text(
                "Assist",
                style = CalotypeType.Text20Bold,
                color = CalotypeColor.White,
                modifier = Modifier.weight(1f).semantics {
                    heading()
                }
            )
            if (state.voiceAndHaptics) {
                Icon(painterResource(R.drawable.ic_speaker), contentDescription = null, tint = Color.Unspecified)
                Spacer(Modifier.size(8.dp))
                Text("Voice + haptics on", style = CalotypeType.Text15Semibold, color = CalotypeColor.AccentDefault)
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(PreviewHeight)
                .background(CalotypeColor.Surface4)
                .semantics { contentDescription = "Live view" }
        ) {
            preview()
            state.face?.let { FaceBox(it) }
            state.cue?.let { DirectionCue(it) }
        }
        AssistCard(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp)) {
            Text(state.headline, style = CalotypeType.Text26Bold, color = CalotypeColor.Black)
            Spacer(Modifier.height(6.dp))
            Text(state.detail, style = CalotypeType.Text17Body, color = CalotypeColor.Black)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(16.dp)) {
            AssistButton(if (state.busy) "Describing…" else "Describe scene", onDescribe, Modifier.weight(1f))
            AssistButton(
                if (state.autoShoot) "Auto-shoot: on" else "Auto-shoot: off",
                onAutoShoot,
                Modifier.weight(1f),
                primary = state.autoShoot
            )
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { AssistShutter(onShutter) }
    }
}

/** Shutter / Assist (Figma 2:4): 96 dp, white ring and disc. */
@Composable
private fun AssistShutter(onClick: () -> Unit) {
    Box(
        Modifier
            .size(96.dp)
            .clickable(role = Role.Button, onClickLabel = "Take photo", onClick = onClick)
            .semantics { contentDescription = "Shutter" }
            .border(5.dp, CalotypeColor.White, CircleShape)
            .padding(11.dp)
            .background(CalotypeColor.White, CircleShape)
    )
}

@Composable
private fun BoxScope.FaceBox(face: FaceFrame) {
    Canvas(Modifier.matchParentSize()) {
        val view = size.width / size.height
        // Share of the image's width and height that the view shows.
        val shownX = if (view > face.aspect) 1f else view / face.aspect
        val shownY = if (view > face.aspect) face.aspect / view else 1f
        fun x(u: Float) = ((u - HALF) / shownX + HALF) * size.width
        fun y(v: Float) = ((v - HALF) / shownY + HALF) * size.height
        drawRoundRect(
            CalotypeColor.AccentDefault,
            topLeft = Offset(x(face.left), y(face.top)),
            size = Size(x(face.right) - x(face.left), y(face.bottom) - y(face.top)),
            cornerRadius = CornerRadius(16.dp.toPx()),
            style = Stroke(4.dp.toPx())
        )
    }
}

/** Direction cue (Figma 5:187): a 64 dp amber disc with an arrow, at the side to move toward. */
@Composable
private fun BoxScope.DirectionCue(cue: Cue) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.align(cue.align).padding(24.dp).size(64.dp).background(CalotypeColor.AccentDefault, CircleShape)
    ) {
        Icon(
            painterResource(R.drawable.ic_arrow_right),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.rotate(cue.degrees)
        )
    }
}
