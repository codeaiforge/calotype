// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.managestorage

import com.codeaiforge.calotype.features.managestorage.lib.BYTES_PER_SHOT
import com.codeaiforge.calotype.features.managestorage.lib.WARN_BELOW_SHOTS
import com.codeaiforge.calotype.features.managestorage.lib.alertLevel
import com.codeaiforge.calotype.features.managestorage.lib.alertShows
import com.codeaiforge.calotype.features.managestorage.lib.shotsLeft
import com.codeaiforge.calotype.features.managestorage.lib.storageIsLow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LowStorageTest {
    private val mb = 1024L * 1024L

    @Test
    fun a_shot_is_a_five_megabyte_photo_and_a_119_megabyte_burst() {
        assertEquals(124 * mb, BYTES_PER_SHOT)
    }

    @Test
    fun shots_left_rounds_down_and_never_goes_below_zero() {
        assertEquals(0, shotsLeft(0))
        assertEquals(0, shotsLeft(-5))
        assertEquals(0, shotsLeft(123 * mb))
        assertEquals(1, shotsLeft(124 * mb))
        assertEquals(9, shotsLeft(1200 * mb))
    }

    @Test
    fun not_now_hides_the_warning_until_fewer_than_three_shots_fit() {
        assertTrue(alertShows(1200 * mb, dismissedLevel = 0))
        assertFalse(alertShows(1200 * mb, dismissedLevel = alertLevel(1200 * mb)))
        assertFalse(alertShows(BYTES_PER_SHOT * 3, dismissedLevel = 1))
        assertTrue(alertShows(BYTES_PER_SHOT * 3 - 1, dismissedLevel = 1))
        assertFalse(alertShows(BYTES_PER_SHOT * 2, dismissedLevel = 2))
        assertFalse(alertShows(50L * 1024 * mb, dismissedLevel = 0))
    }

    @Test
    fun the_warning_starts_below_ten_shots_about_1_2_gb() {
        assertTrue(storageIsLow(1200 * mb))
        assertTrue(storageIsLow(BYTES_PER_SHOT * WARN_BELOW_SHOTS - 1))
        assertFalse(storageIsLow(BYTES_PER_SHOT * WARN_BELOW_SHOTS))
        assertFalse(storageIsLow(50L * 1024 * mb))
    }
}
