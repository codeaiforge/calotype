// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.describescene.api

/** Settings › Accessibility (Figma screen 9), read by Assist; all kept with the app's other flags. */
object AssistSettings {
    /** "Assist mode": the app opens in Assist instead of the viewfinder. Off by default. */
    const val START_IN_ASSIST = "assist_start"

    /** "Spoken guidance": Assist speaks its guidance and descriptions. On by default. */
    const val SPOKEN_GUIDANCE = "assist_speech"

    /** "Vibration cues": a tick when guidance changes, a confirm when ready. On by default. */
    const val VIBRATION_CUES = "assist_haptics"

    /** Assist's "Auto-shoot" button. On by default. */
    const val AUTO_SHOOT = "assist_auto_shoot"
}
