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
import com.codeaiforge.calotype.pages.calibration.api.CalibrationPage
import com.codeaiforge.calotype.pages.gallery.api.GalleryPage
import com.codeaiforge.calotype.pages.legal.api.LegalPage
import com.codeaiforge.calotype.pages.legal.api.LicencesPage
import com.codeaiforge.calotype.pages.onboarding.api.CameraOffPage
import com.codeaiforge.calotype.pages.onboarding.api.FirstLaunchPage
import com.codeaiforge.calotype.pages.onboarding.api.StartScreen
import com.codeaiforge.calotype.pages.onboarding.api.startScreen
import com.codeaiforge.calotype.pages.redevelop.api.RedevelopPage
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
        val start =
            when (startScreen(this)) {
                StartScreen.Viewfinder -> VIEWFINDER
                StartScreen.FirstLaunch -> FIRST_LAUNCH
                StartScreen.CameraOff -> CAMERA_OFF
            }
        setContent {
            CalotypeTheme {
                val nav = rememberNavController()
                // Onboarding screens leave the back stack once the camera question is answered.
                val replaceWith = { route: String -> nav.navigate(route) { popUpTo(0) } }
                NavHost(nav, startDestination = start) {
                    composable(FIRST_LAUNCH) {
                        FirstLaunchPage(
                            onGranted = { replaceWith(VIEWFINDER) },
                            onDenied = { replaceWith(CAMERA_OFF) },
                            onPrivacy = { nav.navigate(LEGAL) }
                        )
                    }
                    composable(CAMERA_OFF) {
                        CameraOffPage(onGranted = { replaceWith(VIEWFINDER) }, onViewPhotos = { nav.navigate(PHOTOS) })
                    }
                    composable(VIEWFINDER) {
                        ViewfinderPage(onOpenPhotos = { nav.navigate(PHOTOS) }, onOpenSettings = { nav.navigate(SETTINGS) })
                    }
                    composable(PHOTOS) {
                        GalleryPage(
                            onBack = { nav.popBackStack() },
                            onOpenPhoto = { nav.navigate("$REVIEW/${it.name}") },
                            onRedevelop = { nav.navigate(REDEVELOP) }
                        )
                    }
                    composable(SETTINGS) {
                        SettingsPage(onBack = {
                            nav.popBackStack()
                        }, onPrivacy = { nav.navigate(LEGAL) }, onCalibrate = { nav.navigate(CALIBRATION) })
                    }
                    composable(CALIBRATION) { CalibrationPage(onDone = { nav.popBackStack() }) }
                    composable(LEGAL) {
                        LegalPage(
                            onBack = { nav.popBackStack() },
                            onLicences = { nav.navigate(LICENCES) },
                            // Settings were reset with the rest: start again at the viewfinder.
                            onDeletedAll = { if (!nav.popBackStack(VIEWFINDER, inclusive = false)) nav.popBackStack() }
                        )
                    }
                    composable(LICENCES) { LicencesPage(onBack = { nav.popBackStack() }) }
                    composable(REDEVELOP) { RedevelopPage(onBack = { nav.popBackStack() }) }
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
        const val FIRST_LAUNCH = "first-launch"
        const val CAMERA_OFF = "camera-off"
        const val PHOTOS = "photos"
        const val SETTINGS = "settings"
        const val LEGAL = "legal"
        const val LICENCES = "licences"
        const val REVIEW = "review"
        const val REDEVELOP = "redevelop"
        const val CALIBRATION = "calibration"
        const val NAME = "name"
    }
}
