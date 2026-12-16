// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

/** The face the reference frame is chosen for: the largest one. */
internal fun mainFace(faces: List<Face>): Face? = faces.maxByOrNull { (it.x1 - it.x0) * (it.y1 - it.y0) }

/** Region cut from each frame: twice the face around its centre, so the eye model's 1.5× crop fits, kept inside the photo. */
internal fun cropRegion(face: Face): Face {
    val cx = (face.x0 + face.x1) / 2
    val cy = (face.y0 + face.y1) / 2
    val w = face.x1 - face.x0
    val h = face.y1 - face.y0
    return Face((cx - w).coerceIn(0f, 1f), (cy - h).coerceIn(0f, 1f), (cx + w).coerceIn(0f, 1f), (cy + h).coerceIn(0f, 1f), face.score)
}

/** [face] (and its eyes) in the coordinates of [region], which is cut out of the photo. */
internal fun inCrop(face: Face, region: Face): Face {
    val w = region.x1 - region.x0
    val h = region.y1 - region.y0
    fun x(v: Float) = (v - region.x0) / w
    fun y(v: Float) = (v - region.y0) / h
    return face.copy(
        x0 = x(face.x0),
        y0 = y(face.y0),
        x1 = x(face.x1),
        y1 = y(face.y1),
        rightEye = face.rightEye?.let { x(it.first) to y(it.second) },
        leftEye = face.leftEye?.let { x(it.first) to y(it.second) }
    )
}
