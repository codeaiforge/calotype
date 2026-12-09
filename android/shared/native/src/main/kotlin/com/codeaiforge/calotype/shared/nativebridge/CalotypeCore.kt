// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.nativebridge

import android.hardware.HardwareBuffer
import uniffi.calotype_ffi.CopiedFrames
import uniffi.calotype_ffi.FrameMeta
import uniffi.calotype_ffi.GpuReport
import uniffi.calotype_ffi.capabilities as ffiCapabilities
import uniffi.calotype_ffi.ingestHardwareBuffers
import uniffi.calotype_ffi.version as ffiVersion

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
}
