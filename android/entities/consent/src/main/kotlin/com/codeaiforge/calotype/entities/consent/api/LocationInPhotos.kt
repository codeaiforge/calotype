// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.consent.api

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import com.codeaiforge.calotype.shared.config.readFlag
import com.codeaiforge.calotype.shared.config.writeFlag

/**
 * "Location in photos" (Figma screens 9 and 18, ADR-0023): off until the user turns it on and
 * Android allows location. The place goes into the photo file's EXIF only, never into a record.
 */
object LocationInPhotos {
    /** The user's choice in Settings; off by default. */
    const val SAVE = "location_in_photos"

    /** "Remove place when sharing" (screen 18): the Share options row starts from it; on by default. */
    const val REMOVE_ON_SHARE = "location_remove_on_share"

    /** Whether photos get a place now: chosen, and Android still allows it (it can be revoked any time). */
    fun isOn(context: Context): Boolean = readFlag(context, SAVE, false) && hasLocationPermission(context)

    fun set(context: Context, on: Boolean) = writeFlag(context, SAVE, on)

    fun removeOnShare(context: Context): Boolean = readFlag(context, REMOVE_ON_SHARE, true)

    fun setRemoveOnShare(context: Context, on: Boolean) = writeFlag(context, REMOVE_ON_SHARE, on)

    /** Precise or approximate: either is enough (an approximate place is still a place). */
    fun hasLocationPermission(context: Context): Boolean = PERMISSIONS.any {
        context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }

    private val PERMISSIONS = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
}
