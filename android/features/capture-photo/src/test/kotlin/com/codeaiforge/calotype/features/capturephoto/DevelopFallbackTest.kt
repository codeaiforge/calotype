// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto

import com.codeaiforge.calotype.features.capturephoto.lib.INTERNAL
import com.codeaiforge.calotype.features.capturephoto.lib.MISMATCHED_FRAMES
import com.codeaiforge.calotype.features.capturephoto.lib.MODELS
import com.codeaiforge.calotype.features.capturephoto.lib.developOrKeepOne
import com.codeaiforge.calotype.features.capturephoto.lib.fallbackReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import uniffi.calotype_ffi.FfiException
import uniffi.calotype_ffi.InternalException

/** #83: a failed develop keeps one frame, with a fixed reason; a failed fallback loses no error. */
class DevelopFallbackTest {
    @Test
    fun reasons_are_fixed_classes_not_the_cores_text() {
        assertEquals(MISMATCHED_FRAMES, fallbackReason(FfiException.Develop("frames differ in size or CFA layout")))
        assertEquals(MODELS, fallbackReason(FfiException.InvalidInput("skin mask 3x3 needs 9 values, got 4")))
        assertEquals(INTERNAL, fallbackReason(InternalException("Rust panic")))
        assertEquals(INTERNAL, fallbackReason(FfiException.Develop("image buffer")))
    }

    @Test
    fun a_merged_develop_needs_no_fallback() {
        assertEquals("merged", developOrKeepOne({ "merged" }, { error("not called") }, { error("not called") }))
    }

    @Test
    fun a_failed_develop_keeps_one_frame_and_logs_the_cause() {
        val cause = FfiException.Develop("frames differ in size or CFA layout")
        var logged: Exception? = null
        val photo = developOrKeepOne({ throw cause }, { reason -> "one frame: $reason" }, { logged = it })
        assertEquals("one frame: $MISMATCHED_FRAMES", photo)
        assertSame(cause, logged)
    }

    @Test
    fun a_failed_fallback_keeps_the_original_error() {
        val cause = InternalException("Rust panic")
        val second = IllegalStateException("fallback failed")
        val thrown = assertThrows(IllegalStateException::class.java) {
            developOrKeepOne<String>({ throw cause }, { throw second }, {})
        }
        assertSame(second, thrown)
        assertSame(cause, thrown.suppressed.single())
    }
}
