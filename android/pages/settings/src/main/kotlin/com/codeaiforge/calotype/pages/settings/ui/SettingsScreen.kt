// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.settings.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codeaiforge.calotype.shared.ui.components.CalotypeSwitch
import com.codeaiforge.calotype.shared.ui.components.PageTopBar
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/**
 * Screen 9, Settings (Figma node 6:166). Only settings that already do something are shown:
 * Capture, Lenses, Accessibility and the Content Credentials switch arrive with their features
 * (M8, M9); Privacy arrives with the legal pages.
 */
@Composable
fun SettingsScreen(showRecord: Boolean, onShowRecordChange: (Boolean) -> Unit, onBack: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(CalotypeColor.BgCanvas)
            .verticalScroll(rememberScrollState())
    ) {
        PageTopBar("Settings", onBack)
        Section("Honesty") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 14.dp, end = 6.dp)
            ) {
                Text(
                    "Show what was done to each photo",
                    style = CalotypeType.Text14Regular,
                    color = CalotypeColor.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                CalotypeSwitch(showRecord, onShowRecordChange, label = "Show what was done to each photo")
            }
        }
    }
}

/** Uppercase header and a surface/1 card (Figma: e.g. "Honesty", node 6:185 and 6:186). */
@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Text(
        title.uppercase(),
        style = CalotypeType.Text12Semibold.copy(letterSpacing = 0.72.sp),
        color = CalotypeColor.TextSecondary,
        modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 7.dp).semantics { heading() }
    )
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .background(CalotypeColor.Surface1, RoundedCornerShape(CalotypeRadius.R14))
    ) { content() }
}
