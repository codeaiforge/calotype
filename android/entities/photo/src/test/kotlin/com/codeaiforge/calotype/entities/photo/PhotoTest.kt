// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.photo

import com.codeaiforge.calotype.entities.photo.api.Photo
import java.text.SimpleDateFormat
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoTest {
    @Test
    fun the_name_says_when_it_was_taken() {
        val p = Photo("CALOTYPE_20261210_092815_533")
        assertEquals("2026-12-10 09:28:15", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(p.takenAt!!))
        assertNull(Photo("IMG_1234").takenAt)
        assertTrue(Photo.takenNow().name.startsWith("CALOTYPE_"))
    }
}
