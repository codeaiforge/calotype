// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.calibration.api

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.view.Surface
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.codeaiforge.calotype.features.calibratelens.api.AREAS
import com.codeaiforge.calotype.features.calibratelens.api.CalibrateLens
import com.codeaiforge.calotype.pages.calibration.ui.BOARD_ADDRESS
import com.codeaiforge.calotype.pages.calibration.ui.CalibrationScreen
import com.codeaiforge.calotype.pages.calibration.ui.Corner
import com.codeaiforge.calotype.pages.calibration.ui.Step
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.CameraState
import com.codeaiforge.calotype.shared.camera.Facing
import com.codeaiforge.calotype.shared.gl.OverlayFlags
import com.codeaiforge.calotype.shared.gl.ViewfinderSurface
import com.codeaiforge.calotype.shared.ui.components.CalotypeDialog
import com.codeaiforge.calotype.shared.ui.components.DialogTone

private const val BOARD_PDF = "checkerboard-a4.pdf"

/**
 * Settings → Calibrate ultra-wide (#36): three steps on the ultra-wide, which this page selects
 * while it is open and gives back afterwards. Offline; only board corners are kept.
 */
@Composable
fun CalibrationPage(onDone: () -> Unit, onCameraBusy: () -> Unit) {
    val context = LocalContext.current
    // An old InUse is forgotten here: this page's start decides afresh (Figma screen 36).
    val camera = remember { CameraController.get(context).apply { retry() } }
    val ultraWide = remember { camera.backChoices.firstOrNull { it.zoom < 1f } }
    if (ultraWide == null) {
        onDone()
        return
    }
    val calibrate = remember { CalibrateLens(context.applicationContext, camera, ultraWide.id) }
    DisposableEffect(Unit) {
        val before = camera.backChoices.find { it.id == camera.selected.value }
        if (camera.facing.value == Facing.Front) camera.switchFacing()
        camera.select(ultraWide)
        onDispose {
            calibrate.stop()
            before?.let(camera::select)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { camera.start() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { camera.close() }
    LaunchedEffect(camera) { camera.state.collect { if (it == CameraState.InUse) onCameraBusy() } }

    val state by calibrate.state.collectAsStateWithLifecycle()
    var filling by remember { mutableStateOf(state.shots > 0) }
    var confirmStop by remember { mutableStateOf(false) }
    val result = state.result
    val step =
        when {
            result != null -> Step.Result(result.bendBefore, result.bendAfter)
            filling -> Step.Fill(state.shotsPerArea, state.board?.map { Corner(it.x, it.y) })
            else -> Step.Ready
        }
    LaunchedEffect(filling, result) { if (filling && result == null) calibrate.start() }

    CalibrationScreen(
        step = step,
        onCancel = { if (step is Step.Fill && state.shots > 0) confirmStop = true else onDone() },
        onReady = { filling = true },
        onShowOnScreen = { copyAddress(context) },
        onPrint = { printBoard(context) },
        onUse = {
            calibrate.accept()
            onDone()
        },
        onTryAgain = { calibrate.discard() },
        preview = { LivePreview(camera) }
    )
    if (confirmStop) {
        StopDialog(state.areasDone, onKeep = {
            calibrate.keepForLater()
            onDone()
        }, onDiscard = {
            calibrate.discard()
            onDone()
        })
    }
}

/** Figma screen 22: progress is kept unless the user discards it. */
@Composable
private fun StopDialog(areasDone: Int, onKeep: () -> Unit, onDiscard: () -> Unit) = CalotypeDialog(
    title = "Stop calibration?",
    body = "$areasDone of $AREAS areas are done. Keep them and finish later, or discard them and start again next time.",
    confirmLabel = "Keep for later",
    cancelLabel = "Discard",
    tone = DialogTone.Neutral,
    onConfirm = onKeep,
    onDismiss = onDiscard
)

/** The ultra-wide's live view; a new surface once the camera has switched to it. */
@Composable
private fun LivePreview(camera: CameraController) {
    var surface by remember { mutableStateOf<Surface?>(null) }
    val selected by camera.selected.collectAsStateWithLifecycle()
    key(selected) {
        UltraWideSurface(camera) {
            surface?.release()
            surface = it
        }
    }
}

@Composable
private fun UltraWideSurface(camera: CameraController, onSurface: (Surface) -> Unit) {
    val preview = camera.previewSize
    val aspect = if (camera.sensorOrientation % 180 !=
        0
    ) {
        preview.height.toFloat() / preview.width
    } else {
        preview.width.toFloat() / preview.height
    }
    ViewfinderSurface(
        overlays = OverlayFlags(grid = false, level = false, zebra = false, peaking = false),
        roll = 0f,
        contentAspect = aspect,
        onSurfaceTexture = { texture ->
            texture.setDefaultBufferSize(preview.width, preview.height)
            onSurface(Surface(texture).also(camera::attachPreview))
        },
        onFirstFrame = {},
        modifier = Modifier.fillMaxSize()
    )
}

/** "Show on a screen": the address goes to the clipboard, to open on a laptop or tablet. */
private fun copyAddress(context: Context) {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard.setPrimaryClip(ClipData.newPlainText("Calibration board", "https://$BOARD_ADDRESS"))
    Toast.makeText(context, "Address copied: $BOARD_ADDRESS", Toast.LENGTH_LONG).show()
}

/** "Print A4": Android's print dialog with the bundled vector PDF (also offers "Save as PDF"). */
private fun printBoard(context: Context) {
    val attributes =
        PrintAttributes
            .Builder()
            .setMediaSize(PrintAttributes.MediaSize.ISO_A4.asLandscape())
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .build()
    context.getSystemService(PrintManager::class.java).print("Calotype checkerboard", BoardPdf(context), attributes)
}

/** Streams the board PDF from the app's assets to the print system. */
private class BoardPdf(private val context: Context) : PrintDocumentAdapter() {
    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback,
        extras: Bundle?
    ) {
        val info = PrintDocumentInfo.Builder(BOARD_PDF).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(1).build()
        callback.onLayoutFinished(info, oldAttributes != newAttributes)
    }

    override fun onWrite(
        pages: Array<out PageRange>?,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback
    ) {
        context.assets.open(BOARD_PDF).use { input ->
            ParcelFileDescriptor.AutoCloseOutputStream(destination).use { input.copyTo(it) }
        }
        callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
    }
}
