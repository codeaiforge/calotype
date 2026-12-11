// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.storage.api

import android.content.Context
import android.os.StatFs
import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.codeaiforge.calotype.entities.burst.api.KeepPeriod
import com.codeaiforge.calotype.entities.burst.api.KeptBurst
import com.codeaiforge.calotype.entities.burst.api.KeptBursts
import com.codeaiforge.calotype.entities.burst.api.keepPeriod
import com.codeaiforge.calotype.entities.burst.api.pruneKept
import com.codeaiforge.calotype.entities.burst.api.setKeepPeriod
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.entities.photo.api.PhotoLibrary
import com.codeaiforge.calotype.pages.storage.ui.KeptRow
import com.codeaiforge.calotype.pages.storage.ui.StorageActions
import com.codeaiforge.calotype.pages.storage.ui.StorageScreen
import com.codeaiforge.calotype.pages.storage.ui.StorageState
import com.codeaiforge.calotype.pages.storage.ui.StorageUsage
import com.codeaiforge.calotype.shared.gl.decodeImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A 40 dp thumbnail at up to xxxhdpi, in px. */
private const val THUMB_SIDE = 160

/** How many of the largest kept bursts are listed (Figma node 37:325 shows five). */
private const val LARGEST = 5

/** The phone's storage, in bytes. */
private class Disk(val total: Long, val free: Long)

/**
 * Screen 28: the kept raw frames and how long they stay. Opening it deletes those past the chosen
 * period first; choosing a period saves it and applies it at once. Finished photos are never touched.
 */
@Composable
fun StoragePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val kept = remember { KeptBursts.of(context.filesDir) }
    var period by remember { mutableStateOf(keepPeriod(context)) }
    var bursts by remember { mutableStateOf<List<KeptBurst>?>(null) }
    var disk by remember { mutableStateOf(Disk(0, 0)) }
    var refresh by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(refresh) {
        val (b, d) =
            withContext(Dispatchers.IO) {
                pruneKept(context)
                kept.all() to StatFs(context.filesDir.path).let { Disk(it.totalBytes, it.availableBytes) }
            }
        disk = d
        bursts = b
    }
    fun act(block: () -> Unit) = scope.launch {
        withContext(Dispatchers.IO) { block() }
        refresh++
    }
    val all = bursts ?: return
    StorageScreen(
        storageState(context, all, period, disk),
        StorageActions(
            onBack = onBack,
            onPeriod = { p ->
                setKeepPeriod(context, p)
                period = p
                act { kept.prune(p) }
            },
            onFree = { name -> act { kept.delete(name) } },
            onFreeAll = { act { kept.deleteAll() } }
        )
    )
}

/** What screen 28 shows for [all] kept bursts. */
private fun storageState(context: Context, all: List<KeptBurst>, period: KeepPeriod, disk: Disk): StorageState {
    val keptBytes = all.sumOf { it.bytes }
    val total = disk.total.coerceAtLeast(1).toFloat()
    val now = System.currentTimeMillis()
    return StorageState(
        StorageUsage(
            size = Formatter.formatShortFileSize(context, keptBytes),
            photos = all.size,
            freeOnPhone = Formatter.formatShortFileSize(context, disk.free),
            otherShare = ((disk.total - disk.free - keptBytes) / total).coerceIn(0f, 1f),
            keptShare = (keptBytes / total).coerceIn(0f, 1f)
        ),
        period = period,
        expiring = KeepPeriod.entries.associateWith { p -> all.count { p.expired(it.keptAt, now) } },
        largest = all.sortedByDescending { it.bytes }.take(LARGEST).map { keptRow(context, it) }
    )
}

private fun keptRow(context: Context, b: KeptBurst): KeptRow {
    val photo = Photo(b.photo)
    return KeptRow(b.photo, photo.title, b.frames, Formatter.formatShortFileSize(context, b.bytes)) {
        val image by produceState<ImageBitmap?>(null, b.photo) {
            value =
                withContext(Dispatchers.IO) {
                    PhotoLibrary(context.applicationContext).jpeg(photo)?.let { decodeImage(context, it, THUMB_SIDE) }
                }
        }
        image
    }
}
