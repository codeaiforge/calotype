// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.burst

import com.codeaiforge.calotype.entities.burst.api.KeepPeriod
import com.codeaiforge.calotype.entities.burst.api.KeptBurst
import com.codeaiforge.calotype.entities.burst.api.KeptBursts
import com.codeaiforge.calotype.entities.burst.api.expired
import com.codeaiforge.calotype.entities.burst.api.keepPeriod
import com.codeaiforge.calotype.entities.burst.api.pruneKept
import com.codeaiforge.calotype.entities.burst.api.setKeepPeriod
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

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
    fun frames_are_found_by_index_as_the_core_names_them() {
        val b = keep("A", at = 1_000)
        java.io.File(b.dir, "03.dng.zst").writeText("frame")
        assertEquals("03.dng.zst", b.frame(3)?.name)
        assertEquals(null, b.frame(4))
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
    fun prune_drops_bursts_older_than_seven_days_by_default() {
        val now = TimeUnit.DAYS.toMillis(30)
        keep("fresh", at = now - TimeUnit.DAYS.toMillis(6))
        keep("stale", at = now - TimeUnit.DAYS.toMillis(8))
        assertEquals(1, store.prune(KeepPeriod.DEFAULT, now))
        assertEquals(listOf("fresh"), store.all().map { it.photo })
    }

    @Test
    fun each_period_drops_only_what_outlived_it() {
        val now = TimeUnit.DAYS.toMillis(100)
        for ((name, days) in listOf("hours" to 0L, "days" to 2L, "weeks" to 10L, "months" to 40L)) {
            keep(name, at = now - TimeUnit.DAYS.toMillis(days) - 1)
        }
        assertEquals(emptyList<String>(), store.expired(KeepPeriod.UNTIL_DELETED, now).map { it.photo })
        assertEquals(listOf("weeks", "months"), store.expired(KeepPeriod.SEVEN_DAYS, now).map { it.photo })
        assertEquals(listOf("months"), store.expired(KeepPeriod.THIRTY_DAYS, now).map { it.photo })
        assertEquals(3, store.prune(KeepPeriod.ONE_DAY, now))
        assertEquals(listOf("hours"), store.all().map { it.photo })
    }

    @Test
    fun the_chosen_period_persists_and_prunes() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals(KeepPeriod.SEVEN_DAYS, keepPeriod(context))
        setKeepPeriod(context, KeepPeriod.UNTIL_DELETED)
        assertEquals(KeepPeriod.UNTIL_DELETED, keepPeriod(context))
        val app = KeptBursts.of(context.filesDir)
        val dir = app.newDir("old")
        app.saved(KeptBurst("old", dir, 12, 100L, keptAt = 0, rotation = 0, device = "Test", pipelineVersion = "0.8.0"))
        assertEquals(0, pruneKept(context))
        setKeepPeriod(context, KeepPeriod.THIRTY_DAYS)
        assertEquals(1, pruneKept(context))
        assertEquals(emptyList<KeptBurst>(), app.all())
    }

    @Test
    fun prune_reaps_a_burst_folder_without_metadata_once_it_is_old() {
        val old = store.newDir("old").apply { resolve("00.dng.zst").writeText("x") }
        val fresh = store.newDir("fresh").apply { resolve("00.dng.zst").writeText("x") }
        val now = 10 * 60 * 1000L
        old.setLastModified(0)
        fresh.setLastModified(now - 1_000)
        keep("kept", at = now)
        store.prune(KeepPeriod.SEVEN_DAYS, now)
        assertEquals(false, old.exists())
        assertEquals(true, fresh.exists())
        assertEquals(listOf("kept"), store.all().map { it.photo })
    }

    @Test
    fun free_all_waits_for_a_keep_in_progress_and_leaves_no_folder_behind() {
        val keeping = java.util.concurrent.CountDownLatch(1)
        val keeper =
            Thread {
                store.exclusive {
                    keeping.countDown()
                    store.newDir("A").resolve("00.dng.zst").writeText("x")
                    Thread.sleep(300)
                    keep("A", at = 1_000)
                }
            }.also { it.start() }
        keeping.await()
        store.deleteAll()
        keeper.join()
        assertEquals(emptyList<KeptBurst>(), store.all())
        assertEquals(0L, store.totalBytes())
    }
}
