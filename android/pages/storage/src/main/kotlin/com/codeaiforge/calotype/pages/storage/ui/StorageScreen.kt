// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.storage.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.entities.burst.api.KeepPeriod
import com.codeaiforge.calotype.shared.ui.components.CalotypeDialog
import com.codeaiforge.calotype.shared.ui.components.DialogTone
import com.codeaiforge.calotype.shared.ui.components.PageTopBar
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget

/** An irreversible step waiting for its one confirmation (Figma confirmation rule). */
private class Confirm(val title: String, val body: String, val go: () -> Unit)

private const val CANT_UNDO = "This can’t be undone."

/**
 * Screen 28, Storage (Figma node 37:303): how much the kept raw frames take, how long they are
 * kept, the largest with Free, and Free all. Finished photos are never deleted here. Freeing
 * frames, or a shorter period that would delete some at once, asks once; nothing else does.
 */
@Composable
fun StorageScreen(state: StorageState, actions: StorageActions) {
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    Column(Modifier.fillMaxSize().background(CalotypeColor.BgCanvas)) {
        PageTopBar("Storage", actions.onBack)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(8.dp))
            UsageSummary(state.usage)
            Spacer(Modifier.height(24.dp))
            PeriodChooser(state.period) { p ->
                val n = state.expiring[p] ?: 0
                if (n == 0) {
                    actions.onPeriod(p)
                } else {
                    confirm = periodConfirm(p, n) { actions.onPeriod(p) }
                }
            }
            if (state.largest.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                SectionHeader("Largest")
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.largest.forEach { row -> KeptRowItem(row) { confirm = freeOneConfirm(row) { actions.onFree(row.key) } } }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        if (state.usage.photos > 0) {
            FreeAllButton(
                "Free all ${state.usage.size}",
                Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp)
            ) { confirm = freeAllConfirm(state.usage, actions.onFreeAll) }
        } else {
            Spacer(Modifier.navigationBarsPadding())
        }
    }
    confirm?.let { c ->
        CalotypeDialog(
            title = c.title,
            body = c.body,
            confirmLabel = "Delete frames",
            tone = DialogTone.Destructive,
            onConfirm = {
                confirm = null
                c.go()
            },
            onDismiss = { confirm = null }
        )
    }
}

private fun periodConfirm(p: KeepPeriod, n: Int, go: () -> Unit) = Confirm(
    "Keep raw frames for ${p.label.lowercase()}?",
    "The raw frames of ${photosLabel(n)} are older than that and are deleted now. " +
        "The finished photos stay, but they can no longer be re-developed. $CANT_UNDO",
    go
)

private fun freeOneConfirm(row: KeptRow, go: () -> Unit) = Confirm(
    "Delete this photo’s raw frames?",
    "Frees ${row.size}. The finished photo stays, but it can no longer be re-developed. $CANT_UNDO",
    go
)

private fun freeAllConfirm(state: StorageUsage, go: () -> Unit) = Confirm(
    "Delete kept raw frames?",
    "Frees ${state.size}. Your finished photos stay, but " +
        "${if (state.photos == 1) "this photo" else "these ${state.photos} photos"} can no longer be re-developed. $CANT_UNDO",
    go
)

/** Figma: "Free all 2.1 GB" (node 37:351), a 48 dp outlined pill in danger text. */
@Composable
private fun FreeAllButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        modifier
            .fillMaxWidth()
            .height(MinTouchTarget)
            .border(1.dp, CalotypeColor.BorderStrong, RoundedCornerShape(CalotypeRadius.R24))
            .clickable(role = Role.Button, onClick = onClick)
    ) { Text(label, style = CalotypeType.Text15Semibold, color = CalotypeColor.DangerText) }
}
