// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.grantpermissions.api

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable

/**
 * Asks Android for location, after the explanation (Figma screen 18). Precise or approximate:
 * either one counts as allowed, so [onResult] is true if the user granted at least approximate.
 * ACCESS_MEDIA_LOCATION comes along so the app can read the place back from its own photos (to
 * remove it when sharing, ADR-0023); it is not needed for [onResult].
 */
@Composable
fun rememberLocationRequest(onResult: (Boolean) -> Unit): () -> Unit {
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
            onResult(LOCATION.any { answers[it] == true })
        }
    return { launcher.launch((LOCATION + Manifest.permission.ACCESS_MEDIA_LOCATION).toTypedArray()) }
}

private val LOCATION = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
