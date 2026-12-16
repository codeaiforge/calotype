// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FaceFramesTest {
    private val eps = 1e-5f

    @Test
    fun the_main_face_is_the_largest() {
        val small = Face(0.1f, 0.1f, 0.2f, 0.2f, 0.99f)
        val large = Face(0.4f, 0.4f, 0.8f, 0.9f, 0.6f)
        assertEquals(large, mainFace(listOf(small, large)))
        assertNull(mainFace(emptyList()))
    }

    @Test
    fun the_crop_is_twice_the_face_around_its_centre_and_inside_the_photo() {
        val r = cropRegion(Face(0.4f, 0.3f, 0.6f, 0.5f, 0.9f))
        assertBox(listOf(0.3f, 0.2f, 0.7f, 0.6f), r)
        val edge = cropRegion(Face(0.0f, 0.8f, 0.3f, 1.0f, 0.9f))
        assertBox(listOf(0f, 0.7f, 0.45f, 1f), edge)
    }

    private fun assertBox(want: List<Float>, b: Face) =
        want.zip(listOf(b.x0, b.y0, b.x1, b.y1)).forEach { (w, g) -> assertEquals(w, g, eps) }

    @Test
    fun the_face_and_its_eyes_move_into_the_crop() {
        val face = Face(0.4f, 0.3f, 0.6f, 0.5f, 0.9f, rightEye = 0.45f to 0.35f, leftEye = 0.55f to 0.35f)
        val f = inCrop(face, cropRegion(face))
        assertEquals(0.25f, f.x0, eps)
        assertEquals(0.75f, f.y1, eps)
        assertEquals(0.375f, f.rightEye!!.first, eps)
        assertEquals(0.375f, f.leftEye!!.second, eps)
    }
}
