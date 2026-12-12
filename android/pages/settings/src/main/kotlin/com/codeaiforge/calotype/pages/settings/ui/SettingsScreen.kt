// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.settings.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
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
 * Screen 9, Settings (Figma node 6:166). Only settings that already do something are shown. Under
 * Capture, "Keep raw frames for re-developing" shows the chosen period and opens Storage (screen 28);
 * "Save RAW with every photo" and "Processing" arrive with their features, as do the Content
 * Credentials switch and "Online features". "Location in photos" shows On or Off: off, it opens the
 * explanation (screen 18); on, a tap turns it off. Help opens How Calotype works (screen 43).
 */
@Composable
fun SettingsScreen(
    showRecord: Boolean,
    onShowRecordChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onPrivacy: () -> Unit = {},
    keepRawFrames: KeepRawFrames = KeepRawFrames("7 days") {},
    lens: LensRow? = null,
    onCalibrate: () -> Unit = {},
    accessibility: Accessibility? = null,
    onAccessibilityChange: (Accessibility) -> Unit = {},
    location: LocationRow = LocationRow(on = false) {},
    onHelp: () -> Unit = {},
    onHardware: (() -> Unit)? = null
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(CalotypeColor.BgCanvas)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
    ) {
        PageTopBar("Settings", onBack)
        Section("Capture") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 57.dp)
                    .clickable(role = Role.Button, onClick = keepRawFrames.onOpen)
                    .padding(horizontal = 14.dp)
            ) {
                Text(
                    "Keep raw frames for re-developing",
                    style = CalotypeType.Text14Regular,
                    color = CalotypeColor.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Text(keepRawFrames.period, style = CalotypeType.Text14Regular, color = CalotypeColor.TextSecondary)
            }
        }
        lens?.let { Section("Lenses") { LinkRow("Calibrate ultra-wide", it.detail, it.action, onCalibrate) } }
        Section("Honesty") { SwitchRow("Show what was done to each photo", showRecord, onShowRecordChange) }
        accessibility?.let { a ->
            Section("Accessibility") {
                LinkRow("Assist mode", null, if (a.startInAssist) "On" else "Off") {
                    onAccessibilityChange(a.copy(startInAssist = !a.startInAssist))
                }
                SwitchRow("Spoken guidance", a.spokenGuidance) { onAccessibilityChange(a.copy(spokenGuidance = it)) }
                SwitchRow("Vibration cues", a.vibrationCues) { onAccessibilityChange(a.copy(vibrationCues = it)) }
            }
        }
        Section("Privacy") {
            LinkRow("Privacy & legal", "What leaves your phone: nothing by default", "Open", onPrivacy)
            HorizontalDivider(color = CalotypeColor.Surface5)
            LinkRow("Location in photos", null, if (location.on) "On" else "Off", location.onClick)
        }
        Section("Help") { LinkRow("How Calotype works", "Plain answers about your photos", "Open", onHelp) }
        // Debug builds only (ADR-0029); not in Figma.
        onHardware?.let { Section("Developer") { LinkRow("Hardware", "What this phone offers", "Open", it) } }
    }
}

/** Settings › Capture: the keep period ("7 days") and opening Storage, where it is chosen. */
class KeepRawFrames(val period: String, val onOpen: () -> Unit)

/** Settings › Privacy › Location in photos (Figma node 6:225). */
class LocationRow(val on: Boolean, val onClick: () -> Unit)

/** Settings › Accessibility (Figma node 6:166): Assist mode opens the app in Assist. */
data class Accessibility(val startInAssist: Boolean, val spokenGuidance: Boolean, val vibrationCues: Boolean)

@Composable
private fun SwitchRow(title: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 14.dp, end = 6.dp)
    ) {
        Text(title, style = CalotypeType.Text14Regular, color = CalotypeColor.TextPrimary, modifier = Modifier.weight(1f))
        CalotypeSwitch(on, onChange, label = title)
    }
}

/** A row that opens or changes something: title, detail under it, and the action in amber. */
@Composable
private fun LinkRow(title: String, detail: String?, action: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(
            min = 56.dp
        ).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = CalotypeType.Text14Regular, color = CalotypeColor.TextPrimary)
            detail?.let { Text(it, style = CalotypeType.Text12Regular, color = CalotypeColor.TextSecondary) }
        }
        Text(action, style = CalotypeType.Text14Regular, color = CalotypeColor.AccentDefault)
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
