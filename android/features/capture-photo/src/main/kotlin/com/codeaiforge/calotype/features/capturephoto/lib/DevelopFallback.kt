// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.lib

import uniffi.calotype_ffi.FfiException

/**
 * The class of a failed develop, as the record's "merge_fallback" reason (#83, ADR-0037): a short
 * fixed word, never the core's raw text (that stays in the log).
 */
internal fun fallbackReason(e: Exception): String = when {
    // The core's DevelopError::MismatchedFrames text; a core test keeps it from changing silently.
    e is FfiException.Develop && "differ in size or CFA" in e.msg -> MISMATCHED_FRAMES
    // The only invalid input a develop gets after capture is a malformed mask from the models.
    e is FfiException.InvalidInput -> MODELS
    else -> INTERNAL
}

internal const val MISMATCHED_FRAMES = "mismatched_frames"
internal const val MODELS = "models"
internal const val INTERNAL = "internal"

/**
 * [develop], or when it throws, [fallback] with the failure's [fallbackReason]; [failed] hears the
 * original error first. If the fallback fails too, its error is thrown with the original one
 * suppressed in it, so neither is lost.
 */
internal fun <T> developOrKeepOne(develop: () -> T, fallback: (reason: String) -> T, failed: (Exception) -> Unit): T = try {
    develop()
} catch (
    // Any failure of the merged develop, a Rust panic (InternalException) included.
    @Suppress("TooGenericExceptionCaught") e: Exception
) {
    failed(e)
    try {
        fallback(fallbackReason(e))
    } catch (
        @Suppress("TooGenericExceptionCaught") f: Exception
    ) {
        f.addSuppressed(e)
        throw f
    }
}
