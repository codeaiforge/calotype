// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.camerasession.api

import android.content.Context
import com.codeaiforge.calotype.shared.config.readChoice
import com.codeaiforge.calotype.shared.config.writeChoice

private const val PORTRAIT_F_KEY = "portrait_f_number"
private const val DEFAULT_F = "2.8"

/** The f-number of Portrait's blur the user chose (#78); f/2.8 unless changed. */
fun portraitFNumber(context: Context): Float = readChoice(context, PORTRAIT_F_KEY, DEFAULT_F).toFloatOrNull() ?: DEFAULT_F.toFloat()

fun setPortraitFNumber(context: Context, fNumber: Float) = writeChoice(context, PORTRAIT_F_KEY, fNumber.toString())
