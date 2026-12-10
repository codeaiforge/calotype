// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.switchlens.api

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.camera.Facing
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor

/** The icon's half turn on each switch (Figma: Camera flip, node 21:147). */
private const val TURN_DEGREES = 180f
private const val TURN_MS = 200

/**
 * Camera flip (Figma node 21:147): Facing=Back is a plain button labelled "Switch to front
 * camera"; Facing=Front has an amber ring and icon, labelled "Switch to back camera". The icon
 * turns half a turn per switch, with a haptic tick. Callers hide it when the phone cannot switch
 * (no RAW camera on one side), rather than disabling it.
 */
@Composable
fun CameraFlip(facing: Facing, onSwitch: () -> Unit, modifier: Modifier = Modifier) {
    val front = facing == Facing.Front
    val view = LocalView.current
    val turn by animateFloatAsState(if (front) TURN_DEGREES else 0f, tween(TURN_MS), label = "flip")
    val tint = if (front) CalotypeColor.AccentDefault else CalotypeColor.TextPrimary
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(CalotypeColor.Surface2)
            .then(if (front) Modifier.border(2.dp, CalotypeColor.AccentDefault, CircleShape) else Modifier)
            .clickable(role = Role.Button) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onSwitch()
            }.semantics { contentDescription = if (front) "Switch to back camera" else "Switch to front camera" }
    ) {
        Icon(
            painterResource(R.drawable.ic_flip_camera),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp).rotate(turn)
        )
    }
}
