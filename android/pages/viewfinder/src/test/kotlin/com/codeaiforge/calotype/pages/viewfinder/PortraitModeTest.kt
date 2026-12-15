// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder

import android.net.Uri
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.features.capturephoto.api.CaptureStatus
import com.codeaiforge.calotype.pages.viewfinder.ui.modes
import com.codeaiforge.calotype.pages.viewfinder.ui.shutterStatus
import com.codeaiforge.calotype.pages.viewfinder.ui.statusText
import com.codeaiforge.calotype.shared.camera.Facing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #78, Figma 38:575: Portrait in the mode strip, the footer under the shutter, the no-person message. */
@RunWith(RobolectricTestRunner::class)
class PortraitModeTest {
    private fun saved(noPerson: Boolean) = CaptureStatus.Saved(Photo("CALOTYPE_20261215_100000_000"), Uri.EMPTY, 8, 1_500, noPerson)

    private fun status(status: CaptureStatus, portrait: Boolean) =
        shutterStatus(counting = false, status = status, facing = Facing.Back, focusSet = false, waits = false, portrait = portrait)

    @Test
    fun modesIncludePortraitOnBothCameras() {
        assertEquals(listOf("Photo", "Portrait", "Assist"), modes(gyroscope = true, back = false))
        assertEquals(listOf("Photo", "Night", "Portrait", "Assist"), modes(gyroscope = true, back = true))
        assertEquals(listOf("Photo", "Portrait", "Assist"), modes(gyroscope = false, back = true))
    }

    @Test
    fun footerShowsHonestText() {
        assertEquals("Blur around people · the subject is never changed", status(CaptureStatus.Idle, portrait = true))
        // After an ordinary save the footer stays; in Photo there is none.
        assertEquals("Blur around people · the subject is never changed", status(saved(noPerson = false), portrait = true))
        assertNull(status(CaptureStatus.Idle, portrait = false))
    }

    @Test
    fun noPersonMessageShown() {
        assertEquals("No person found — saved without blur", statusText(saved(noPerson = true)))
        assertEquals("No person found — saved without blur", status(saved(noPerson = true), portrait = true))
        assertEquals("Saved · 8 frames merged · 1.5 s", statusText(saved(noPerson = false)))
    }
}
