// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.managestorage.api

import android.content.Context
import com.codeaiforge.calotype.shared.config.clearFlags
import com.codeaiforge.calotype.shared.storage.deleteAppFiles

/**
 * "Delete all app data" (Privacy & legal, docs/privacy/data-inventory.md): every processing
 * record, single-frame image and setting Calotype keeps in its private storage. Photos in the
 * phone's gallery belong to the user and stay; Calotype no longer lists them afterwards.
 */
fun deleteAllAppData(context: Context) {
    deleteAppFiles(context)
    clearFlags(context)
}
