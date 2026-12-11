// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius

/**
 * A bottom sheet as Figma draws them (Photo record, Share options, Edit in another app): Surface
 * 1, 24 dp top corners, the 40 × 4 handle; content starts 33 dp from the top.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalotypeSheet(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        containerColor = CalotypeColor.Surface1,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                Modifier.padding(
                    top = 10.dp,
                    bottom = 19.dp
                ).size(40.dp, 4.dp).background(CalotypeColor.BorderStrong, RoundedCornerShape(CalotypeRadius.R2))
            )
        },
        content = content
    )
}
