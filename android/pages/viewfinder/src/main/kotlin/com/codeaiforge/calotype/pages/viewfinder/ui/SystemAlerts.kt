// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.features.capturephoto.api.HeatAlert
import com.codeaiforge.calotype.features.managestorage.api.StorageAlert

/**
 * Screen 10's alerts over the viewfinder: the heat alert under the status bar (12 dp from the
 * sides) and the storage sheet at the bottom. [saved] changes after each saved photo, which
 * re-checks the storage.
 */
@Composable
internal fun SystemAlerts(saved: Any?) {
    Box(Modifier.fillMaxSize()) {
        HeatAlert(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp))
        StorageAlert(saved, Modifier.align(Alignment.BottomCenter))
    }
}
