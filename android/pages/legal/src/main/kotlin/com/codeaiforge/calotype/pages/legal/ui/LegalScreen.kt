// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.legal.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.components.CalotypeDialog
import com.codeaiforge.calotype.shared.ui.components.DialogTone
import com.codeaiforge.calotype.shared.ui.components.PageTopBar
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

// Raw colours of the receipt in Figma (node 9:125); they have no variables.
private val Ink = Color(0xFF18181B)
private val Rule = Color(0xFFB8B2A3)
private val OnPhone = Color(0xFF166534)
private val Danger = Color(0xFFFCA5A5)

/** One ledger line: what, and where it goes. [stays] marks the reassuring green answers. */
private data class Ledger(val what: String, val answer: String, val stays: Boolean)

// Only what is true today (docs/privacy/data-inventory.md). Rows for online descriptions, AI
// processing and crash reports arrive with those features; the app requests no internet access,
// which Android shows in the app's info. A place goes into the photo file only, and is removed
// from shared copies unless the user keeps it (ADR-0023).
private fun ledger(locationOn: Boolean) = listOf(
    Ledger("Photos and their records", "STAY ON PHONE", stays = true),
    if (locationOn) Ledger("Location in photos", "IN THE FILE ONLY", stays = true) else Ledger("Location in photos", "OFF", stays = false),
    Ledger("Internet access", "NOT REQUESTED", stays = true)
)

/**
 * Screen 16, Privacy & legal (Figma node 9:119). The privacy policy and terms links appear when
 * the hosted pages exist; "Online features" only with an online description (none in v1, ADR-0022).
 */
@Composable
fun LegalScreen(onBack: () -> Unit, onLicences: () -> Unit, onDeleteAll: () -> Unit, message: String? = null, locationOn: Boolean = false) {
    var confirm by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .background(CalotypeColor.BgCanvas)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
    ) {
        PageTopBar("Privacy & legal", onBack, style = CalotypeType.Readout22Semibold)
        Receipt(ledger(locationOn), Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
        Column(
            Modifier
                .padding(start = 16.dp, end = 16.dp, top = 14.dp)
                .fillMaxWidth()
                .background(CalotypeColor.Surface1, RoundedCornerShape(CalotypeRadius.R14))
        ) {
            LinkRow("Open-source licences", CalotypeColor.TextPrimary, onLicences)
            HorizontalDivider(color = CalotypeColor.Surface5)
            LinkRow("Delete all app data", Danger) { confirm = true }
        }
        message?.let {
            Text(
                it,
                style = CalotypeType.Text12Regular,
                color = CalotypeColor.AccentDefault,
                modifier = Modifier.padding(start = 20.dp, top = 12.dp)
            )
        }
        Text(
            "Published by CodeAIForge",
            style = CalotypeType.Text11Regular,
            color = CalotypeColor.TextSecondary,
            modifier = Modifier.padding(start = 20.dp, top = 13.dp, bottom = 24.dp)
        )
    }
    if (confirm) {
        ConfirmDeleteAll(
            onConfirm = {
                confirm = false
                onDeleteAll()
            },
            onDismiss = { confirm = false }
        )
    }
}

/**
 * Figma screen 20 (node 17:180): Dialog, Destructive. The copy lists only what exists today;
 * kept raw frames and the signing key join it with their features.
 */
@Composable
private fun ConfirmDeleteAll(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    CalotypeDialog(
        title = "Delete all app data?",
        body = "Removes Calotype's photo records, comparison images and settings. Photos already saved to your gallery stay. " +
            "This can't be undone.",
        confirmLabel = "Delete everything",
        tone = DialogTone.Destructive,
        onConfirm = onConfirm,
        onDismiss = onDismiss
    )
}

/** "What leaves your phone": a paper receipt with a dashed-rule ledger. */
@Composable
private fun Receipt(ledger: List<Ledger>, modifier: Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .background(CalotypeColor.Paper, RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
            .padding(start = 16.dp, end = 16.dp, top = 15.dp, bottom = 20.dp)
    ) {
        Text(
            "WHAT LEAVES YOUR PHONE",
            style = CalotypeType.Readout12Regular.copy(letterSpacing = 0.96.sp),
            color = CalotypeColor.TextDisabled
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Nothing, unless you turn it on.",
            style = CalotypeType.Text20Semibold,
            color = Ink,
            modifier = Modifier.semantics {
                heading()
            }
        )
        Spacer(Modifier.height(10.dp))
        for (line in ledger) {
            DashedRule()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().height(31.dp).semantics(mergeDescendants = true) {
                }
            ) {
                Text(line.what, style = CalotypeType.Text13Regular, color = Ink, modifier = Modifier.weight(1f))
                Text(line.answer, style = CalotypeType.Readout12Semibold, color = if (line.stays) OnPhone else CalotypeColor.TextDisabled)
            }
        }
    }
}

@Composable
private fun DashedRule() {
    Canvas(Modifier.fillMaxWidth().height(1.dp)) {
        drawLine(
            Rule,
            Offset.Zero,
            Offset(size.width, 0f),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
        )
    }
}

@Composable
private fun LinkRow(label: String, color: Color, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 14.dp, end = 14.dp)
    ) {
        Text(label, style = CalotypeType.Text14Regular, color = color, modifier = Modifier.weight(1f))
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.size(16.dp)
        )
    }
}
