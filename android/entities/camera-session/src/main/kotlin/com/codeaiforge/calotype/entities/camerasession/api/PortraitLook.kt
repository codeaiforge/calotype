// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.camerasession.api

import android.content.Context
import com.codeaiforge.calotype.shared.config.readChoice
import com.codeaiforge.calotype.shared.config.writeChoice
import kotlin.math.abs

private const val PORTRAIT_F_KEY = "portrait_f_number"

/** The f-number stops of Portrait's blur, left to right: the further right, the more blur (Figma 38:575). */
val PORTRAIT_F_STOPS: List<Float> = listOf(8f, 5.6f, 4f, 2.8f, 2f, 1.4f)

/** The stop Portrait starts on. */
const val PORTRAIT_DEFAULT_F = 2.8f

/** The stop nearest [value]; the default if it is not a finite number. */
fun nearestPortraitStop(value: Float?): Float =
    if (value == null || !value.isFinite()) PORTRAIT_DEFAULT_F else PORTRAIT_F_STOPS.minBy { abs(it - value) }

/** The f-number of Portrait's blur the user chose (#78), snapped to a stop; f/2.8 unless changed. */
fun portraitFNumber(context: Context): Float =
    nearestPortraitStop(readChoice(context, PORTRAIT_F_KEY, PORTRAIT_DEFAULT_F.toString()).toFloatOrNull())

fun setPortraitFNumber(context: Context, fNumber: Float) = writeChoice(context, PORTRAIT_F_KEY, fNumber.toString())
