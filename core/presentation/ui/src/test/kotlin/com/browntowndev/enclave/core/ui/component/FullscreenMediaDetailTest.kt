package com.browntowndev.enclave.core.ui.component

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class FullscreenMediaDetailTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun partitionFullscreenMediaActions_splitsPrimaryAndSheetActions() {
        val actions =
            listOf(
                FullscreenMediaAction(
                    icon = Icons.Default.Share,
                    label = "Share",
                    onClick = {},
                    placement = FullscreenMediaActionPlacement.PrimaryBar,
                ),
                FullscreenMediaAction(
                    icon = Icons.Default.Edit,
                    label = "Edit",
                    onClick = {},
                    placement = FullscreenMediaActionPlacement.SheetOnly,
                ),
            )

        val (primary, sheet) = partitionFullscreenMediaActions(actions)

        assertEquals(listOf("Share"), primary.map { it.label })
        assertEquals(listOf("Edit"), sheet.map { it.label })
    }

    @Test
    fun fullscreenMediaActionsOverlay_showsPrimaryIconsAndHidesSheetLabelsUntilMore() {
        composeExtension.setContent {
            EnclaveTheme {
                FullscreenMediaActionsOverlay(
                    prompt = "Cinematic mountain lake",
                    actions =
                        listOf(
                            FullscreenMediaAction(
                                icon = Icons.Default.Share,
                                label = "Share",
                                onClick = {},
                                placement = FullscreenMediaActionPlacement.PrimaryBar,
                            ),
                            FullscreenMediaAction(
                                icon = Icons.Default.Download,
                                label = "Save",
                                onClick = {},
                                placement = FullscreenMediaActionPlacement.PrimaryBar,
                            ),
                            FullscreenMediaAction(
                                icon = Icons.Default.Edit,
                                label = "Edit",
                                onClick = {},
                                placement = FullscreenMediaActionPlacement.SheetOnly,
                            ),
                        ),
                )
            }
        }

        composeExtension.onNodeWithText("Cinematic mountain lake").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Share").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Save").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription(FULLSCREEN_MEDIA_MORE_ACTIONS_LABEL).assertIsDisplayed()
        composeExtension.onNodeWithText("Share").assertIsNotDisplayed()
        composeExtension.onNodeWithText("Edit").assertIsNotDisplayed()

        composeExtension.onNodeWithContentDescription(FULLSCREEN_MEDIA_MORE_ACTIONS_LABEL).performClick()
        composeExtension.onNodeWithText("Edit").assertIsDisplayed()
        composeExtension.onNodeWithText("Actions").assertIsDisplayed()
    }

    @Test
    fun fullscreenMediaActionsOverlay_listsDestructiveActionsLastInSheet() {
        composeExtension.setContent {
            EnclaveTheme {
                FullscreenMediaActionsOverlay(
                    prompt = "Prompt",
                    actions =
                        listOf(
                            FullscreenMediaAction(
                                icon = Icons.Default.Share,
                                label = "Share",
                                onClick = {},
                                placement = FullscreenMediaActionPlacement.PrimaryBar,
                            ),
                            FullscreenMediaAction(
                                icon = Icons.Default.Edit,
                                label = "Edit",
                                onClick = {},
                                placement = FullscreenMediaActionPlacement.SheetOnly,
                            ),
                            FullscreenMediaAction(
                                icon = Icons.Default.Delete,
                                label = "Delete",
                                onClick = {},
                                isDestructive = true,
                                placement = FullscreenMediaActionPlacement.SheetOnly,
                            ),
                        ),
                )
            }
        }

        composeExtension.onNodeWithContentDescription(FULLSCREEN_MEDIA_MORE_ACTIONS_LABEL).performClick()
        composeExtension.onNodeWithText("Edit").assertIsDisplayed()
        composeExtension.onNodeWithText("Delete").assertIsDisplayed()
    }
}
