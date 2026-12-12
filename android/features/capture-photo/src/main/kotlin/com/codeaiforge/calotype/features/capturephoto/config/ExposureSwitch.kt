// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.config

/**
 * A/B switch for the frames' exposure rule (#97, ADR-0035). On: when the rule picks frames longer
 * than the preview's (dim and steady only), they are taken after the press ("Hold still"). Off:
 * every burst comes from the ring at the camera's own exposure; the rule's choice is still
 * logged and recorded, marked as switched off, so the two can be compared on the phone.
 *
 * Off until the OIS share and blur budget are measured on the phone with gyro data
 * (docs/tests/burst-exposure.md, "To do on the Redmi"); a build with it on does that.
 */
internal const val EXPOSURE_AFTER_PRESS = false
