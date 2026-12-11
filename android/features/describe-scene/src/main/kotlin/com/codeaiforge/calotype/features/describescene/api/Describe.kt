// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.describescene.api

import kotlin.math.abs

/**
 * Assist's words (Figma screens 5 and 15). Only what was measured is said; what the measurement
 * leaves open goes under "not sure", so nothing is stated as fact that the models did not show.
 */
data class Description(val sure: String, val notSure: String?)

enum class Direction { Left, Right, Up, Down }

/** Live guidance: what to do, why, which way, and whether the view is ready to shoot. */
data class Guidance(val headline: String, val detail: String, val direction: Direction?, val ready: Boolean)

// Expression scores (MediaPipe Blendshape V2): sure above HIGH, "may be" between LOW and HIGH.
private const val SMILE_HIGH = 0.6f
private const val SMILE_LOW = 0.3f
private const val EYES_HIGH = 0.6f
private const val EYES_LOW = 0.4f

// Focus: contrast-normalised edge strength (see measure()), sure outside the middle band.
internal const val SHARP = 0.12f
internal const val SOFT = 0.06f

// Light.
private const val VERY_DARK = 0.08f
private const val DARK = 0.18f
private const val WASHED_OUT = 0.2f
private const val BACKLIT = 0.6f

// Framing: the face's centre within these distances of the view's centre is "centred".
private const val CENTRE_X = 0.5f
private const val CENTRE_Y = 0.42f
private const val OFF_X = 0.12f
private const val OFF_Y = 0.15f
private const val TOO_SMALL = 0.12f
private const val TOO_BIG = 0.6f

private val NUMBERS = listOf("No", "One", "Two", "Three", "Four", "Five")

/** "One person", "Three people", "Several people" (more than [NUMBERS] has words for). */
private fun count(n: Int, one: String, many: String) = when (n) {
    1 -> "One $one"
    in 2..<NUMBERS.size -> "${NUMBERS[n]} $many"
    else -> "Several $many"
}

/** "in the centre", "left of centre", … from the viewer's side of the photo. */
private fun where(f: SeenFace): String {
    val dx = f.x - CENTRE_X
    val dy = f.y - CENTRE_Y
    return when {
        abs(dx) <= OFF_X && abs(dy) <= OFF_Y -> "in the centre"
        abs(dx) >= abs(dy) -> if (dx < 0) "left of centre" else "right of centre"
        else -> if (dy < 0) "near the top" else "near the bottom"
    }
}

private fun light(s: Scene): String = when {
    s.brightness < VERY_DARK -> "Very dark"
    s.brightness < DARK -> "Dark"
    (s.faceToBackground ?: 1f) < BACKLIT -> "Light is behind the face"
    s.washedOut > WASHED_OUT -> "Very bright, some parts washed out"
    else -> "Light is good"
}

/** "One person, smiling, face in the centre"; uncertain expressions are added to [notSure]. */
private fun describeFaces(faces: List<SeenFace>, notSure: MutableList<String>): String {
    val main = faces.first()
    val parts = mutableListOf(count(faces.size, "person", "people"))
    val smile = main.smile ?: 0f
    val eyes = main.eyesClosed ?: 0f
    if (smile >= SMILE_HIGH) parts += "smiling"
    if (eyes >= EYES_HIGH) parts += "eyes closed"
    parts += (if (faces.size > 1) "the nearest face " else "face ") + where(main)
    if (smile in SMILE_LOW..<SMILE_HIGH) notSure += "The face may be smiling."
    if (eyes in EYES_LOW..<EYES_HIGH) notSure += "The eyes may be closed."
    return parts.joinToString(", ")
}

/** The SURE / NOT SURE description of a view or a photo (Figma screen 15). */
fun describe(s: Scene): Description {
    val sure = mutableListOf<String>()
    val notSure = mutableListOf<String>()
    val main = s.faces.firstOrNull()
    if (main == null) {
        notSure += "No faces found; people far away or turned away may be missed."
    } else {
        sure += describeFaces(s.faces, notSure)
    }
    s.sharpness?.let {
        when {
            it >= SHARP -> sure += "In focus"
            it < SOFT -> sure += "Blurred"
            else -> notSure += "It may be slightly blurred."
        }
    }
    light(s).takeIf { it != "Light is good" }?.let { sure += it }
    notSure += "The background looks mostly ${colourName(s.background)}."
    return Description(sure.joinToString(". ") + ".", notSure.joinToString(" ").ifEmpty { null })
}

/** Live guidance toward a centred, well-sized face (Figma screen 5). */
fun guide(s: Scene): Guidance {
    val main = s.faces.firstOrNull() ?: return Guidance("No face in view", "${light(s)}.", null, ready = false)
    val detail = "${count(s.faces.size, "face", "faces")}, ${where(main)}. ${light(s)}."
    val dx = main.x - CENTRE_X
    val dy = main.y - CENTRE_Y
    // Moving the back camera toward a face brings it to the centre; the front camera faces the
    // other way, so its left and right swap.
    val towardX = if ((dx < 0) != s.front) Direction.Left else Direction.Right
    return when {
        abs(dx) > OFF_X && abs(dx) >= abs(dy) -> Guidance("Move the phone ${towardX.name.lowercase()}", detail, towardX, false)
        abs(dy) > OFF_Y ->
            if (dy <
                0
            ) {
                Guidance("Tilt the phone up", detail, Direction.Up, false)
            } else {
                Guidance("Tilt the phone down", detail, Direction.Down, false)
            }
        main.height < TOO_SMALL -> Guidance("Move closer", detail, null, false)
        main.height > TOO_BIG -> Guidance("Move back a little", detail, null, false)
        s.brightness < VERY_DARK -> Guidance("Too dark to shoot", detail, null, false)
        else -> Guidance("Hold still", detail, null, ready = true)
    }
}
