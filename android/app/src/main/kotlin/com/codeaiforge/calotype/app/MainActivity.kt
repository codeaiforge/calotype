// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.pages.gallery.api.GalleryPage
import com.codeaiforge.calotype.pages.legal.api.LegalPage
import com.codeaiforge.calotype.pages.legal.api.LicencesPage
import com.codeaiforge.calotype.pages.review.api.ReviewPage
import com.codeaiforge.calotype.pages.settings.api.SettingsPage
import com.codeaiforge.calotype.pages.viewfinder.api.ViewfinderPage
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme

/** App layer: hosts navigation between pages. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Start the camera before the UI: its ~700 ms start-up then overlaps Compose and GL
        // (docs/performance-budgets.md). Without permission this records the failure and the
        // viewfinder asks for access.
        CameraController.get(this).start()
        enableEdgeToEdge()
        setContent {
            CalotypeTheme {
                val nav = rememberNavController()
                NavHost(nav, startDestination = VIEWFINDER) {
                    composable(VIEWFINDER) {
                        ViewfinderPage(onOpenPhotos = { nav.navigate(PHOTOS) }, onOpenSettings = { nav.navigate(SETTINGS) })
                    }
                    composable(PHOTOS) {
                        GalleryPage(onBack = { nav.popBackStack() }, onOpenPhoto = { nav.navigate("$REVIEW/${it.name}") })
                    }
                    composable(SETTINGS) { SettingsPage(onBack = { nav.popBackStack() }, onPrivacy = { nav.navigate(LEGAL) }) }
                    composable(LEGAL) {
                        LegalPage(
                            onBack = { nav.popBackStack() },
                            onLicences = { nav.navigate(LICENCES) },
                            // Settings were reset with the rest: start again at the viewfinder.
                            onDeletedAll = { nav.popBackStack(VIEWFINDER, inclusive = false) }
                        )
                    }
                    composable(LICENCES) { LicencesPage(onBack = { nav.popBackStack() }) }
                    composable("$REVIEW/{$NAME}") { entry ->
                        val photo = Photo(checkNotNull(entry.arguments?.getString(NAME)))
                        ReviewPage(photo, onBack = { nav.popBackStack() }, onDeleted = { nav.popBackStack() })
                    }
                }
            }
        }
    }

    private companion object {
        const val VIEWFINDER = "viewfinder"
        const val PHOTOS = "photos"
        const val SETTINGS = "settings"
        const val LEGAL = "legal"
        const val LICENCES = "licences"
        const val REVIEW = "review"
        const val NAME = "name"
    }
}
