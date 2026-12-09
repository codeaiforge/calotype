// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.codeaiforge.calotype.pages.viewfinder.api.ViewfinderPage
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme

/**
 * App layer: hosts navigation between pages.
 *
 * ponytail: the viewfinder is the only page so far; the navigation host arrives with the second.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Start the camera before the UI: its ~700 ms start-up then overlaps Compose and GL
        // (docs/performance-budgets.md). Without permission this records the failure and the
        // viewfinder asks for access.
        CameraController.get(this).start()
        enableEdgeToEdge()
        setContent { CalotypeTheme { ViewfinderPage() } }
    }
}
