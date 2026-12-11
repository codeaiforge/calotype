// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.editinanotherapp.api

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget

/**
 * Screen 39, Edit in another app (Figma node 39:635): Calotype does not edit photos, it hands the
 * photo to an app that does. [apps] accept ACTION_EDIT; [onPick] gets one of them, or null for
 * the system's app chooser. With no such app the sheet says so and offers only Cancel.
 */
@Composable
fun EditInAnotherAppSheet(apps: List<EditorApp>, onPick: (EditorApp?) -> Unit, onCancel: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        Text(
            "Edit in another app",
            style = CalotypeType.Text18Semibold,
            color = CalotypeColor.TextPrimary,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            "Calotype does not edit photos. The other app saves an edited copy; your original and its photo record stay as they are.",
            style = CalotypeType.Text13Regular.copy(lineHeight = 19.sp),
            color = CalotypeColor.TextBody,
            modifier = Modifier.padding(top = 10.dp, bottom = 14.dp)
        )
        if (apps.isEmpty()) {
            Text(
                "No app on this phone edits photos. Install a photo editor, then try again.",
                style = CalotypeType.Text14Regular,
                color = CalotypeColor.TextPrimary,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                apps.forEach { app -> AppRow(app.label, app) { onPick(app) } }
                AppRow("Choose another app…", null) { onPick(null) }
            }
            Text(
                "If the edited copy keeps its Content Credentials, the edit shows when someone checks it.",
                style = CalotypeType.Text12Regular.copy(lineHeight = 17.sp),
                color = CalotypeColor.TextSecondary,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier =
            Modifier.padding(top = 14.dp).fillMaxWidth().height(MinTouchTarget)
                .clip(RoundedCornerShape(CalotypeRadius.R22))
                .border(1.dp, CalotypeColor.BorderStrong, RoundedCornerShape(CalotypeRadius.R22))
                .clickable(role = Role.Button, onClick = onCancel)
        ) { Text("Cancel", style = CalotypeType.Text15Semibold, color = CalotypeColor.TextPrimary) }
    }
}

/** One 52 dp app row (Figma node 39:639): its icon from the system, its name, the open-elsewhere mark. */
@Composable
private fun AppRow(label: String, app: EditorApp?, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
        Modifier.fillMaxWidth().height(52.dp)
            .clip(RoundedCornerShape(CalotypeRadius.R12))
            .background(CalotypeColor.Surface2)
            .clickable(role = Role.Button, onClickLabel = "Open", onClick = onClick)
            .padding(start = 10.dp, end = 12.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(32.dp).clip(RoundedCornerShape(CalotypeRadius.R8)).background(CalotypeColor.BorderDefault)
        ) {
            val icon = app?.icon
            if (icon != null) {
                Image(icon, contentDescription = null, modifier = Modifier.size(32.dp))
            } else {
                Icon(painterResource(R.drawable.ic_image), contentDescription = null, tint = Color.Unspecified)
            }
        }
        Text(
            label,
            style = CalotypeType.Text15Body,
            color = CalotypeColor.TextPrimary,
            modifier = Modifier.padding(start = 12.dp).weight(1f)
        )
        Icon(painterResource(R.drawable.ic_ext), contentDescription = null, tint = Color.Unspecified)
    }
}
