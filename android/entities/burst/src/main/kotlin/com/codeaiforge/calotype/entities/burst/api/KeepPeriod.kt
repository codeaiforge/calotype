// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.burst.api

import android.content.Context
import com.codeaiforge.calotype.shared.config.readChoice
import com.codeaiforge.calotype.shared.config.writeChoice
import java.util.concurrent.TimeUnit

private const val WEEK_DAYS = 7L
private const val MONTH_DAYS = 30L

/** How long kept raw frames stay (ADR-0011), chosen on Storage (screen 28); 7 days unless changed. */
enum class KeepPeriod(
    /** Null: until the user deletes them. */
    val days: Long?,
    val label: String
) {
    ONE_DAY(1, "1 day"),
    SEVEN_DAYS(WEEK_DAYS, "7 days"),
    THIRTY_DAYS(MONTH_DAYS, "30 days"),
    UNTIL_DELETED(null, "Until I delete");

    /** Whether a burst kept at [keptAt] has outlived this period at [now] (milliseconds since the epoch). */
    fun expired(keptAt: Long, now: Long): Boolean = days != null && now - keptAt > TimeUnit.DAYS.toMillis(days)

    companion object {
        val DEFAULT = SEVEN_DAYS
    }
}

private const val KEEP_PERIOD_KEY = "keep_raw_frames_period"

/** The period the user chose; "Delete all app data" resets it to [KeepPeriod.DEFAULT]. */
fun keepPeriod(context: Context): KeepPeriod {
    val name = readChoice(context, KEEP_PERIOD_KEY, KeepPeriod.DEFAULT.name)
    return KeepPeriod.entries.firstOrNull { it.name == name } ?: KeepPeriod.DEFAULT
}

fun setKeepPeriod(context: Context, period: KeepPeriod) = writeChoice(context, KEEP_PERIOD_KEY, period.name)

/** Bursts kept longer than [period] at [now]. */
fun KeptBursts.expired(period: KeepPeriod, now: Long = System.currentTimeMillis()): List<KeptBurst> =
    all().filter { period.expired(it.keptAt, now) }

/** Deletes the raw frames the chosen period no longer keeps; returns how many photos'. Blocking (file I/O). */
fun pruneKept(context: Context): Int = KeptBursts.of(context.filesDir).prune(keepPeriod(context))
