// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.codeaiforge.calotype.pages.viewfinder.api.ViewfinderPage
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme

/**
 * App layer: hosts navigation between pages.
 *
 * ponytail: the viewfinder is the only page so far; the navigation host arrives with the second.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { CalotypeTheme { ViewfinderPage() } }
    }
}
