// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.lib

/** A position: degrees (WGS 84), metres above sea level when known, and when it was fixed (UTC ms). */
data class GeoFix(val latitude: Double, val longitude: Double, val altitude: Double?, val timeMs: Long)
