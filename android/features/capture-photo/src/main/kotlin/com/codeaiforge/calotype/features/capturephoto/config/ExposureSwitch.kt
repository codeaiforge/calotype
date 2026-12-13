// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.config

import android.content.Context
import android.content.pm.ApplicationInfo
import java.io.File

/**
 * Switch for the frames' exposure rule (#97, ADR-0035). On: when the rule picks frames longer than
 * the preview's (dim and steady only), they are taken after the press ("Hold still"). Off: every
 * burst comes from the ring at the camera's own exposure; the rule's choice is still logged and
 * recorded, marked as switched off.
 *
 * On since the phone A/B (docs/tests/burst-exposure.md): less noise, the same detail.
 */
internal const val EXPOSURE_AFTER_PRESS = true

/**
 * The switch for one shot. Debug builds turn it off while `files/after-press-off` exists
 * (`adb shell run-as <package> touch files/after-press-off`), so an A/B run can alternate shot by
 * shot in the same light and framing without reinstalling.
 */
internal fun exposureAfterPress(context: Context): Boolean = EXPOSURE_AFTER_PRESS &&
    !(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 && File(context.filesDir, "after-press-off").exists())
