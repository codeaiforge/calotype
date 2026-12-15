// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.processingrecord.api

import org.json.JSONObject

/**
 * How a photo was taken, written by the app into the record's top-level "capture_mode" (next to
 * "content_credentials") before the record is signed, so the gallery filters (#68) can read it.
 * Records from before it was written read as [Photo].
 */
enum class CaptureMode(val id: String) {
    /** The viewfinder's shutter. */
    Photo("photo"),

    /** Assist (screen 5): guided or auto-shoot capture. */
    Assist("assist"),

    /** Night (M12): long frames, handheld or on a tripod. */
    Night("night"),

    /** Portrait (#78): the background blurred around people; the record names the f-look. */
    Portrait("portrait");

    companion object {
        private const val KEY = "capture_mode"

        /** The mode a record names; [Photo] when it names none or is not a record. */
        fun of(recordJson: String): CaptureMode {
            val id = runCatching { JSONObject(recordJson).optString(KEY) }.getOrDefault("")
            return entries.firstOrNull { it.id == id } ?: Photo
        }
    }

    /** [recordJson] with this mode written into it. */
    fun writeInto(recordJson: String): String = JSONObject(recordJson).put(KEY, id).toString()
}
