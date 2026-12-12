// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.help.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codeaiforge.calotype.pages.help.model.ANSWERS
import com.codeaiforge.calotype.pages.help.model.Answer
import com.codeaiforge.calotype.pages.help.model.SUPPORT
import com.codeaiforge.calotype.shared.ui.components.PageTopBar
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/**
 * Screen 43, How Calotype works (Figma node 40:598). Each question is a heading, so TalkBack users
 * can move from one to the next; the cards grow with the font size and the page scrolls.
 */
@Composable
fun HelpScreen(onBack: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(CalotypeColor.BgCanvas)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
    ) {
        PageTopBar("How it works", onBack)
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)
        ) { ANSWERS.forEach { AnswerCard(it) } }
        Text(
            SUPPORT,
            style = CalotypeType.Text12Regular,
            color = CalotypeColor.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 24.dp)
        )
    }
}

/** A surface/1 card: the question (14 semibold) over the answer (13, 19 line height). */
@Composable
private fun AnswerCard(answer: Answer) {
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier =
        Modifier
            .fillMaxWidth()
            .background(CalotypeColor.Surface1, RoundedCornerShape(CalotypeRadius.R14))
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp)
    ) {
        Text(
            answer.question,
            style = CalotypeType.Text14Semibold,
            color = CalotypeColor.TextPrimary,
            modifier = Modifier.semantics { heading() }
        )
        Text(answer.answer, style = CalotypeType.Text13Regular.copy(lineHeight = 19.sp), color = CalotypeColor.TextBody)
    }
}
