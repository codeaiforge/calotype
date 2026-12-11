// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.app

import android.content.pm.PackageManager
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Privacy & legal says "Internet access: not requested" (docs/privacy/data-inventory.md).
 * v1 has no online feature (ADR-0022), so the merged manifest must not ask.
 */
@RunWith(RobolectricTestRunner::class)
class NoNetworkTest {
    @Test
    fun the_app_does_not_request_internet_access() {
        val context = RuntimeEnvironment.getApplication()
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        assertFalse(info.requestedPermissions.orEmpty().contains(android.Manifest.permission.INTERNET))
    }
}
