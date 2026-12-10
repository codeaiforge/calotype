// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.burst

import com.codeaiforge.calotype.entities.burst.api.KeptBurst
import com.codeaiforge.calotype.entities.burst.api.KeptBursts
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KeptBurstsTest {
    private val store = KeptBursts(Files.createTempDirectory("kept").toFile())

    private fun keep(photo: String, at: Long, version: String = "0.8.0"): KeptBurst {
        val b =
            KeptBurst(
                photo,
                store.newDir(photo),
                frames = 12,
                bytes = 100L,
                keptAt = at,
                rotation = 90,
                device = "Test",
                pipelineVersion = version
            )
        store.saved(b)
        return b
    }

    @Test
    fun lists_newest_first_and_sums_sizes() {
        keep("A", at = 1_000)
        keep("B", at = 2_000)
        assertEquals(listOf("B", "A"), store.all().map { it.photo })
        assertEquals(200L, store.totalBytes())
        assertEquals(90, store.all().first().rotation)
    }

    @Test
    fun redevelopable_are_those_from_another_pipeline_until_replaced() {
        val old = keep("old", at = 1, version = "0.7.0")
        keep("new", at = 2, version = "0.8.0")
        assertEquals(listOf("old"), store.redevelopable("0.8.0").map { it.photo })
        store.developedWith(old, "0.8.0")
        assertEquals(emptyList<String>(), store.redevelopable("0.8.0").map { it.photo })
    }

    @Test
    fun prune_drops_bursts_older_than_seven_days() {
        val now = TimeUnit.DAYS.toMillis(30)
        keep("fresh", at = now - TimeUnit.DAYS.toMillis(6))
        keep("stale", at = now - TimeUnit.DAYS.toMillis(8))
        assertEquals(1, store.prune(now))
        assertEquals(listOf("fresh"), store.all().map { it.photo })
    }
}
