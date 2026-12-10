// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.legal

import com.codeaiforge.calotype.pages.legal.model.parseAboutLibraries
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LicencesTest {
    @Test
    fun reads_the_aboutlibraries_shape_sorted_by_name() {
        val json =
            """
            {"libraries":[
              {"uniqueId":"io.b:b","name":"beta","artifactVersion":"2","licenses":["MIT"]},
              {"uniqueId":"io.a:a","artifactVersion":"1","licenses":[]}
            ],
             "licenses":{"MIT":{"name":"MIT License","content":"Permission is hereby granted"}}}
            """.trimIndent()
        val set = parseAboutLibraries(json)
        assertEquals(listOf("beta", "io.a:a"), set.components.map { it.name })
        assertEquals("MIT License", set.licences.getValue("MIT").name)
        assertEquals(listOf("MIT"), set.components.first().licenceIds)
    }
}
