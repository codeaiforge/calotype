// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.legal.api

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.codeaiforge.calotype.entities.consent.api.LocationInPhotos
import com.codeaiforge.calotype.features.grantpermissions.api.rememberLocationRequest
import com.codeaiforge.calotype.features.managestorage.api.deleteAllAppData
import com.codeaiforge.calotype.pages.legal.model.LicenceSet
import com.codeaiforge.calotype.pages.legal.model.parseAboutLibraries
import com.codeaiforge.calotype.pages.legal.ui.LegalScreen
import com.codeaiforge.calotype.pages.legal.ui.LicencesScreen
import com.codeaiforge.calotype.pages.legal.ui.LocationScreen
import com.codeaiforge.calotype.pages.legal.ui.RemoveOnShare
import com.codeaiforge.calotype.shared.config.rememberFlag
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

/** Screen 16: what leaves the phone (including whether photos get a place), the licences and "Delete all app data". */
@Composable
fun LegalPage(onBack: () -> Unit, onLicences: () -> Unit, onDeletedAll: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    LegalScreen(
        onBack = onBack,
        onLicences = onLicences,
        onDeleteAll = {
            scope.launch {
                withContext(Dispatchers.IO) { deleteAllAppData(context) }
                message = "All app data deleted."
                onDeletedAll()
            }
        },
        message = message,
        locationOn = remember { LocationInPhotos.isOn(context) }
    )
}

/**
 * Screen 18: why the app would like the place, before Android asks. "Location in photos" turns on
 * only when Android allows at least an approximate place; [onDone] in every case.
 */
@Composable
fun LocationPage(onDone: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var removeOnShare by rememberFlag(LocationInPhotos.REMOVE_ON_SHARE, true)
    val request =
        rememberLocationRequest { granted ->
            if (granted) LocationInPhotos.set(context, true)
            onDone()
        }
    LocationScreen(RemoveOnShare(removeOnShare) { removeOnShare = it }, onContinue = request, onNotNow = onDone)
}

/** The open-source licences, read from the files the build generates (ADR-0017). */
@Composable
fun LicencesPage(onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val sections by produceState(emptyList<Pair<String, LicenceSet>>()) {
        value =
            withContext(Dispatchers.IO) {
                listOf("Android app" to androidLicences(context), "Image core (Rust)" to rustLicences(context))
            }
    }
    LicencesScreen(sections, onBack)
}

// The AboutLibraries plugin puts aboutlibraries.json into the app module's raw resources.
private fun androidLicences(context: Context): LicenceSet = read {
    val id = context.resources.getIdentifier("aboutlibraries", "raw", context.packageName)
    if (id == 0) LicenceSet.Empty else parseAboutLibraries(context.resources.openRawResource(id).bufferedReader().use { it.readText() })
}

// tools/scripts/build-native.sh writes it next to the native library, as an asset.
private fun rustLicences(context: Context): LicenceSet = read {
    parseAboutLibraries(context.assets.open("licences/rust.json").bufferedReader().use { it.readText() })
}

private fun read(block: () -> LicenceSet): LicenceSet = try {
    block()
} catch (_: IOException) {
    LicenceSet.Empty
} catch (_: JSONException) {
    LicenceSet.Empty
}
