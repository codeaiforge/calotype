// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.nativebridge

import android.hardware.HardwareBuffer
import com.codeaiforge.calotype.shared.camera.TakenFrames
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import uniffi.calotype_ffi.CopiedFrames
import uniffi.calotype_ffi.FrameMeta
import uniffi.calotype_ffi.GpuReport
import uniffi.calotype_ffi.capabilities as ffiCapabilities
import uniffi.calotype_ffi.ingestHardwareBuffers
import uniffi.calotype_ffi.keptFrameSize as ffiKeptFrameSize
import uniffi.calotype_ffi.loadKeptBurst
import uniffi.calotype_ffi.unpackKeptFrame
import uniffi.calotype_ffi.version as ffiVersion
import uniffi.calotype_ffi.whatChanged

/** The Rust image pipeline (core/), reached through UniFFI. Blocking: call off the main thread. */
object CalotypeCore {
    val version: String get() = ffiVersion()

    /** Runs the GPU self-test once, then reports the backend in use (ADR-0004). */
    fun capabilities(): GpuReport = ffiCapabilities()

    /**
     * Copies RAW frames (RAW_SENSOR HardwareBuffers) into the core. The images can be closed as
     * soon as this returns; call [CopiedFrames.develop] next, then close the result.
     */
    fun ingest(frames: List<HardwareBuffer>, metadata: List<FrameMeta>, device: String): CopiedFrames =
        HardwareBuffers.use(frames) { handles -> ingestHardwareBuffers(handles, metadata, device) }

    /**
     * Copies frames taken from the camera (`CameraController.takeFrames` or `takeNewest`)
     * with their per-frame metadata. [device] names the phone and camera in the record. The caller
     * still closes [taken].
     */
    fun ingest(taken: TakenFrames, device: String): CopiedFrames {
        val metadata = taken.timestampsNs.mapIndexed { i, ts ->
            frameMeta(taken.width, taken.height, ts, taken.results[i], taken.characteristics, taken.predictedBlurPx[i])
        }
        val buffers = taken.hardwareBuffers()
        try {
            return ingest(buffers, metadata, device)
        } finally {
            buffers.forEach { it.close() }
        }
    }

    /** Frames kept by [CopiedFrames.keepBurst], read back from [dir] for re-developing. */
    fun loadKept(dir: String, device: String): CopiedFrames = loadKeptBurst(dir, device)

    /** A kept frame's size as a plain DNG, read from its header. */
    fun keptFrameSize(frame: String): Long = ffiKeptFrameSize(frame).toLong()

    /** A kept frame unpacked to a plain DNG at [dng], for sharing; the kept frame stays. */
    fun unpackKept(frame: String, dng: String) {
        unpackKeptFrame(frame, dng)
    }

    /** What this pipeline version changes, for the re-develop screen. */
    val whatChanged: String get() = whatChanged()

    /**
     * One develop at a time, for the whole app: capture and re-develop share it, so two bursts
     * (about 560 MB each) are never in memory together (docs/performance-budgets.md).
     */
    val queue = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
}
