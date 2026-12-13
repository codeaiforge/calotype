// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.shutterbar

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.core.app.ApplicationProvider
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.widgets.shutterbar.api.ShutterBar
import com.codeaiforge.calotype.widgets.shutterbar.api.SteadyLatch
import com.codeaiforge.calotype.widgets.shutterbar.api.rememberShownFill
import com.codeaiforge.calotype.widgets.shutterbar.api.steadyText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #102: the steadiness arc is a state for TalkBack, never a live region, and does not animate when animations are off. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class SteadinessA11yTest {
    private companion object {
        const val HALF_EASE_MS = 75L
    }

    @get:Rule val compose = createComposeRule()

    private fun state(text: String?) = SemanticsMatcher("state is $text") {
        it.config.getOrNull(SemanticsProperties.StateDescription) == text
    }

    private fun setScale(scale: Float) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
    }

    @Test
    fun theStateIsSteadyOrHoldStill() {
        assertEquals("Steady", steadyText(true))
        assertEquals("Hold still", steadyText(false))
        compose.setContent { CalotypeTheme { ShutterBar(enabled = true, status = null, onShutter = {}, steadiness = 0.2f) } }
        compose.onNodeWithContentDescription("Take photo").assert(state("Hold still"))
    }

    @Test
    fun withoutAGyroscopeThereIsNoState() {
        compose.setContent { CalotypeTheme { ShutterBar(enabled = true, status = null, onShutter = {}) } }
        compose.onNodeWithContentDescription("Take photo").assert(state(null))
    }

    @Test
    fun theStateIsNotALiveRegion() {
        compose.setContent { CalotypeTheme { ShutterBar(enabled = true, status = null, onShutter = {}, steadiness = 1f) } }
        compose.onNodeWithContentDescription("Take photo")
            .assert(state("Steady"))
            .assert(SemanticsMatcher("no live region") { it.config.getOrNull(SemanticsProperties.LiveRegion) == null })
    }

    @Test
    fun aFlickerAroundTheThresholdDoesNotChangeTheState() {
        var fill by mutableFloatStateOf(1f)
        compose.setContent { CalotypeTheme { ShutterBar(enabled = true, status = null, onShutter = {}, steadiness = fill) } }
        compose.onNodeWithContentDescription("Take photo").assert(state("Steady"))
        for (f in listOf(0.85f, 0.95f, 0.8f, 0.92f, 0.75f)) {
            fill = f
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Take photo").assert(state("Steady"))
        }
    }

    @Test
    fun withAnimationsOffTheArcShowsTheFillAfterOneFrame() {
        setScale(0f)
        var fill by mutableFloatStateOf(0f)
        var shown = -1f
        compose.mainClock.autoAdvance = false
        compose.setContent { shown = rememberShownFill(fill) }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnUiThread {
            fill = 1f
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(1f, shown, 0f)
    }

    @Test
    fun withAnimationsOnTheArcEasesTowardsTheFill() {
        setScale(1f)
        var fill by mutableFloatStateOf(0f)
        var shown = -1f
        compose.mainClock.autoAdvance = false
        compose.setContent { shown = rememberShownFill(fill) }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnUiThread {
            fill = 1f
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(HALF_EASE_MS)
        assertTrue("eased, not jumped: $shown", shown > 0f && shown < 1f)
    }

    @Test
    fun hysteresisSteadyFromNinetyBackBelowSeventy() {
        val later = 10_000L
        val steady = SteadyLatch.start(0.95f, 0)
        assertTrue(steady.steady)
        assertTrue(steady.update(0.75f, later).steady)
        assertFalse(steady.update(0.69f, later).steady)
        val still = SteadyLatch.start(0.1f, 0)
        assertFalse(still.update(0.85f, later).steady)
        assertTrue(still.update(0.9f, later).steady)
    }

    @Test
    fun aStateStaysAtLeastASecond() {
        // Started at once (the first reading), flips to "Hold still" at t = 0; then the hold applies.
        val held = SteadyLatch.start(1f, 0).update(0.1f, 0)
        assertFalse(held.steady)
        assertFalse(held.update(1f, 500).steady)
        assertEquals(500L, held.waitMs(1f, 500))
        assertTrue(held.update(1f, 1_000).steady)
        assertEquals(0L, held.waitMs(0.1f, 500))
    }
}
