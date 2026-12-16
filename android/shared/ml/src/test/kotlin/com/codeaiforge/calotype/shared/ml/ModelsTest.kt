// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsTest {
    @Test
    fun blazeface_short_range_has_896_anchors() {
        val a = BlazeFaceShortRange.anchors
        assertEquals(896, a.size)
        assertEquals(1f / 32, a.first().first, 1e-6f) // 16×16 grid, first cell centre
        assertEquals(1f / 16, a.last().first.let { 1f - it }, 1e-6f) // 8×8 grid, last cell centre
    }

    @Test
    fun letterbox_keeps_aspect_and_maps_boxes_back() {
        // A 200×100 image in a 128 input: scale 0.64, 32 px of padding above and below.
        val image = RgbImage(200, 100, ByteArray(200 * 100 * 3) { 0x7F })
        val (tensor, p) = toTensor(image, 128, letterbox = true)
        assertEquals(0.64f, p.scale, 1e-6f)
        assertEquals(32f, p.offsetY, 1e-4f)
        assertEquals(-1f, tensor[0], 0f) // padding row is black
        // One confident anchor at the input's centre, 32 px square: x 0.375..0.625 of the image
        // (128 px wide), y 0.25..0.75 (64 px tall after the letterbox).
        val regressors = FloatArray(896 * 16)
        val scores = FloatArray(896) { -10f }
        val centre = BlazeFaceShortRange.anchors.indexOfFirst { it == (0.53125f to 0.53125f) }
        scores[centre] = 10f
        regressors[centre * 16 + 0] = -0.03125f * 128 // shift the anchor centre to 0.5
        regressors[centre * 16 + 1] = -0.03125f * 128
        regressors[centre * 16 + 2] = 32f
        regressors[centre * 16 + 3] = 32f
        val f = decodeFaces(regressors, scores, p).single()
        assertEquals(0.375f, f.x0, 1e-4f)
        assertEquals(0.625f, f.x1, 1e-4f)
        assertEquals(0.25f, f.y0, 1e-4f)
        assertEquals(0.75f, f.y1, 1e-4f)
    }

    @Test
    fun overlapping_faces_are_merged() {
        val a = Face(0.1f, 0.1f, 0.5f, 0.5f, 0.9f)
        assertEquals(1f, iou(a, a), 1e-6f)
        assertEquals(0f, iou(a, Face(0.6f, 0.6f, 0.9f, 0.9f, 0.8f)), 0f)
    }

    @Test
    fun skin_is_the_softmax_share_of_body_and_face_skin() {
        // Pixel 0: face skin dominates. Pixel 1: all classes equal, so skin is 2 of 6.
        val logits = floatArrayOf(-2f, -2f, 1f, 3f, -2f, -2f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f)
        val skin = skinProbability(logits)
        assertEquals(2, skin.size)
        val e = listOf(-2f, -2f, 1f, 3f, -2f, -2f).map { kotlin.math.exp(it) }
        assertEquals((e[2] + e[3]) / e.sum(), skin[0], 1e-6f)
        assertEquals(1f / 3, skin[1], 1e-6f)
    }

    @Test
    fun person_is_one_minus_the_background_and_far_accessories() {
        // Pixel 0: background dominates. Pixel 1: clothes dominate.
        val bg = listOf(4f, -2f, -2f, -2f, -2f, -2f)
        val clothes = listOf(-2f, -2f, -2f, -2f, 4f, -2f)
        val person = personProbability((bg + clothes).toFloatArray())
        assertEquals(2, person.size)
        // No face here, so the "others" share does not count as the person either.
        val e = bg.map { kotlin.math.exp(it) }
        assertEquals(1f - (e[0] + e[5]) / e.sum(), person[0], 1e-6f)
        assertTrue(person[0] < 0.05f)
        assertTrue(person[1] > 0.95f)
    }

    @Test
    fun accessories_count_as_the_person_only_close_around_the_face() {
        // 64×64: face skin in rows 30..44, cols 24..40. "Others" (glasses, or a treetop the
        // segmenter took for a hat) on the face's edge and far above it.
        val side = 64
        val face = listOf(-2f, -2f, -2f, 4f, -2f, -2f)
        val others = listOf(-2f, -2f, -2f, -2f, -2f, 4f)
        val bg = listOf(4f, -2f, -2f, -2f, -2f, -2f)
        val logits = FloatArray(side * side * SEGMENTER_CLASSES)
        for (y in 0 until side) {
            for (x in 0 until side) {
                val cls = when {
                    y in 30..44 && x in 24..40 -> face
                    y == 30 && x in 41..43 -> others // a glasses arm at the temple
                    y in 2..10 && x in 28..36 -> others // far above the head
                    else -> bg
                }
                cls.forEachIndexed { c, v -> logits[(y * side + x) * SEGMENTER_CLASSES + c] = v }
            }
        }
        val person = personProbability(logits)
        assertTrue("glasses arm next to the face is the person", person[30 * side + 42] > 0.9f)
        assertTrue("an accessory far from the face is background", person[5 * side + 32] < 0.05f)
    }

    @Test
    fun skin_and_person_come_from_one_run() {
        val logits = FloatArray(SEGMENTER_INPUT * SEGMENTER_INPUT * SEGMENTER_CLASSES)
        val (skin, person) = masksFromLogits(logits)
        assertEquals(SEGMENTER_INPUT * SEGMENTER_INPUT, skin.size)
        assertEquals(SEGMENTER_INPUT * SEGMENTER_INPUT, person.size)
    }
}
