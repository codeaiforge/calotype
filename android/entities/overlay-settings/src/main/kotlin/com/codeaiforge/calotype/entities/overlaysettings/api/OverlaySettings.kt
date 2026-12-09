// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.overlaysettings.api

/**
 * Which viewfinder overlays are on. Defaults follow the Figma Viewfinder frame (node 4:2):
 * grid and level on, zebra and peaking off.
 */
data class OverlaySettings(val grid: Boolean = true, val level: Boolean = true, val zebra: Boolean = false, val peaking: Boolean = false)
