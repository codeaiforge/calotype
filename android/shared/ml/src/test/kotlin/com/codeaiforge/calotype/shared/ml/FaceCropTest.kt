// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import org.junit.Assert.assertEquals
import org.junit.Test

class FaceCropTest {
    @Test
    fun crop_is_centred_square_and_one_and_a_half_times_the_box() {
        // A 100 × 80 px box at (50, 40) in a 400 × 400 image, eyes level.
        val face = Face(0.125f, 0.1f, 0.375f, 0.3f, 0.9f, 0.2f to 0.15f, 0.3f to 0.15f)
        val crop = FaceCrop.of(face, 400, 400)
        assertEquals(100f, crop.cx, 1e-3f)
        assertEquals(80f, crop.cy, 1e-3f)
        assertEquals(150f, crop.side, 1e-3f)
        assertEquals(0f, crop.angle, 1e-6f)
        val (x, y) = crop.toImage(0f, 0f)
        assertEquals(25f, x, 1e-3f)
        assertEquals(5f, y, 1e-3f)
    }

    @Test
    fun a_tilted_head_is_turned_so_the_eyes_are_level() {
        // Eyes on a 45° line: the crop's horizontal axis follows them.
        val face = Face(0.4f, 0.4f, 0.6f, 0.6f, 0.9f, 0.45f to 0.45f, 0.55f to 0.55f)
        val crop = FaceCrop.of(face, 100, 100)
        assertEquals(Math.PI.toFloat() / 4, crop.angle, 1e-5f)
        val (x, y) = crop.toImage(256f, 128f) // middle of the crop's right edge
        assertEquals(x - 50f, y - 50f, 1e-3f)
    }

    @Test
    fun the_tensor_is_rgb_in_zero_to_one() {
        val image = RgbImage(4, 4, ByteArray(4 * 4 * 3) { 0xFF.toByte() })
        val tensor = cropTensor(image, FaceCrop(2f, 2f, 4f, 0f))
        assertEquals(256 * 256 * 3, tensor.size)
        assertEquals(1f, tensor.min(), 1e-6f)
    }
}
