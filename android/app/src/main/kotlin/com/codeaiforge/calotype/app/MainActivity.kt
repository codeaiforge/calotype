// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.app

import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.features.describescene.api.AssistSettings
import com.codeaiforge.calotype.pages.assist.api.AssistPage
import com.codeaiforge.calotype.pages.assist.api.AssistResultPage
import com.codeaiforge.calotype.pages.calibration.api.CalibrationPage
import com.codeaiforge.calotype.pages.gallery.api.GalleryPage
import com.codeaiforge.calotype.pages.hardware.api.HardwarePage
import com.codeaiforge.calotype.pages.help.api.HelpPage
import com.codeaiforge.calotype.pages.legal.api.LegalPage
import com.codeaiforge.calotype.pages.legal.api.LicencesPage
import com.codeaiforge.calotype.pages.legal.api.LocationPage
import com.codeaiforge.calotype.pages.onboarding.api.CameraBusyPage
import com.codeaiforge.calotype.pages.onboarding.api.CameraOffPage
import com.codeaiforge.calotype.pages.onboarding.api.FirstLaunchPage
import com.codeaiforge.calotype.pages.onboarding.api.NoRawPage
import com.codeaiforge.calotype.pages.onboarding.api.StartScreen
import com.codeaiforge.calotype.pages.onboarding.api.startScreen
import com.codeaiforge.calotype.pages.redevelop.api.RedevelopPage
import com.codeaiforge.calotype.pages.review.api.ReviewPage
import com.codeaiforge.calotype.pages.settings.api.SettingsPage
import com.codeaiforge.calotype.pages.storage.api.StoragePage
import com.codeaiforge.calotype.pages.trash.api.TrashPage
import com.codeaiforge.calotype.pages.viewer.api.ViewerPage
import com.codeaiforge.calotype.pages.viewfinder.api.ViewfinderPage
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.config.readFlag
import com.codeaiforge.calotype.shared.hardware.HardwareProbe
import com.codeaiforge.calotype.shared.lib.VolumeKeys
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** App layer: hosts navigation between pages. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Start the camera before the UI: its ~700 ms start-up then overlaps Compose and GL
        // (docs/performance-budgets.md). Without permission this records the failure and the
        // viewfinder asks for access.
        CameraController.get(this).start()
        val debug = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        // Debug builds log the hardware snapshot once, off the main thread, to compare on the phone (ADR-0029).
        if (debug) CoroutineScope(Dispatchers.Default).launch { Log.i(TAG, "hardware: ${HardwareProbe.get(applicationContext)}") }
        enableEdgeToEdge()
        val start = startRoute()
        setContent {
            CalotypeTheme {
                val nav = rememberNavController()
                NavHost(nav, startDestination = start) {
                    onboarding(nav)
                    composable(VIEWFINDER) {
                        ViewfinderPage(
                            onOpenPhotos = { nav.navigate(PHOTOS) },
                            onOpenSettings = { nav.navigate(SETTINGS) },
                            onOpenAssist = { nav.navigate(ASSIST) },
                            onCameraBusy = { nav.showCameraBusy() }
                        )
                    }
                    assist(nav)
                    library(nav)
                    settings(nav, debug)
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
                    photo(nav)
                }
            }
        }
    }

    /**
     * The volume keys are the shutter while the viewfinder is shown (#102); anywhere else they stay
     * the volume. Down and up are both taken, so the system changes nothing on either.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!VolumeKeys.isVolume(event.keyCode)) return super.dispatchKeyEvent(event)
        return if (event.action == KeyEvent.ACTION_DOWN) {
            VolumeKeys.handle(event.keyCode, event.repeatCount) || super.dispatchKeyEvent(event)
        } else {
            VolumeKeys.active || super.dispatchKeyEvent(event)
        }
    }

    /** Onboarding until the camera question is answered; then the viewfinder, or Assist in "Assist mode". */
    private fun startRoute() = when (startScreen(this)) {
        StartScreen.Viewfinder -> if (readFlag(this, AssistSettings.START_IN_ASSIST, false)) ASSIST else VIEWFINDER
        StartScreen.FirstLaunch -> FIRST_LAUNCH
        StartScreen.CameraOff -> CAMERA_OFF
    }

    /** Settings (screen 9) and the pages it opens that nothing else does: Help (43), Location (18), Calibration, Hardware. */
    private fun NavGraphBuilder.settings(nav: NavHostController, debug: Boolean) {
        composable(SETTINGS) {
            SettingsPage(
                onBack = { nav.popBackStack() },
                onPrivacy = { nav.navigate(LEGAL) },
                onCalibrate = { nav.navigate(CALIBRATION) },
                onKeepRawFrames = { nav.navigate(STORAGE) },
                onLocation = { nav.navigate(LOCATION) },
                onHelp = { nav.navigate(HELP) },
                onHardware = if (debug) ({ nav.navigate(HARDWARE) }) else null
            )
        }
        if (debug) composable(HARDWARE) { HardwarePage(onBack = { nav.popBackStack() }) }
        composable(HELP) { HelpPage(onBack = { nav.popBackStack() }) }
        composable(CALIBRATION) { CalibrationPage(onDone = { nav.popBackStack() }, onCameraBusy = { nav.showCameraBusy() }) }
        composable(LOCATION) { LocationPage(onDone = { nav.popBackStack() }) }
    }

    /** Onboarding screens leave the back stack: they are answered, not returned to. */
    private fun NavHostController.replaceWith(route: String) = navigate(route) { popUpTo(0) }

    /** Screen 36 over the page that met the busy camera, once; Try again returns to that page. */
    private fun NavHostController.showCameraBusy() = navigate(CAMERA_BUSY) { launchSingleTop = true }

    /**
     * First launch (screen 6), camera access off (11), no RAW (38, once, on the way to the
     * viewfinder after access is allowed) and camera in use by another app (36).
     */
    private fun NavGraphBuilder.onboarding(nav: NavHostController) {
        composable(FIRST_LAUNCH) {
            FirstLaunchPage(
                onGranted = { nav.replaceWith(NO_RAW) },
                onDenied = { nav.replaceWith(CAMERA_OFF) },
                onPrivacy = { nav.navigate(LEGAL) }
            )
        }
        composable(CAMERA_OFF) {
            CameraOffPage(onGranted = { nav.replaceWith(NO_RAW) }, onViewPhotos = { nav.navigate(PHOTOS) })
        }
        composable(NO_RAW) { NoRawPage(onContinue = { nav.replaceWith(VIEWFINDER) }) }
        composable(CAMERA_BUSY) {
            // Back to the page that met the busy camera (viewfinder, Assist or Calibration); it retries.
            CameraBusyPage(onRetry = { nav.popBackStack() }, onViewPhotos = { nav.navigate(PHOTOS) })
        }
    }

    /** The library: Photos (screen 8), Recently deleted (27) and Storage (28). */
    private fun NavGraphBuilder.library(nav: NavHostController) {
        composable(PHOTOS) {
            GalleryPage(
                onBack = { nav.popBackStack() },
                onOpenPhoto = { nav.navigate("$VIEWER/${it.name}") },
                onRedevelop = { nav.navigate(REDEVELOP) },
                onOpenTrash = { nav.navigate(TRASH) },
                onOpenStorage = { nav.navigate(STORAGE) }
            )
        }
        composable(TRASH) { TrashPage(onBack = { nav.popBackStack() }) }
        composable(STORAGE) { StoragePage(onBack = { nav.popBackStack() }) }
    }

    /** One photo: the viewer (screen 25) and its before/after review (screen 2). */
    private fun NavGraphBuilder.photo(nav: NavHostController) {
        composable("$VIEWER/{$NAME}") { entry ->
            val photo = Photo(checkNotNull(entry.arguments?.getString(NAME)))
            ViewerPage(
                photo,
                onBack = { nav.popBackStack() },
                onCompare = { nav.navigate("$REVIEW/${it.name}") },
                onDeleted = { nav.popBackStack() }
            )
        }
        composable("$REVIEW/{$NAME}") { entry ->
            val photo = Photo(checkNotNull(entry.arguments?.getString(NAME)))
            ReviewPage(photo, onBack = { nav.popBackStack() }, onDeleted = { nav.popBackStack() })
        }
    }

    /** Assist (screens 5, 15). Opened at start ("Assist mode"), Back leads to the viewfinder, not out. */
    private fun NavGraphBuilder.assist(nav: NavHostController) {
        composable(ASSIST) {
            BackHandler(enabled = nav.previousBackStackEntry == null) { nav.navigate(VIEWFINDER) { popUpTo(0) } }
            AssistPage(onSaved = { nav.navigate("$ASSIST_RESULT/${it.name}") }, onCameraBusy = { nav.showCameraBusy() })
        }
        composable("$ASSIST_RESULT/{$NAME}") { entry ->
            val photo = Photo(checkNotNull(entry.arguments?.getString(NAME)))
            AssistResultPage(photo, onBack = { nav.popBackStack() }, onTakeAnother = { nav.popBackStack() })
        }
    }

    private companion object {
        const val VIEWFINDER = "viewfinder"
        const val FIRST_LAUNCH = "first-launch"
        const val CAMERA_OFF = "camera-off"
        const val CAMERA_BUSY = "camera-busy"
        const val NO_RAW = "no-raw"
        const val PHOTOS = "photos"
        const val SETTINGS = "settings"
        const val LEGAL = "legal"
        const val LICENCES = "licences"
        const val LOCATION = "location"
        const val REVIEW = "review"
        const val VIEWER = "viewer"
        const val REDEVELOP = "redevelop"
        const val TRASH = "trash"
        const val STORAGE = "storage"
        const val CALIBRATION = "calibration"
        const val ASSIST = "assist"
        const val ASSIST_RESULT = "assist-result"
        const val NAME = "name"
        const val HARDWARE = "hardware"
        const val HELP = "help"
        const val TAG = "CalotypeHardware"
    }
}
