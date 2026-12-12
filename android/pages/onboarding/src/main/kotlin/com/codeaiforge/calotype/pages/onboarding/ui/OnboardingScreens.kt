// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.onboarding.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget

/**
 * Screen 6, First launch (Figma node 5:201). The third promise (re-developing kept frames), "Start
 * in Assist mode" and the Terms link arrive with their features (M9); until then the footnote
 * claims only what is true: photos stay on the phone. Without a RAW camera ([rawMerging] false)
 * the first promise, merging many frames, is left out: such a phone cannot keep it (screen 38).
 * While that is unknown (null) neither promise shows, so neither flashes up and away.
 */
@Composable
fun FirstLaunchScreen(onAllowCamera: () -> Unit, onPrivacy: () -> Unit, rawMerging: Boolean? = true) {
    Column(
        Modifier
            .fillMaxSize()
            .background(CalotypeColor.BgCanvas)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
    ) {
        Spacer(Modifier.heightIn(min = 44.dp))
        Box(
            Modifier.size(56.dp).background(CalotypeColor.AccentDefault, RoundedCornerShape(CalotypeRadius.R16)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(R.drawable.ic_camera),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(30.dp)
            )
        }
        Spacer(Modifier.heightIn(min = 28.dp))
        Text(
            "A camera that tells you what it did.",
            style = CalotypeType.Headline34,
            color = CalotypeColor.TextPrimary,
            modifier = Modifier.semantics {
                heading()
            }
        )
        Spacer(Modifier.heightIn(min = 32.dp))
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (rawMerging == true) Promise(1, "Many frames, one clean photo", "Several shots are combined for less noise and more detail.")
            if (rawMerging != null) {
                Promise(if (rawMerging) 2 else 1, "Nothing invented", "Every photo lists what was done to it. No fake detail.")
            }
        }
        Spacer(Modifier.weight(1f).heightIn(min = 32.dp))
        BigButton("Allow camera", filled = true, onClick = onAllowCamera)
        Footnote(onPrivacy)
    }
}

/** "Photos stay on your phone" and the Privacy link (Figma node 5:227). */
@Composable
private fun Footnote(onPrivacy: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 24.dp)
    ) {
        Text(
            "Photos stay on your phone.",
            style = CalotypeType.Text12Regular,
            color = CalotypeColor.TextSecondary,
            textAlign = TextAlign.Center
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.heightIn(min = MinTouchTarget).clickable(role = Role.Button, onClick = onPrivacy)
        ) {
            Text(
                "Privacy",
                style = CalotypeType.Text12Regular.copy(textDecoration = TextDecoration.Underline),
                color = CalotypeColor.AccentDefault,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }
    }
}

@Composable
private fun Promise(number: Int, title: String, body: String) {
    Row(Modifier.semantics(mergeDescendants = true) {}) {
        Box(
            Modifier.size(28.dp).background(CalotypeColor.Surface2, RoundedCornerShape(CalotypeRadius.R14)),
            contentAlignment = Alignment.Center
        ) {
            Text("$number", style = CalotypeType.Text13Semibold, color = CalotypeColor.AccentDefault)
        }
        Column(Modifier.padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = CalotypeType.Text15Semibold, color = CalotypeColor.TextPrimary)
            Text(body, style = CalotypeType.Text13Regular.copy(lineHeight = 18.sp), color = CalotypeColor.TextSecondary)
        }
    }
}

/**
 * Screen 11, Camera access off (Figma node 7:117). Shown when the camera was refused; the page
 * moves on by itself once access is allowed in the phone's settings.
 */
@Composable
fun CameraOffScreen(onOpenSettings: () -> Unit, onViewPhotos: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier =
        Modifier
            .fillMaxSize()
            .background(CalotypeColor.BgCanvas)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 32.dp, vertical = 24.dp)
    ) {
        Box(Modifier.size(88.dp).background(CalotypeColor.Surface2, CircleShape), contentAlignment = Alignment.Center) {
            Icon(
                painterResource(R.drawable.ic_camera_off),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(40.dp)
            )
        }
        Spacer(Modifier.heightIn(min = 26.dp))
        Text(
            "Camera access is off",
            style = CalotypeType.Readout26Semibold,
            color = CalotypeColor.TextPrimary,
            modifier = Modifier.semantics {
                heading()
            }
        )
        Text(
            "Calotype needs the camera to take photos. Nothing leaves your phone unless you share it.",
            style = CalotypeType.Text15Body,
            color = CalotypeColor.TextBody,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 14.dp, bottom = 30.dp)
        )
        BigButton("Open phone settings", filled = true, onClick = onOpenSettings)
        Spacer(Modifier.heightIn(min = 12.dp))
        BigButton("View my photos", filled = false, onClick = onViewPhotos)
        Text(
            "In settings: Apps › Calotype › Permissions › Camera › Allow",
            style = CalotypeType.Text12Regular.copy(lineHeight = 18.sp),
            color = CalotypeColor.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 16.dp)
        )
    }
}

/**
 * Screen 36, Camera in use by another app (Figma node 39:491). The page goes back to the
 * viewfinder by itself once the camera is free; Try again goes back at once.
 */
@Composable
fun CameraBusyScreen(onTryAgain: () -> Unit, onViewPhotos: () -> Unit) {
    SystemStateScreen(
        icon = R.drawable.ic_camera_off,
        title = "The camera is busy",
        body = "Another app is using the camera. Close it and Calotype reconnects by itself.",
        note = "Calls and video apps can hold the camera until they end."
    ) {
        BigButton("Try again", filled = true, onClick = onTryAgain)
        Spacer(Modifier.heightIn(min = 12.dp))
        BigButton("View my photos", filled = false, onClick = onViewPhotos)
    }
}

/**
 * Screen 38, No RAW on this phone (Figma node 39:565). Shown once, after the camera is allowed,
 * when no back camera gives apps RAW.
 */
@Composable
fun NoRawScreen(onContinue: () -> Unit) {
    SystemStateScreen(icon = R.drawable.ic_info, title = "No RAW on this phone", body = NO_RAW_BODY, note = NO_RAW_NOTE, noteGap = 18.dp) {
        BigButton("Continue", filled = true, onClick = onContinue)
    }
}

/**
 * Calotype makes every photo from RAW frames (there is no processed-frame merge), so on such a
 * phone the preview and the photos already taken work and the shutter does not. Figma says the same.
 */
private const val NO_RAW_BODY =
    "This camera does not give apps RAW frames, and Calotype makes every photo from them. " +
        "The viewfinder and your photos still work; new photos do not."
private const val NO_RAW_NOTE = "Checked once, at first launch."

/** The centred system-state layout of screens 36 and 38: icon, heading, body, buttons, note. */
@Composable
private fun SystemStateScreen(icon: Int, title: String, body: String, note: String, noteGap: Dp = 16.dp, buttons: @Composable () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier =
        Modifier
            .fillMaxSize()
            .background(CalotypeColor.BgCanvas)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 32.dp, vertical = 24.dp)
    ) {
        Box(Modifier.size(88.dp).background(CalotypeColor.Surface2, CircleShape), contentAlignment = Alignment.Center) {
            // Figma draws these icons in text/secondary (the shared ic_info is lighter).
            Icon(painterResource(icon), contentDescription = null, tint = CalotypeColor.TextSecondary, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.heightIn(min = 26.dp))
        Text(
            title,
            style = CalotypeType.Readout26Semibold,
            color = CalotypeColor.TextPrimary,
            modifier = Modifier.semantics {
                heading()
            }
        )
        Text(
            body,
            style = CalotypeType.Text15Body,
            color = CalotypeColor.TextBody,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 14.dp, bottom = 30.dp)
        )
        buttons()
        Text(
            note,
            style = CalotypeType.Text12Regular,
            color = CalotypeColor.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = noteGap)
        )
    }
}

/** Figma's 56 dp amber button and 60 dp outlined button (radius 28). */
@Composable
private fun BigButton(label: String, filled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(CalotypeRadius.R28)
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        Modifier
            .fillMaxWidth()
            .heightIn(min = if (filled) 56.dp else 60.dp)
            .then(
                if (filled) {
                    Modifier.background(
                        CalotypeColor.AccentDefault,
                        shape
                    )
                } else {
                    Modifier.border(2.dp, CalotypeColor.BorderStrong, shape)
                }
            )
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Text(label, style = CalotypeType.Text16Semibold, color = if (filled) CalotypeColor.BgCanvas else CalotypeColor.TextPrimary)
    }
}
