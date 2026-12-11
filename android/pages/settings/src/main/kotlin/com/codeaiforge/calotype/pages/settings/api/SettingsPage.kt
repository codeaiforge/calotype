// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.settings.api

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.codeaiforge.calotype.entities.burst.api.KEEP_DAYS
import com.codeaiforge.calotype.entities.lens.api.LensCalibrations
import com.codeaiforge.calotype.entities.processingrecord.api.SHOW_RECORD_FLAG
import com.codeaiforge.calotype.pages.settings.ui.LensRow
import com.codeaiforge.calotype.pages.settings.ui.SettingsScreen
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.config.rememberFlag

/** Screen 9: the app's settings, kept across restarts. */
@Composable
fun SettingsPage(onBack: () -> Unit, onPrivacy: () -> Unit, onCalibrate: () -> Unit = {}) {
    var showRecord by rememberFlag(SHOW_RECORD_FLAG, true)
    val context = LocalContext.current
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
        keepDays = KEEP_DAYS,
        lens = lens,
        onCalibrate = onCalibrate
    )
}
