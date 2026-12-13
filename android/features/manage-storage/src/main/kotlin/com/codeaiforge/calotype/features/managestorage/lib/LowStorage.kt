// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.managestorage.lib

private const val MB = 1024L * 1024L

/** A finished photo: about 5 MB (Ultra HDR JPEG with its record), measured on the reference phone. */
internal const val PHOTO_BYTES = 5 * MB

/** One kept raw burst: 12 frames, 119 MB, from the app's "kept 12 frames, 119 MB" log (ADR-0011). */
internal const val KEPT_BURST_BYTES = 119 * MB

/** What one more shot adds to storage: the photo and the burst kept for re-developing. */
internal const val BYTES_PER_SHOT = PHOTO_BYTES + KEPT_BURST_BYTES

/** The alert shows when less than this many more shots fit (about 1.2 GB, as Figma's screen 10). */
internal const val WARN_BELOW_SHOTS = 10

/** How many more shots (photo and kept burst) fit in [freeBytes]. */
internal fun shotsLeft(freeBytes: Long): Long = (freeBytes / BYTES_PER_SHOT).coerceAtLeast(0)

/** After "Not now", the alert comes back when fewer than this many shots fit. */
internal const val URGENT_BELOW_SHOTS = 3

/** Less room than [WARN_BELOW_SHOTS] shots need. */
internal fun storageIsLow(freeBytes: Long): Boolean = shotsLeft(freeBytes) < WARN_BELOW_SHOTS

/** 0 enough room, 1 low, 2 urgent (under [URGENT_BELOW_SHOTS] shots). */
internal fun alertLevel(freeBytes: Long): Int = when {
    shotsLeft(freeBytes) < URGENT_BELOW_SHOTS -> 2
    storageIsLow(freeBytes) -> 1
    else -> 0
}

/** The alert shows when the level is above the one the user dismissed (0 when not dismissed). */
internal fun alertShows(freeBytes: Long, dismissedLevel: Int): Boolean = alertLevel(freeBytes) > dismissedLevel
