// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.legal.ui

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.components.CalotypeSwitch
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/**
 * Screen 18, Location explanation (Figma node 7:173), shown before Android asks for location.
 * "Continue to Android permission" asks; "Not now" (or Back) leaves location off and every
 * feature usable.
 */
@Composable
fun LocationScreen(removeOnShare: RemoveOnShare, onContinue: () -> Unit, onNotNow: () -> Unit) {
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
        Spacer(Modifier.height(48.dp))
        Box(Modifier.size(64.dp).background(CalotypeColor.Surface2, RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
            Icon(
                painterResource(R.drawable.ic_map_pin),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(30.dp)
            )
        }
        Text(
            "Add places to your photos?",
            style = CalotypeType.Headline28,
            color = CalotypeColor.TextPrimary,
            modifier = Modifier.padding(top = 24.dp).widthIn(max = 254.dp).semantics { heading() }
        )
        Text(
            "The place is written into the photo file only, so your photos can be sorted by where you took them. " +
                "We never receive it.",
            style = CalotypeType.Text15Body,
            color = CalotypeColor.TextBody,
            modifier = Modifier.padding(top = 11.dp)
        )
        RemoveOnShareCard(removeOnShare)
        Spacer(Modifier.weight(1f).heightIn(min = 32.dp))
        OutlinedButton("Continue to Android permission", onContinue)
        Spacer(Modifier.height(12.dp))
        OutlinedButton("Not now", onNotNow)
        Text(
            "Android will ask next. You can say no and still use every feature.",
            style = CalotypeType.Text12Regular,
            color = CalotypeColor.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 24.dp)
        )
    }
}

/** A 64 dp surface/1 card: the choice, why, and its switch. */
@Composable
private fun RemoveOnShareCard(choice: RemoveOnShare) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
        Modifier
            .padding(top = 19.dp)
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .background(CalotypeColor.Surface1, RoundedCornerShape(CalotypeRadius.R14))
            .padding(start = 14.dp, end = 14.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Remove place when sharing", style = CalotypeType.Text14Regular, color = CalotypeColor.TextPrimary)
            Text("Recommended. Keeps your home address private.", style = CalotypeType.Text12Regular, color = CalotypeColor.TextSecondary)
        }
        CalotypeSwitch(choice.on, choice.onChange, label = "Remove place when sharing")
    }
}

/** Figma's 58 dp outlined button (border text/disabled, radius 28). */
@Composable
private fun OutlinedButton(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(CalotypeRadius.R28)
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .border(1.dp, CalotypeColor.TextDisabled, shape)
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Text(label, style = CalotypeType.Text16Semibold, color = CalotypeColor.TextPrimary)
    }
}
