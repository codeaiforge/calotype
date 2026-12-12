// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.settings.api

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.codeaiforge.calotype.entities.burst.api.keepPeriod
import com.codeaiforge.calotype.entities.consent.api.LocationInPhotos
import com.codeaiforge.calotype.entities.lens.api.LensCalibrations
import com.codeaiforge.calotype.entities.processingrecord.api.SHOW_RECORD_FLAG
import com.codeaiforge.calotype.features.describescene.api.AssistSettings
import com.codeaiforge.calotype.pages.settings.ui.Accessibility
import com.codeaiforge.calotype.pages.settings.ui.KeepRawFrames
import com.codeaiforge.calotype.pages.settings.ui.LensRow
import com.codeaiforge.calotype.pages.settings.ui.LocationRow
import com.codeaiforge.calotype.pages.settings.ui.SettingsScreen
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.config.rememberFlag

/** Screen 9: the app's settings, kept across restarts. */
@Composable
fun SettingsPage(
    onBack: () -> Unit,
    onPrivacy: () -> Unit,
    onCalibrate: () -> Unit = {},
    onKeepRawFrames: () -> Unit = {},
    onLocation: () -> Unit = {},
    onHelp: () -> Unit = {},
    /** Debug builds pass it to show Developer › Hardware (ADR-0029). */
    onHardware: (() -> Unit)? = null
) {
    var showRecord by rememberFlag(SHOW_RECORD_FLAG, true)
    var startInAssist by rememberFlag(AssistSettings.START_IN_ASSIST, false)
    var spoken by rememberFlag(AssistSettings.SPOKEN_GUIDANCE, true)
    var vibration by rememberFlag(AssistSettings.VIBRATION_CUES, true)
    val context = LocalContext.current
    // Read again on each visit: screen 18 may have turned it on, Android may have revoked it.
    var locationOn by remember { mutableStateOf(LocationInPhotos.isOn(context)) }
    val lens =
        remember {
            CameraController.get(context).backChoices.firstOrNull { it.zoom < 1f }?.let { uw ->
                LensRow(calibrated = LensCalibrations.of(context.filesDir).get(uw.id) != null)
            }
        }
    SettingsScreen(
        showRecord = showRecord,
        onShowRecordChange = { showRecord = it },
        onBack = onBack,
        onPrivacy = onPrivacy,
        keepRawFrames = KeepRawFrames(remember { keepPeriod(context).label }, onKeepRawFrames),
        lens = lens,
        onCalibrate = onCalibrate,
        accessibility = Accessibility(startInAssist, spoken, vibration),
        onAccessibilityChange = {
            startInAssist = it.startInAssist
            spoken = it.spokenGuidance
            vibration = it.vibrationCues
        },
        location =
        LocationRow(locationOn) {
            if (locationOn) {
                LocationInPhotos.set(context, false)
                locationOn = false
            } else {
                onLocation()
            }
        },
        onHelp = onHelp,
        onHardware = onHardware
    )
}
