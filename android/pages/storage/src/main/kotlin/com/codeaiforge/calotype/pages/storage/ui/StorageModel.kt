// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.storage.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import com.codeaiforge.calotype.entities.burst.api.KeepPeriod

/** One photo's kept raw frames: its key, when it was taken, "15 frames", "180 MB", thumbnail. */
class KeptRow(val key: String, val title: String, val frames: Int, val size: String, val thumbnail: @Composable () -> ImageBitmap?)

/** How much the kept raw frames take, and the phone's storage bar. */
class StorageUsage(
    /** All kept raw frames, "2.1 GB". */
    val size: String,
    val photos: Int,
    /** Free space on the phone, "1.2 GB". */
    val freeOnPhone: String,
    /** Shares of the phone's storage (0..1) used by other apps and by kept raw frames. */
    val otherShare: Float,
    val keptShare: Float
)

/** What screen 28 shows. */
class StorageState(
    val usage: StorageUsage,
    val period: KeepPeriod,
    /** How many photos' frames each period would delete at once (only shorter periods have any). */
    val expiring: Map<KeepPeriod, Int>,
    /** The largest kept bursts, largest first. */
    val largest: List<KeptRow>
)

/** What screen 28's buttons do. */
class StorageActions(val onBack: () -> Unit, val onPeriod: (KeepPeriod) -> Unit, val onFree: (String) -> Unit, val onFreeAll: () -> Unit)

/** "1 photo", "41 photos". */
internal fun photosLabel(n: Int) = if (n == 1) "1 photo" else "$n photos"
