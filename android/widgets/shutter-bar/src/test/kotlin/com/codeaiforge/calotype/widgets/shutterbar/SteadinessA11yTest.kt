// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.shutterbar

import android.content.Context
import android.provider.Settings
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.core.app.ApplicationProvider
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.widgets.shutterbar.api.ShutterBar
import com.codeaiforge.calotype.widgets.shutterbar.api.animationsOff
import com.codeaiforge.calotype.widgets.shutterbar.api.steadyState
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
        assertEquals("Steady", steadyState(1f))
        assertEquals("Hold still", steadyState(0.3f))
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
    fun animationsOffMeansTheArcDoesNotAnimate() {
        var off = false
        setScale(0f)
        compose.setContent { off = animationsOff() }
        compose.waitForIdle()
        assertTrue(off)
    }

    @Test
    fun animationsOnByDefault() {
        setScale(1f)
        var off = true
        compose.setContent { off = animationsOff() }
        compose.waitForIdle()
        assertFalse(off)
    }
}
