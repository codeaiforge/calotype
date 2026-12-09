// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.nativebridge

import android.hardware.HardwareBuffer
import uniffi.calotype_ffi.releaseHardwareBuffer

/**
 * Hands `HardwareBuffer`s to the Rust core without copying their memory (ADR-0005): each buffer
 * becomes a native handle that Rust locks and reads. [use] releases every handle after the block
 * returns, so Rust never sees a released buffer.
 */
object HardwareBuffers {
    init {
        System.loadLibrary("calotype_ffi")
    }

    @JvmStatic
    private external fun nativeAcquire(buffer: HardwareBuffer): Long

    inline fun <T> use(buffers: List<HardwareBuffer>, block: (List<ULong>) -> T): T {
        val handles = buffers.map { acquire(it) }
        try {
            return block(handles)
        } finally {
            handles.forEach { releaseHardwareBuffer(it) }
        }
    }

    @PublishedApi
    internal fun acquire(buffer: HardwareBuffer): ULong {
        val handle = nativeAcquire(buffer)
        check(handle != 0L) { "HardwareBuffer could not be acquired" }
        return handle.toULong()
    }
}
