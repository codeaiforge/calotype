// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.camerasession.api

import android.content.Context
import com.codeaiforge.calotype.shared.config.readChoice
import com.codeaiforge.calotype.shared.config.writeChoice
import org.json.JSONObject

private const val WIDE_LONG = 16
private const val WIDE_SHORT = 9
private const val CLASSIC_LONG = 4
private const val CLASSIC_SHORT = 3

/**
 * The photo's shape (Figma screen 33), longer side to shorter: the develop crops the upright
 * photo to it, centred, and records an "aspect_crop" step (#73). 4:3 is the sensor's own shape.
 */
enum class PhotoAspect(val long: Int, val short: Int) {
    Classic(CLASSIC_LONG, CLASSIC_SHORT),
    Wide(WIDE_LONG, WIDE_SHORT),
    Square(1, 1);

    /** "4:3", as the sheet and the record write it. */
    val label: String get() = "$long:$short"

    /** Width over height of an upright (portrait) photo in this shape. */
    val portraitRatio: Float get() = short.toFloat() / long

    companion object {
        /** The shape a record's "aspect_crop" step names; null for records without one (sensor shape). */
        fun ofRecord(recordJson: String): PhotoAspect? = runCatching {
            val steps = JSONObject(recordJson).getJSONArray("steps")
            val step = (0 until steps.length()).map(steps::getJSONObject).lastOrNull { it.optString("name") == STEP }
            val label = step?.getJSONObject("params")?.optString("aspect")
            entries.firstOrNull { it.label == label }
        }.getOrNull()

        private const val STEP = "aspect_crop"
    }
}

private const val PHOTO_ASPECT_KEY = "photo_aspect"

/** The shape the user chose; 4:3 unless changed ("Delete all app data" resets it). */
fun photoAspect(context: Context): PhotoAspect {
    val name = readChoice(context, PHOTO_ASPECT_KEY, PhotoAspect.Classic.name)
    return PhotoAspect.entries.firstOrNull { it.name == name } ?: PhotoAspect.Classic
}

fun setPhotoAspect(context: Context, aspect: PhotoAspect) = writeChoice(context, PHOTO_ASPECT_KEY, aspect.name)
