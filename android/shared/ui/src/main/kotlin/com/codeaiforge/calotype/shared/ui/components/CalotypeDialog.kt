// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget

/** Figma scrim/72 behind a dialog. */
private const val SCRIM_ALPHA = 0.72f

/**
 * Figma: Components / Dialog (node 17:119). Only for what cannot be undone; recoverable actions
 * use [UndoSnackbar]. Equal-width buttons, Cancel left, confirm right.
 */
@Composable
fun CalotypeDialog(
    title: String,
    body: String,
    confirmLabel: String,
    tone: DialogTone,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    cancelLabel: String = "Cancel"
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        (LocalView.current.parent as? DialogWindowProvider)?.window?.setDimAmount(SCRIM_ALPHA)
        DialogCard(title, body, confirmLabel, tone, onConfirm, onDismiss, cancelLabel)
    }
}

/** The dialog's card on its own, for screenshots and previews. */
@Composable
fun DialogCard(
    title: String,
    body: String,
    confirmLabel: String,
    tone: DialogTone,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    cancelLabel: String = "Cancel"
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
        Modifier
            .width(326.dp)
            .background(CalotypeColor.Surface2, RoundedCornerShape(CalotypeRadius.R28))
            .padding(24.dp)
            .semantics { paneTitle = title }
    ) {
        Text(title, style = CalotypeType.Text20Semibold, color = CalotypeColor.TextPrimary, modifier = Modifier.semantics { heading() })
        Text(body, style = CalotypeType.Text14Regular.copy(lineHeight = 21.sp), color = CalotypeColor.TextBody)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
            val shape = RoundedCornerShape(CalotypeRadius.R24)
            DialogButton(
                cancelLabel,
                CalotypeColor.TextPrimary,
                Modifier.weight(1f).border(1.dp, CalotypeColor.BorderStrong, shape),
                onDismiss
            )
            val (fill, ink) =
                when (tone) {
                    DialogTone.Neutral -> CalotypeColor.AccentDefault to CalotypeColor.BgCanvas
                    DialogTone.Destructive -> CalotypeColor.StatusDanger to CalotypeColor.White
                }
            DialogButton(confirmLabel, ink, Modifier.weight(1f).background(fill, shape), onConfirm)
        }
    }
}

@Composable
private fun DialogButton(label: String, ink: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        // No side padding: like Figma, a long label may use the whole width. At large font sizes it
        // wraps and the button grows rather than cutting the label off.
        modifier = modifier.heightIn(min = MinTouchTarget).clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp)
    ) {
        Text(label, style = CalotypeType.Text14Semibold, color = ink, textAlign = TextAlign.Center)
    }
}

@Preview
@Composable
private fun DialogPreview() = CalotypeTheme {
    DialogCard("Delete all app data?", "Photos already saved to your gallery stay.", "Delete everything", DialogTone.Destructive, {}, {})
}
