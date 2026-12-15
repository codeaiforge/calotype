// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.lib

import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary

/**
 * True when the portrait step found nobody to blur around (#78): the message "No person found" is
 * shown. Not for "no person mask" (the models were unavailable): that says nothing about the scene.
 */
internal fun noPersonFound(record: RecordSummary?): Boolean = record?.portraitReason == "no person found"
