// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/**
 * App layer: hosts navigation between pages.
 *
 * ponytail: shows a placeholder until the viewfinder page exists (M5); the navigation
 * host arrives with the second page.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CalotypeTheme {
                Box(Modifier.fillMaxSize().background(CalotypeColor.BgCanvas), contentAlignment = Alignment.Center) {
                    Text("Calotype", style = CalotypeType.Text14Semibold, color = CalotypeColor.TextPrimary)
                }
            }
        }
    }
}
