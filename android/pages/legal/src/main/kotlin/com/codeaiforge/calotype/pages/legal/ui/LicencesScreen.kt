// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.legal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codeaiforge.calotype.pages.legal.model.Component
import com.codeaiforge.calotype.pages.legal.model.LicenceSet
import com.codeaiforge.calotype.shared.ui.components.PageTopBar
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/**
 * Open-source licences (no Figma frame; built from the Settings/legal tokens): the Android
 * dependencies and the Rust image core, each with its licences. Tap one for the licence text.
 */
@Composable
fun LicencesScreen(sections: List<Pair<String, LicenceSet>>, onBack: () -> Unit) {
    var open by remember { mutableStateOf<Pair<Component, LicenceSet>?>(null) }
    Column(Modifier.fillMaxSize().background(CalotypeColor.BgCanvas)) {
        PageTopBar("Open-source licences", onBack, style = CalotypeType.Readout22Semibold)
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
            for ((title, set) in sections) {
                item(key = title) {
                    Text(
                        title.uppercase(),
                        style = CalotypeType.Text12Semibold.copy(letterSpacing = 0.72.sp),
                        color = CalotypeColor.TextSecondary,
                        modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 6.dp).semantics { heading() }
                    )
                }
                items(set.components, key = { "$title/${it.name}/${it.version}" }) { c ->
                    Column(
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button) { open = c to set }
                            .padding(horizontal = 20.dp, vertical = 8.dp)
                    ) {
                        Text("${c.name} ${c.version}".trim(), style = CalotypeType.Text14Regular, color = CalotypeColor.TextPrimary)
                        Text(
                            c.licenceIds.joinToString { set.licences[it]?.name ?: it }.ifBlank { "Licence not stated" },
                            style = CalotypeType.Text12Regular,
                            color = CalotypeColor.TextSecondary
                        )
                    }
                    HorizontalDivider(color = CalotypeColor.Surface5, modifier = Modifier.padding(horizontal = 20.dp))
                }
            }
        }
    }
    open?.let { (c, set) ->
        AlertDialog(
            onDismissRequest = { open = null },
            containerColor = CalotypeColor.Surface2,
            title = { Text(c.name, style = CalotypeType.Text15Semibold, color = CalotypeColor.TextPrimary) },
            text = {
                Text(
                    c.licenceIds.joinToString("\n\n") { id -> set.licences[id]?.let { "${it.name}\n\n${it.text}" } ?: id },
                    style = CalotypeType.Text12Regular,
                    color = CalotypeColor.TextSecondary,
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    open = null
                }) { Text("Close", style = CalotypeType.Text14Regular, color = CalotypeColor.AccentDefault) }
            }
        )
    }
}
