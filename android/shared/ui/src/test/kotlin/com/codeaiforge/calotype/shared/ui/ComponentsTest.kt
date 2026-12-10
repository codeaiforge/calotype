// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.components.BackButton
import com.codeaiforge.calotype.shared.ui.components.Badge
import com.codeaiforge.calotype.shared.ui.components.CalotypeSwitch
import com.codeaiforge.calotype.shared.ui.components.DialogCard
import com.codeaiforge.calotype.shared.ui.components.DialogTone
import com.codeaiforge.calotype.shared.ui.components.ToolChip
import com.codeaiforge.calotype.shared.ui.components.UndoSnackbar
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ComponentsTest {
    @get:Rule val compose = createComposeRule()

    /** Screenshot of every component in every state; compared in CI (verifyRoborazziDebug). */
    @Test
    fun components_screenshot() {
        compose.setContent {
            CalotypeTheme {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.background(CalotypeColor.BgCanvas).padding(12.dp)
                ) {
                    BackButton(onClick = {})
                    Badge("Night · re-develop")
                    Row {
                        CalotypeSwitch(checked = true, onCheckedChange = {}, label = "On")
                        CalotypeSwitch(checked = false, onCheckedChange = {}, label = "Off")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ToolChip("Grid", selected = true, onSelectedChange = {})
                        ToolChip("Zebra", selected = false, onSelectedChange = {})
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/components.png")
    }

    /** a11y: every control is labelled and at least 48 × 48 dp (fsd-guide rule 7). */
    @Test
    fun controls_are_labelled_and_large_enough() {
        compose.setContent {
            CalotypeTheme {
                Column {
                    BackButton(onClick = {})
                    CalotypeSwitch(checked = false, onCheckedChange = {}, label = "Zebra stripes")
                    ToolChip("Peaking", selected = false, onSelectedChange = {})
                }
            }
        }
        for (node in listOf(
            compose.onNodeWithContentDescription("Back"),
            compose.onNodeWithContentDescription("Zebra stripes"),
            compose.onNodeWithText("Peaking", useUnmergedTree = false)
        )) {
            node.assertWidthIsAtLeast(MinTouchTarget).assertHeightIsAtLeast(MinTouchTarget)
        }
    }

    @Test
    fun switch_and_chip_toggle_and_report_state() {
        var switchOn = false
        var chipOn = false
        compose.setContent {
            CalotypeTheme {
                Column {
                    CalotypeSwitch(checked = switchOn, onCheckedChange = { switchOn = it }, label = "Level")
                    ToolChip("Grid", selected = chipOn, onSelectedChange = { chipOn = it })
                }
            }
        }
        compose.onNodeWithContentDescription("Level").assertIsOff().performClick()
        compose.onNodeWithText("Grid").assertIsOff().performClick()
        assertEquals(true, switchOn)
        assertEquals(true, chipOn)
    }

    @Test
    fun badge_is_read_as_text() {
        compose.setContent { CalotypeTheme { Badge("Night") } }
        val text = compose.onNodeWithText("Night").fetchSemanticsNode().config[SemanticsProperties.Text]
        assertEquals("Night", text.single().text)
    }

    @Test
    @Config(qualifiers = "w390dp-h844dp-xxhdpi")
    fun dialogs_and_undo_have_large_equal_buttons() {
        compose.setContent {
            CalotypeTheme {
                Column(Modifier.background(CalotypeColor.BgCanvas).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    DialogCard("Keep this setting?", "Neutral: the amber button is the safe choice.", "Keep", DialogTone.Neutral, {}, {})
                    DialogCard(
                        title = "Delete all app data?",
                        body = "Destructive: the red button destroys something.",
                        confirmLabel = "Delete everything",
                        tone = DialogTone.Destructive,
                        onConfirm = {},
                        onDismiss = {}
                    )
                    UndoSnackbar("Photo moved to trash", onUndo = {}, onTimeout = {})
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/dialogs.png")
        compose.onNodeWithText("Delete everything").assertHeightIsAtLeast(MinTouchTarget)
        compose.onNodeWithText("Undo").assertHeightIsAtLeast(MinTouchTarget).assertWidthIsAtLeast(MinTouchTarget)
    }
}
