// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.gallery

import com.codeaiforge.calotype.entities.processingrecord.api.CaptureMode
import com.codeaiforge.calotype.pages.gallery.ui.PhotoKind
import com.codeaiforge.calotype.pages.gallery.ui.photoKinds
import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoKindsTest {
    @Test
    fun a_photo_is_assist_when_its_record_says_so_and_raw_while_its_frames_are_kept() {
        assertEquals(emptySet<PhotoKind>(), photoKinds(CaptureMode.Photo, rawKept = false))
        assertEquals(setOf(PhotoKind.Raw), photoKinds(CaptureMode.Photo, rawKept = true))
        assertEquals(setOf(PhotoKind.Assist), photoKinds(CaptureMode.Assist, rawKept = false))
        assertEquals(setOf(PhotoKind.Raw, PhotoKind.Assist), photoKinds(CaptureMode.Assist, rawKept = true))
    }

    @Test
    fun a_night_photo_is_night() {
        assertEquals(setOf(PhotoKind.Night), photoKinds(CaptureMode.Night, rawKept = false))
        assertEquals(setOf(PhotoKind.Raw, PhotoKind.Night), photoKinds(CaptureMode.Night, rawKept = true))
    }

    @Test
    fun portraitPhotosGetThePortraitKind() {
        assertEquals(setOf(PhotoKind.Portrait), photoKinds(CaptureMode.Portrait, rawKept = false))
        assertEquals(setOf(PhotoKind.Raw, PhotoKind.Portrait), photoKinds(CaptureMode.Portrait, rawKept = true))
    }

    @Test
    fun chips_follow_figma_order() {
        assertEquals(listOf("RAW", "Night", "Assist", "Portrait"), PhotoKind.entries.map { it.label })
    }
}
