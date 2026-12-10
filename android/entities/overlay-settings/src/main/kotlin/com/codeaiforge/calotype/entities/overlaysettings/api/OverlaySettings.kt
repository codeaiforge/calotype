// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.overlaysettings.api

import android.content.Context
import com.codeaiforge.calotype.shared.config.readFlag
import com.codeaiforge.calotype.shared.config.writeFlag

/**
 * Which viewfinder overlays are on. Defaults follow the Figma Viewfinder frame (node 4:2):
 * grid and level on, zebra and peaking off.
 */
data class OverlaySettings(val grid: Boolean = true, val level: Boolean = true, val zebra: Boolean = false, val peaking: Boolean = false)

/** The overlay choices last made on the viewfinder (Figma defaults until then). */
fun loadOverlaySettings(context: Context): OverlaySettings {
    val d = OverlaySettings()
    return OverlaySettings(
        grid = readFlag(context, "overlay_grid", d.grid),
        level = readFlag(context, "overlay_level", d.level),
        zebra = readFlag(context, "overlay_zebra", d.zebra),
        peaking = readFlag(context, "overlay_peaking", d.peaking)
    )
}

fun saveOverlaySettings(context: Context, s: OverlaySettings) {
    writeFlag(context, "overlay_grid", s.grid)
    writeFlag(context, "overlay_level", s.level)
    writeFlag(context, "overlay_zebra", s.zebra)
    writeFlag(context, "overlay_peaking", s.peaking)
}
