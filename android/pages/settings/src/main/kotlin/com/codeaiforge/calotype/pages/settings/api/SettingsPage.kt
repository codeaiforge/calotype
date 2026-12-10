// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.settings.api

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.codeaiforge.calotype.entities.burst.api.KEEP_DAYS
import com.codeaiforge.calotype.entities.processingrecord.api.SHOW_RECORD_FLAG
import com.codeaiforge.calotype.pages.settings.ui.SettingsScreen
import com.codeaiforge.calotype.shared.config.rememberFlag

/** Screen 9: the app's settings, kept across restarts. */
@Composable
fun SettingsPage(onBack: () -> Unit, onPrivacy: () -> Unit) {
    var showRecord by rememberFlag(SHOW_RECORD_FLAG, true)
    SettingsScreen(showRecord = showRecord, onShowRecordChange = {
        showRecord = it
    }, onBack = onBack, onPrivacy = onPrivacy, keepDays = KEEP_DAYS)
}
