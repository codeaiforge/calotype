// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.describescene

import com.codeaiforge.calotype.features.describescene.api.Description
import com.codeaiforge.calotype.features.describescene.api.Direction
import com.codeaiforge.calotype.features.describescene.api.Scene
import com.codeaiforge.calotype.features.describescene.api.SeenFace
import com.codeaiforge.calotype.features.describescene.api.colourName
import com.codeaiforge.calotype.features.describescene.api.describe
import com.codeaiforge.calotype.features.describescene.api.guide
import com.codeaiforge.calotype.features.describescene.api.measure
import com.codeaiforge.calotype.shared.ml.Face
import com.codeaiforge.calotype.shared.ml.RgbImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DescribeTest {
    private val wall = Triple(0.92f, 0.92f, 0.9f)

    private fun scene(vararg faces: SeenFace, sharp: Float? = 0.2f, front: Boolean = false) = Scene(
        faces.toList(),
        brightness = 0.45f,
        washedOut = 0f,
        sharpness = sharp,
        faceToBackground = 1f,
        background = wall,
        front = front
    )

    @Test
    fun the_figma_example_reads_as_designed() {
        val d = describe(scene(SeenFace(0.5f, 0.45f, 0.3f, smile = 0.9f, eyesClosed = 0.1f)))
        assertEquals(Description("One person, smiling, face in the centre. In focus.", "The background looks mostly white."), d)
    }

    @Test
    fun uncertain_expressions_and_focus_go_under_not_sure() {
        val d = describe(scene(SeenFace(0.2f, 0.45f, 0.3f, smile = 0.45f, eyesClosed = 0.5f), sharp = 0.09f))
        assertEquals("One person, face left of centre.", d.sure)
        assertEquals(
            "The face may be smiling. The eyes may be closed. It may be slightly blurred. The background looks mostly white.",
            d.notSure
        )
    }

    @Test
    fun no_face_is_not_stated_as_no_people() {
        val d = describe(scene())
        assertFalse("No people" in d.sure)
        assertTrue(d.notSure!!.startsWith("No faces found"))
    }

    @Test
    fun guidance_moves_the_phone_toward_the_face() {
        val g = guide(scene(SeenFace(0.2f, 0.45f, 0.3f)))
        assertEquals("Move the phone left", g.headline)
        assertEquals("One face, left of centre. Light is good.", g.detail)
        assertEquals(Direction.Left, g.direction)
        // The front camera faces the other way.
        assertEquals(Direction.Right, guide(scene(SeenFace(0.2f, 0.45f, 0.3f), front = true)).direction)
        assertEquals("Tilt the phone up", guide(scene(SeenFace(0.5f, 0.15f, 0.3f))).headline)
    }

    @Test
    fun a_centred_well_sized_face_is_ready() {
        val g = guide(scene(SeenFace(0.52f, 0.44f, 0.3f)))
        assertEquals("Hold still", g.headline)
        assertTrue(g.ready)
        assertNull(g.direction)
        assertEquals("Move closer", guide(scene(SeenFace(0.5f, 0.42f, 0.05f))).headline)
    }

    @Test
    fun colours_are_named_plainly() {
        assertEquals("white", colourName(wall))
        assertEquals("dark", colourName(Triple(0.05f, 0.06f, 0.05f)))
        assertEquals("blue", colourName(Triple(0.2f, 0.4f, 0.8f)))
        assertEquals("green", colourName(Triple(0.3f, 0.6f, 0.25f)))
    }

    @Test
    fun measure_finds_light_and_softness() {
        // Left half black, right half white: sharp edge in the centre third.
        val w = 60
        val h = 60
        val rgb = ByteArray(w * h * 3) { i -> if ((i / 3) % w >= w / 2) 0xFF.toByte() else 0 }
        val sharp = measure(RgbImage(w, h, rgb), emptyList())
        assertEquals(0.5f, sharp.brightness, 0.01f)
        assertEquals(0.5f, sharp.washedOut, 0.01f)
        // The same edge blurred over many pixels reads softer.
        val ramp = ByteArray(w * h * 3) { i -> ((i / 3) % w * 255 / (w - 1)).toByte() }
        val soft = measure(RgbImage(w, h, ramp), emptyList())
        assertTrue("${sharp.sharpness} vs ${soft.sharpness}", sharp.sharpness!! > 3 * soft.sharpness!!)
        // A face box: its centre and height come back in 0..1.
        val face = measure(RgbImage(w, h, rgb), listOf(Face(0.4f, 0.2f, 0.6f, 0.5f, 0.9f))).faces.single()
        assertEquals(0.5f, face.x, 1e-6f)
        assertEquals(0.3f, face.height, 1e-6f)
    }
}
