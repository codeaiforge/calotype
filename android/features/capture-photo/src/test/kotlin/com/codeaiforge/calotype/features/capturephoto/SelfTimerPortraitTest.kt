// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto

import com.codeaiforge.calotype.features.capturephoto.api.SelfTimerCapture
import com.codeaiforge.calotype.features.capturephoto.api.TimerShot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #78: the self-timer passes Portrait's f-number on to the shot, and a cancelled countdown shoots nothing. */
class SelfTimerPortraitTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val taken = mutableListOf<Float?>()

    private val shot =
        object : TimerShot {
            override suspend fun awaitFreshFrames() = Unit

            override fun take(portrait: Float?): Boolean {
                synchronized(taken) { taken += portrait }
                return true
            }
        }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun shutterWithoutTimerForwardsPortrait() {
        val timer = SelfTimerCapture(shot, scope)
        timer.shutter(0, 2f) {}
        timer.shutter(0) {}
        assertEquals(listOf<Float?>(2f, null), taken)
    }

    @Test
    fun startForwardsPortraitAfterTheCountdown() = runBlocking {
        val timer = SelfTimerCapture(shot, scope)
        var done = false
        timer.start(1, 1.4f) { done = true }
        withTimeout(5_000) { while (!done) kotlinx.coroutines.delay(20) }
        assertEquals(listOf<Float?>(1.4f), taken)
    }

    @Test
    fun aCancelledCountdownTakesNothing() = runBlocking {
        val timer = SelfTimerCapture(shot, scope)
        timer.start(1, 2.8f)
        timer.cancel()
        kotlinx.coroutines.delay(1_500)
        assertTrue(taken.isEmpty())
    }
}
