// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.describescene.api

/**
 * What Assist measured in one upright view: faces from the on-device models, light and focus
 * from the pixels. Positions are 0..1 of the view, x to the right, y down.
 */
data class Scene(
    /** Largest first. */
    val faces: List<SeenFace>,
    /** Mean luma, 0..1 (sRGB). */
    val brightness: Float,
    /** Share of pixels that are nearly white. */
    val washedOut: Float,
    /** Edge contrast of the main face (or the centre), contrast-normalised; null if unmeasured. */
    val sharpness: Float?,
    /** The face's luma over the rest of the view's, for backlight; null without a face. */
    val faceToBackground: Float?,
    /** Mean colour outside the faces, 0..1 RGB. */
    val background: Triple<Float, Float, Float>,
    /** The front camera: its image is seen mirrored, so left and right swap for directions. */
    val front: Boolean = false
)

/** A face: centre, height (and width) as shares of the view's, and its expression scores when measured. */
data class SeenFace(
    val x: Float,
    val y: Float,
    val height: Float,
    val smile: Float? = null,
    val eyesClosed: Float? = null,
    val width: Float = height
)
