// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameRingTest {
    private class Frame(val id: Int) : AutoCloseable {
        var closed = false

        override fun close() {
            closed = true
        }
    }

    @Test
    fun keeps_newest_frames_and_closes_the_evicted_ones() {
        val ring = FrameRing<Frame>(3)
        val frames = (1..5).map(::Frame)
        frames.forEach(ring::add)
        assertEquals(3, ring.count.value)
        assertTrue(frames[0].closed && frames[1].closed)
        val taken = ring.takeAll()
        assertEquals(listOf(3, 4, 5), taken.map { it.id })
        assertTrue(taken.none { it.closed })
        assertEquals(0, ring.count.value)
    }

    @Test
    fun clear_closes_everything() {
        val ring = FrameRing<Frame>(4)
        val frames = (1..2).map(::Frame)
        frames.forEach(ring::add)
        ring.clear()
        assertTrue(frames.all { it.closed })
        assertEquals(0, ring.count.value)
    }
}
