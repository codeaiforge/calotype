// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.managestorage.api

import android.os.StatFs
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codeaiforge.calotype.entities.burst.api.KeptBursts
import com.codeaiforge.calotype.features.managestorage.lib.alertLevel
import com.codeaiforge.calotype.features.managestorage.lib.alertShows
import com.codeaiforge.calotype.features.managestorage.lib.shotsLeft
import com.codeaiforge.calotype.shared.ui.components.CalotypeDialog
import com.codeaiforge.calotype.shared.ui.components.DialogTone
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val STORAGE_TITLE = "Storage almost full"
const val STORAGE_DISMISS = "Not now"
const val FREE_DIALOG_TITLE = "Delete kept raw frames?"
const val FREE_DIALOG_CONFIRM = "Delete frames"

private const val PERCENT = 100

/** The phone's storage and the kept raw frames in it, in bytes. */
data class StorageAlertState(val freeBytes: Long, val totalBytes: Long, val keptBytes: Long, val keptPhotos: Int)

/**
 * Screen 10's storage alert and screen 21's confirmation (Figma nodes 7:104, 17:262): shown over
 * the viewfinder when less than about ten shots (a photo and its kept raw burst) fit, and it
 * offers freeing the kept raw frames through [KeptBursts]. Re-checked when the screen starts and
 * whenever [refreshKey] changes (after each saved photo). "Not now" hides it until the app restarts.
 */
@Composable
fun StorageAlert(refreshKey: Any?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val kept = remember { KeptBursts.of(context.filesDir) }
    var freed by remember { mutableIntStateOf(0) }
    // The level the user said "Not now" at (until the app restarts); a worse level shows it again.
    var dismissedLevel by remember { mutableIntStateOf(0) }
    var confirming by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val state by produceState<StorageAlertState?>(null, refreshKey, freed) {
        value =
            withContext(Dispatchers.IO) {
                val disk = StatFs(context.filesDir.path)
                val all = kept.all()
                StorageAlertState(disk.availableBytes, disk.totalBytes, all.sumOf { it.bytes }, all.size)
            }
    }
    val shown = state?.let { alertShows(it.freeBytes, dismissedLevel) } == true
    // The destructive dialog must not come back unasked when the sheet returns.
    LaunchedEffect(shown) { if (!shown) confirming = false }
    val now = state?.takeIf { shown } ?: return
    StorageAlertSheet(now, onFree = { confirming = true }, onDismiss = { dismissedLevel = alertLevel(now.freeBytes) }, modifier)
    if (confirming) {
        FreeKeptFramesDialog(
            now,
            onConfirm = {
                confirming = false
                scope.launch {
                    withContext(Dispatchers.IO) { kept.deleteAll() }
                    freed++
                }
            },
            onDismiss = { confirming = false }
        )
    }
}

/** Screen 21: confirms deleting every kept raw burst; the photos in the gallery stay. */
@Composable
fun FreeKeptFramesDialog(state: StorageAlertState, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val size = Formatter.formatShortFileSize(LocalContext.current, state.keptBytes)
    CalotypeDialog(
        title = FREE_DIALOG_TITLE,
        body = "Frees $size. Your finished photos stay, but these ${photos(state.keptPhotos)} can no longer be re-developed. " +
            "This can’t be undone.",
        confirmLabel = FREE_DIALOG_CONFIRM,
        tone = DialogTone.Destructive,
        onConfirm = onConfirm,
        onDismiss = onDismiss
    )
}

private fun photos(n: Int) = if (n == 1) "1 photo" else "$n photos"

/** The sheet on its own (Figma node 7:104), for screenshots: 24 dp top corners, handle, bar, two buttons. */
@Composable
fun StorageAlertSheet(state: StorageAlertState, onFree: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val free = Formatter.formatShortFileSize(context, state.freeBytes)
    val kept = Formatter.formatShortFileSize(context, state.keptBytes)
    val more = shotsLeft(state.freeBytes).let { if (it == 1L) "1 more photo" else "$it more photos" }
    val hasKept = state.keptBytes > 0
    Column(
        modifier
            .fillMaxWidth()
            .background(CalotypeColor.Surface1, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 16.dp)
            .semantics {
                paneTitle = STORAGE_TITLE
                liveRegion = LiveRegionMode.Polite
            }
    ) {
        val handle = Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp)
        Box(handle.background(CalotypeColor.BorderStrong, RoundedCornerShape(CalotypeRadius.R2)))
        Spacer(Modifier.height(16.dp))
        Text(
            STORAGE_TITLE,
            style = CalotypeType.Text18Semibold,
            color = CalotypeColor.TextPrimary,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(Modifier.height(8.dp))
        val body = "$free left, about $more." + if (hasKept) " Kept raw frames use $kept. Deleting them keeps your finished photos." else ""
        Text(body, style = CalotypeType.Text13Regular.copy(lineHeight = 18.85.sp), color = CalotypeColor.TextBody)
        if (hasKept) {
            Spacer(Modifier.height(16.dp))
            UsageBar(state)
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (hasKept) {
                SheetButton("Free $kept", Modifier.weight(WIDE).background(CalotypeColor.AccentDefault, PILL), onFree, filled = true)
            }
            SheetButton(STORAGE_DISMISS, Modifier.weight(NARROW).border(1.dp, CalotypeColor.BorderStrong, PILL), onDismiss, filled = false)
        }
    }
}

/** Figma buttons 175 and 165 wide. */
private const val WIDE = 175f
private const val NARROW = 165f
private val PILL = RoundedCornerShape(CalotypeRadius.R24)

@Composable
private fun SheetButton(label: String, modifier: Modifier, onClick: () -> Unit, filled: Boolean) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        modifier
            .heightIn(min = MinTouchTarget)
            .clip(PILL)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp)
    ) {
        Text(
            label,
            style = if (filled) CalotypeType.Text14Semibold else CalotypeType.Text14Regular,
            color = if (filled) CalotypeColor.BgCanvas else CalotypeColor.TextPrimary,
            textAlign = TextAlign.Center
        )
    }
}

/** The phone's storage bar and its legend (Figma nodes 7:108–7:112). */
@Composable
private fun UsageBar(state: StorageAlertState) {
    val total = state.totalBytes.coerceAtLeast(1).toFloat()
    val kept = (state.keptBytes / total).coerceIn(0f, 1f)
    val other = ((state.totalBytes - state.freeBytes - state.keptBytes) / total).coerceIn(0f, 1f)
    val used = ((other + kept) * PERCENT).roundToInt()
    Column(
        Modifier.clearAndSetSemantics {
            contentDescription = "Storage: $used percent used, kept raw frames ${(kept * PERCENT).roundToInt()} percent"
        },
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(CalotypeColor.BorderDefault)) {
            if (other > 0f) Spacer(Modifier.weight(other).height(8.dp).background(CalotypeColor.TextTertiary))
            if (kept > 0f) Spacer(Modifier.weight(kept).height(8.dp).background(CalotypeColor.AccentDefault))
            val rest = 1f - other - kept
            if (rest > 0f) Spacer(Modifier.weight(rest))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("■ Other", style = CalotypeType.Text11Regular, color = CalotypeColor.TextSecondary)
            Text("■ Kept raw frames", style = CalotypeType.Text11Regular, color = CalotypeColor.AccentDefault)
        }
    }
}
