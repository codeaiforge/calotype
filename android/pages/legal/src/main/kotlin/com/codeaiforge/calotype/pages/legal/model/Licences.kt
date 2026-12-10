// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.legal.model

import org.json.JSONObject

/** Third-party code shipped in the app, and the licences it comes under. */
data class Component(val name: String, val version: String, val licenceIds: List<String>)

data class Licence(val id: String, val name: String, val text: String)

data class LicenceSet(val components: List<Component>, val licences: Map<String, Licence>) {
    operator fun plus(other: LicenceSet) = LicenceSet(components + other.components, licences + other.licences)

    companion object {
        val Empty = LicenceSet(emptyList(), emptyMap())
    }
}

/** The Android dependencies, from `aboutlibraries.json` (AboutLibraries Gradle plugin, ADR-0017). */
fun parseAboutLibraries(json: String): LicenceSet {
    val o = JSONObject(json)
    val libs = o.getJSONArray("libraries")
    val components =
        (0 until libs.length()).map(libs::getJSONObject).map { lib ->
            val ids = lib.optJSONArray("licenses")
            Component(
                name = lib.optString("name").ifBlank { lib.getString("uniqueId") },
                version = lib.optString("artifactVersion"),
                licenceIds = ids?.let { a -> (0 until a.length()).map(a::getString) }.orEmpty()
            )
        }
    val lic = o.optJSONObject("licenses") ?: JSONObject()
    val licences =
        lic.keys().asSequence().associateWith { id ->
            val l = lic.getJSONObject(id)
            Licence(id, l.optString("name").ifBlank { id }, l.optString("content").ifBlank { l.optString("url") })
        }
    return LicenceSet(components.sortedBy { it.name.lowercase() }, licences)
}
