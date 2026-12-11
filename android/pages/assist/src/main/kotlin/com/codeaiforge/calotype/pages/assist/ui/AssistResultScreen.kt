// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.assist.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget

/**
 * Figma screen 15, Assist — photo description. "Ask a question" needs an online path (none in v1, ADR-0022) and
 * is not shown until it exists.
 */
@Composable
fun AssistResultScreen(
    photo: ImageBitmap?,
    text: ResultText?,
    onBack: () -> Unit,
    onReadAgain: () -> Unit,
    onShare: () -> Unit,
    onTakeAnother: () -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(CalotypeColor.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier.heightIn(
                    min = MinTouchTarget
                ).clickable(role = Role.Button, onClick = onBack).padding(horizontal = 12.dp)
            ) {
                Text("‹ Camera", style = CalotypeType.Text18Semibold, color = CalotypeColor.White)
            }
            Spacer(Modifier.weight(1f))
            Text(
                "Photo saved",
                style = CalotypeType.Text15Semibold,
                color = CalotypeColor.AccentDefault,
                modifier = Modifier.padding(end = 16.dp)
            )
        }
        Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(300.dp).background(CalotypeColor.Surface6)) {
            photo?.let {
                Image(
                    it,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().semantics { contentDescription = "The photo just taken" }
                )
            }
        }
        AssistCard(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp)) {
            if (text == null) {
                Text("Describing the photo…", style = CalotypeType.Text17Body, color = CalotypeColor.Black)
            } else {
                Labelled("SURE", text.sure, strong = true)
                text.notSure?.let {
                    Spacer(Modifier.height(12.dp))
                    Labelled("NOT SURE", it, strong = false)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(16.dp)) {
            AssistButton("Read again", onReadAgain, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AssistButton("Share", onShare, Modifier.weight(1f), primary = true)
                AssistButton("Take another", onTakeAnother, Modifier.weight(1f))
            }
        }
    }
}
