// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto

import com.codeaiforge.calotype.features.capturephoto.lib.awaitFreshFrames
import com.codeaiforge.calotype.shared.camera.FrameRing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The self-timer's frames come from after the countdown, never from the ring before it (#72). */
class FreshFramesTest {
    private class Frame(val at: Int) : AutoCloseable {
        var closed = false

        override fun close() {
            closed = true
        }
    }

    @Test
    fun frames_from_before_the_countdown_ended_are_dropped_and_the_ring_refills() = runBlocking {
        val ring = FrameRing<Frame>(4)
        val before = (0 until 4).map { Frame(it) }.onEach(ring::add)
        val waiting = async(Dispatchers.Default) { awaitFreshFrames(ring, timeoutMs = 5_000) }
        // The camera keeps delivering; the first new frame arrives once the ring is emptied.
        while (ring.count.value != 0) delay(1)
        launch(Dispatchers.Default) { (10 until 14).forEach { ring.add(Frame(it)) } }
        assertEquals(4, waiting.await())
        assertTrue("every older frame is released", before.all { it.closed })
        assertTrue("only new frames are handed over", ring.takeAll().all { it.at >= 10 })
    }

    @Test
    fun a_stalled_stream_gives_up_after_the_timeout_with_what_it_has() = runBlocking {
        val ring = FrameRing<Frame>(4)
        repeat(4) { ring.add(Frame(it)) }
        assertEquals(0, awaitFreshFrames(ring, timeoutMs = 50))
    }
}
