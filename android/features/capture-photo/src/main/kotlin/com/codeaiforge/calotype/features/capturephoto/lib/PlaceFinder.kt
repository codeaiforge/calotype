// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.lib

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import com.codeaiforge.calotype.entities.consent.api.LocationInPhotos
import com.codeaiforge.calotype.shared.lib.GeoFix
import com.codeaiforge.calotype.shared.lib.withGps
import java.io.File

/** A place older than this at the shutter is not written: the user may have moved. */
internal const val MAX_FIX_AGE_MS = 120_000L

/** How often to ask for a new place while the camera is open. */
private const val INTERVAL_MS = 10_000L

private const val NS_PER_MS = 1_000_000L

/** True when a fix taken at [fixNanos] is at most [MAX_FIX_AGE_MS] old at [nowNanos] (both elapsedRealtimeNanos). */
internal fun isFresh(fixNanos: Long, nowNanos: Long): Boolean = (nowNanos - fixNanos) / NS_PER_MS in 0..MAX_FIX_AGE_MS

/**
 * The developed photo ready for signing: [fix] (if any) goes into the JPEG's EXIF only; the record
 * is passed on untouched, so neither it nor the Content Credentials made from it hold the place.
 * If the EXIF cannot be written the photo is kept without a place.
 */
internal fun withPlace(jpeg: ByteArray, recordJson: String, fix: GeoFix?, tempDir: File): Pair<ByteArray, String> =
    (fix?.let { withGps(jpeg, it, tempDir) } ?: jpeg) to recordJson

/**
 * The phone's place while the camera is open, from the platform LocationManager (no Google Play
 * services; ADR-0023). Listens only while "Location in photos" is on and allowed; never blocks the
 * shutter: [fixAt] gives the latest fix if it is fresh, else null.
 */
internal class PlaceFinder(private val context: Context) : LocationListener {
    private val manager = context.getSystemService(LocationManager::class.java)

    @Volatile private var latest: Location? = null

    // Permission is checked by LocationInPhotos.isOn; a revoke in between throws SecurityException.
    @SuppressLint("MissingPermission")
    fun start() {
        if (manager == null || !LocationInPhotos.isOn(context)) return
        for (provider in providers(manager)) {
            try {
                manager.getLastKnownLocation(provider)?.let(::offer)
                manager.requestLocationUpdates(provider, INTERVAL_MS, 0f, this, Looper.getMainLooper())
            } catch (_: SecurityException) {
                // Revoked, or approximate only and this provider needs precise: no place from it.
            } catch (_: IllegalArgumentException) {
                // The provider went away.
            }
        }
    }

    fun stop() {
        manager?.removeUpdates(this)
        latest = null
    }

    /** The place for a photo taken at [nowNanos] (elapsedRealtimeNanos), or null. */
    fun fixAt(nowNanos: Long): GeoFix? {
        val fix = latest?.takeIf { isFresh(it.elapsedRealtimeNanos, nowNanos) } ?: return null
        if (!LocationInPhotos.isOn(context)) return null
        return GeoFix(fix.latitude, fix.longitude, fix.altitude.takeIf { fix.hasAltitude() }, fix.time)
    }

    override fun onLocationChanged(location: Location) = offer(location)

    private fun offer(location: Location) {
        val current = latest
        if (current == null || location.elapsedRealtimeNanos >= current.elapsedRealtimeNanos) latest = location
    }

    /** The fused provider where the phone has it, else GPS and network (whichever exist). */
    private fun providers(manager: LocationManager): List<String> = if (manager.hasProvider(LocationManager.FUSED_PROVIDER)) {
        listOf(LocationManager.FUSED_PROVIDER)
    } else {
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter(manager::hasProvider)
    }
}
