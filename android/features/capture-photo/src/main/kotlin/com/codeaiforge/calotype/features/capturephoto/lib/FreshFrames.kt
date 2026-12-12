// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.lib

import com.codeaiforge.calotype.shared.camera.FrameRing
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Empties the zero-shutter-lag ring and waits until it holds [ring]'s capacity of new frames, or
 * [timeoutMs] has passed (a capture still holding the RAW stream, a slow night exposure).
 * Every frame left afterwards arrived after this call: the self-timer's photo is of the moment
 * the countdown ended, not of the seconds before it. Returns the frames now held.
 */
internal suspend fun <T : AutoCloseable> awaitFreshFrames(ring: FrameRing<T>, timeoutMs: Long): Int {
    ring.clear()
    return withTimeoutOrNull(timeoutMs) { ring.count.first { it >= ring.capacity } } ?: ring.count.value
}
