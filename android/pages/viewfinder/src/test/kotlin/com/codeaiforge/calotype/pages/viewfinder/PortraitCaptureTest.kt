// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder

import androidx.test.core.app.ApplicationProvider
import com.codeaiforge.calotype.pages.viewfinder.ui.PortraitBlur
import com.codeaiforge.calotype.pages.viewfinder.ui.shotF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #78: only Portrait carries the slider's f-number; every other mode passes null. */
@RunWith(RobolectricTestRunner::class)
class PortraitCaptureTest {
    @Test
    fun onlyPortraitPassesTheFNumber() {
        val blur = PortraitBlur(ApplicationProvider.getApplicationContext())
        blur.choose(2f)
        assertEquals(2f, blur.shotF(portrait = true))
        assertNull(blur.shotF(portrait = false))
    }

    @Test
    fun theSliderStartsAtF28() {
        assertEquals(2.8f, PortraitBlur(ApplicationProvider.getApplicationContext()).fNumber, 0f)
    }
}
