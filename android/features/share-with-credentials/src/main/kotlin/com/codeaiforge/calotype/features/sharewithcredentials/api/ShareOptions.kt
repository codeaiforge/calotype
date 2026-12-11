// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.sharewithcredentials.api

/**
 * What the shared copy of a photo carries (screen 29). The original in the gallery never changes.
 *
 * Content Credentials exist only for JPEG (the core signs JPEGs, ADR-0010), so a HEIC copy goes
 * without them: choosing HEIC turns the record off, and turning the record on goes back to JPEG.
 * A HEIC copy has no EXIF, so no place either way.
 */
data class ShareOptions(
    val heic: Boolean = false,
    /** The reference RAW frame as a DNG, beside the photo. */
    val includeRaw: Boolean = false,
    /** Content Credentials (the signed ProcessingRecord) inside the copy. */
    val attachRecord: Boolean = true,
    /** Leave the place (EXIF GPS) out of the copy; starts from "Remove place when sharing" (screen 18). */
    val removeLocation: Boolean = true
) {
    fun withHeic(on: Boolean) = copy(heic = on, attachRecord = attachRecord && !on)

    fun withRecord(on: Boolean) = copy(attachRecord = on, heic = heic && !on)
}
