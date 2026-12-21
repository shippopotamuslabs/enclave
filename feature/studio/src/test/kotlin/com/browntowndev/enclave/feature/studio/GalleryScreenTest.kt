package com.browntowndev.enclave.feature.studio

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.InvocationInterceptor
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.extension.ReflectiveInvocationContext
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.robolectric.junit.jupiter.RobolectricExtension
import java.lang.reflect.Method

/** Bridges the JUnit 4 [AndroidComposeTestRule] into Jupiter via its `apply` statement. */
class ComposeRuleExtension : InvocationInterceptor {
    val rule = createComposeRule()

    override fun interceptTestMethod(
        invocation: InvocationInterceptor.Invocation<Void?>,
        invocationContext: ReflectiveInvocationContext<Method>,
        extensionContext: ExtensionContext,
    ) {
        val method = invocationContext.executable
        val description = Description.createTestDescription(extensionContext.requiredTestClass.name, method.name)
        val statement = object : Statement() { override fun evaluate() { invocation.proceed() } }
        rule.apply(statement, description).evaluate()
    }
}

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class GalleryScreenTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun videoItemsRenderStaticThumbnailWithoutPlayerControls() {
        composeExtension.rule.setContent {
            EnclaveTheme {
                GalleryScreen(
                    uiState =
                        GalleryUiState(
                            albums =
                                listOf(
                                    GalleryAlbumUi(
                                        id = DEFAULT_GALLERY_ALBUM_ID,
                                        name = "Default Album",
                                        items =
                                            listOf(
                                                StudioMediaUi(
                                                    id = "video-1",
                                                    localUri = "file:///missing-preview.mp4",
                                                    prompt = "Video prompt",
                                                    mediaType = AlbumMediaTypeUi.VIDEO,
                                                    createdAt = 1L,
                                                ),
                                            ),
                                    ),
                                ),
                        ),
                    onBackClick = {},
                    onMediaClick = { _, _ -> },
                    onAddAlbum = {},
                    onRenameAlbum = { _, _ -> },
                    onDeleteAlbums = {},
                    onShareMedia = {},
                    onMediaItemMeasured = { _, _ -> },
                    onDeleteMedia = {},
                    onMoveMedia = { _, _ -> },
                )
            }
        }

        composeExtension.rule.waitUntil(timeoutMillis = 5_000) {
            composeExtension.rule
                .onAllNodesWithContentDescription("Video prompt")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeExtension.rule.onNodeWithContentDescription("Video prompt").assertIsDisplayed()
        composeExtension.rule.onAllNodesWithContentDescription("Unmute video").assertCountEquals(0)
        composeExtension.rule.onAllNodesWithContentDescription("Play video").assertCountEquals(0)
    }

    @Test
    fun defaultAlbumIsSelectableAndHidesDeleteIcon() {
        composeExtension.rule.setContent {
            EnclaveTheme {
                GalleryScreen(
                    uiState =
                        GalleryUiState(
                            albums =
                                listOf(
                                    GalleryAlbumUi(
                                        id = DEFAULT_GALLERY_ALBUM_ID,
                                        name = "Default Album",
                                        items = emptyList(),
                                    ),
                                    GalleryAlbumUi(
                                        id = "other-album",
                                        name = "Other Album",
                                        items = emptyList(),
                                    ),
                                ),
                        ),
                    onBackClick = {},
                    onMediaClick = { _, _ -> },
                    onAddAlbum = {},
                    onRenameAlbum = { _, _ -> },
                    onDeleteAlbums = {},
                    onShareMedia = {},
                    onMediaItemMeasured = { _, _ -> },
                    onDeleteMedia = {},
                    onMoveMedia = { _, _ -> },
                )
            }
        }

        // Initially no selection, so no delete icon
        composeExtension.rule.onAllNodesWithContentDescription("Delete").assertCountEquals(0)

        // Long click other album to start selection mode
        composeExtension.rule.onNodeWithText("Other Album").performTouchInput { longClick() }
        composeExtension.rule.waitUntil(timeoutMillis = 5_000) {
            composeExtension.rule
                .onAllNodesWithContentDescription("Delete")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeExtension.rule.onNodeWithContentDescription("Delete").assertIsDisplayed()

        // Select default album
        composeExtension.rule.onNodeWithText("Default Album").performClick()

        // Delete icon should be hidden because default album is selected
        composeExtension.rule.onAllNodesWithContentDescription("Delete").assertCountEquals(0)

        // Deselect default album
        composeExtension.rule.onNodeWithText("Default Album").performClick()

        // Delete icon should be visible again (only other album selected)
        composeExtension.rule.onNodeWithContentDescription("Delete").assertIsDisplayed()
    }
}
