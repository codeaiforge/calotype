// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.gl

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLSurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.concurrent.atomic.AtomicReference

/** The viewfinder shaders use GLSL ES 3.00. */
private const val GLES_VERSION = 3

@SuppressLint("ViewConstructor")
private class ViewfinderView(context: Context, onSurfaceTexture: (SurfaceTexture) -> Unit, onFirstFrame: () -> Unit) :
    GLSurfaceView(context) {
    val renderer = ViewfinderRenderer(onSurfaceTexture, onFirstFrame) { requestRender() }

    init {
        setEGLContextClientVersion(GLES_VERSION)
        preserveEGLContextOnPause = false
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    override fun onPause() {
        queueEvent { renderer.onPause() }
        super.onPause()
    }
}

/**
 * The live preview with overlays, drawn by the GPU. [onSurfaceTexture] delivers a new texture
 * every time the view (re)starts: give it to the camera. [onFirstFrame] fires once a camera frame
 * is on screen. [zoom] shows the centre 1/zoom of the camera image (a crop, nothing more).
 * Pauses with the lifecycle.
 */
@Composable
fun ViewfinderSurface(
    overlays: OverlayFlags,
    roll: Float,
    contentAspect: Float,
    onSurfaceTexture: (SurfaceTexture) -> Unit,
    onFirstFrame: () -> Unit,
    modifier: Modifier = Modifier,
    zoom: Float = 1f
) {
    val density = LocalDensity.current.density
    val view = remember { AtomicReference<ViewfinderView?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> view.get()?.onResume()
                    Lifecycle.Event.ON_PAUSE -> view.get()?.onPause()
                    else -> Unit
                }
            }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    AndroidView(
        factory = { ViewfinderView(it, onSurfaceTexture, onFirstFrame).also(view::set) },
        update = {
            it.renderer.overlays = overlays
            it.renderer.roll = roll
            it.renderer.contentAspect = contentAspect
            it.renderer.density = density
            it.renderer.zoom = zoom
            it.requestRender()
        },
        onRelease = { it.onPause() },
        modifier = modifier.semantics { contentDescription = "Camera preview" }
    )
}
