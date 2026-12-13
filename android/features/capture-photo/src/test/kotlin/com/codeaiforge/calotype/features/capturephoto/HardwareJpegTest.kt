// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto

import com.codeaiforge.calotype.features.capturephoto.config.HARDWARE_JPEG
import com.codeaiforge.calotype.features.capturephoto.lib.declineOnError
import com.codeaiforge.calotype.features.capturephoto.lib.fidelity
import com.codeaiforge.calotype.features.capturephoto.lib.hardwareJpegOn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.calotype_ffi.JpegOutcome

/** #112: the camera's JPEG encoder stays off unless asked for, and the comparison's numbers. */
class HardwareJpegTest {
    @Test
    fun off_by_default_until_measured() {
        assertFalse(HARDWARE_JPEG)
        assertFalse(hardwareJpegOn(constant = false, debug = true, switchFile = false))
        // The debug switch file never turns it on in a release build.
        assertFalse(hardwareJpegOn(constant = false, debug = false, switchFile = true))
        assertTrue(hardwareJpegOn(constant = false, debug = true, switchFile = true))
        assertTrue(hardwareJpegOn(constant = true, debug = false, switchFile = false))
    }

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun identical_images_have_infinite_psnr_and_no_error() {
        val px = IntArray(4) { rgb(it * 10, 20, 30) }
        val f = fidelity(px, px.copyOf())
        assertEquals(Double.POSITIVE_INFINITY, f.psnrDb, 0.0)
        assertEquals(0, f.maxError)
        assertEquals(0.0, f.meanError, 0.0)
    }

    @Test
    fun psnr_and_errors_count_every_channel_and_ignore_alpha() {
        val a = intArrayOf(rgb(100, 100, 100), rgb(0, 0, 0))
        // One channel off by 6 in six samples: MSE 6, mean error 1; alpha differs and does not count.
        val b = intArrayOf(rgb(100, 106, 100) and 0x00FFFFFF, rgb(0, 0, 0))
        val f = fidelity(a, b)
        assertEquals(6, f.maxError)
        assertEquals(1.0, f.meanError, 1e-9)
        assertEquals(10 * kotlin.math.log10(255.0 * 255.0 / 6.0), f.psnrDb, 1e-9)
        assertEquals("PSNR 40.35 dB, max error 6, mean error 1.000", f.toString())
    }

    @Test
    fun camera_side_errors_decline_instead_of_reaching_the_core() {
        val ok = JpegOutcome.Declined("size")
        assertSame(ok, declineOnError { ok })
        val failed = declineOnError { throw IllegalArgumentException("bad planes") }
        assertEquals(JpegOutcome.Declined("camera encoder error: IllegalArgumentException: bad planes"), failed)
        val interrupted = declineOnError { throw InterruptedException("stop") }
        assertTrue(interrupted is JpegOutcome.Declined)
        assertTrue("the interrupt is kept", Thread.interrupted())
    }
}
