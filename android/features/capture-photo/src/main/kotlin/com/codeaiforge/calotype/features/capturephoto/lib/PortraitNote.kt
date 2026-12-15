// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.lib

import com.codeaiforge.calotype.entities.processingrecord.api.CaptureMode
import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary

/**
 * True when the portrait step found nobody to blur around (#78): the message "No person found" is
 * shown. Not for "no person mask" (the models were unavailable): that says nothing about the scene.
 */
internal fun noPersonFound(record: RecordSummary?): Boolean = record?.portraitReason == "no person found"

/** The capture mode a shot's record names: Portrait when the shot carries the f-look's f-number, else [base]. */
internal fun recordMode(base: CaptureMode, portrait: Float?): CaptureMode = if (portrait != null) CaptureMode.Portrait else base
