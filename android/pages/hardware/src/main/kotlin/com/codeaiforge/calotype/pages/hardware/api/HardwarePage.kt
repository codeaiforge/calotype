// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.hardware.api

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.codeaiforge.calotype.pages.hardware.ui.HardwareScreen
import com.codeaiforge.calotype.shared.hardware.Hardware
import com.codeaiforge.calotype.shared.hardware.HardwareProbe

/** Debug builds only (opened from Settings): what this phone's hardware offers (ADR-0029). */
@Composable
fun HardwarePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val hardware by produceState<Hardware?>(null) { value = HardwareProbe.get(context) }
    HardwareScreen(hardware, onBack)
}
