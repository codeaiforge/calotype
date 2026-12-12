// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto

import com.codeaiforge.calotype.features.capturephoto.lib.holdStill
import com.codeaiforge.calotype.shared.camera.TakenFrames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #97: when frames after the press do not come, RAW resumes and the user is told. */
@RunWith(RobolectricTestRunner::class)
class HoldStillTest {
    private val calls = mutableListOf<String>()

    private fun run(take: suspend () -> TakenFrames) = runBlocking {
        holdStill(take, resumeRaw = { calls += "resume" }, failed = { calls += "failed" }, taken = { calls += "taken" })
    }

    @Test
    fun `a failed sequence resumes RAW and fails`() {
        run { error("camera gone") }
        assertEquals(listOf("resume", "failed"), calls)
    }

    @Test
    fun `no frames resumes RAW and fails`() {
        run { TakenFrames(emptyList(), emptyList(), null) }
        assertEquals(listOf("resume", "failed"), calls)
    }

    @Test
    fun `a cancelled sequence still resumes RAW`() {
        val thrown = runCatching { run { throw CancellationException("screen left") } }.exceptionOrNull()
        assertTrue(thrown is CancellationException)
        assertEquals(listOf("resume"), calls)
    }
}
