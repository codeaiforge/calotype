// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.camerasession.api

import android.content.Context
import com.codeaiforge.calotype.shared.config.readChoice
import com.codeaiforge.calotype.shared.config.writeChoice

private const val SHORT_S = 3
private const val LONG_S = 10

/** The self-timer (Figma screens 32 and 33): how long the shutter waits before taking the frames. */
enum class SelfTimer(val seconds: Int, val label: String) {
    Off(0, "Off"),
    Short(SHORT_S, "3 s"),
    Long(LONG_S, "10 s")
}

private const val SELF_TIMER_KEY = "self_timer"

/** The self-timer the user chose; Off unless changed ("Delete all app data" resets it). */
fun selfTimer(context: Context): SelfTimer {
    val name = readChoice(context, SELF_TIMER_KEY, SelfTimer.Off.name)
    return SelfTimer.entries.firstOrNull { it.name == name } ?: SelfTimer.Off
}

fun setSelfTimer(context: Context, timer: SelfTimer) = writeChoice(context, SELF_TIMER_KEY, timer.name)
