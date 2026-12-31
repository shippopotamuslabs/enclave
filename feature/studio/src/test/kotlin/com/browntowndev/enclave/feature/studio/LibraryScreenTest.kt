package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class LibraryScreenTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun videoItemsRenderStaticThumbnailWithoutPlayerControls() {
        composeExtension.setContent {
            EnclaveTheme {
                LibraryScreen(
                    uiState =
                        LibraryUiState(
                            albums =
                                listOf(
                                    LibraryAlbumUi(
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
                    onSelectSegment = {},
                )
            }
        }

        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension
                .onAllNodesWithContentDescription("Video prompt")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeExtension.onNodeWithContentDescription("Video prompt").assertIsDisplayed()
        composeExtension.onAllNodesWithContentDescription("Unmute video").assertCountEquals(0)
        composeExtension.onAllNodesWithContentDescription("Play video").assertCountEquals(0)
    }

    @Test
    fun defaultAlbumIsSelectableAndHidesDeleteIcon() {
        composeExtension.setContent {
            EnclaveTheme {
                LibraryScreen(
                    uiState =
                        LibraryUiState(
                            albums =
                                listOf(
                                    LibraryAlbumUi(
                                        id = DEFAULT_GALLERY_ALBUM_ID,
                                        name = "Default Album",
                                        items = emptyList(),
                                    ),
                                    LibraryAlbumUi(
                                        id = "other-album",
                                        name = "Other Album",
                                        items = emptyList(),
                                    ),
                                ),
                            documents = LibraryDocumentsUiState(isLoading = false),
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
                    onSelectSegment = {},
                )
            }
        }

        composeExtension.onAllNodesWithContentDescription("Delete").assertCountEquals(0)

        composeExtension.onNodeWithText("Other Album").performTouchInput { longClick() }
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension
                .onAllNodesWithContentDescription("Delete")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeExtension.onNodeWithContentDescription("Delete").assertIsDisplayed()

        composeExtension.onNodeWithText("Default Album").performClick()
        composeExtension.onAllNodesWithContentDescription("Delete").assertCountEquals(0)

        composeExtension.onNodeWithText("Default Album").performClick()
        composeExtension.onNodeWithContentDescription("Delete").assertIsDisplayed()
    }

    @Test
    fun switchingToDocumentsClearsSelectionAndHidesAddAlbumIcon() {
        composeExtension.setContent {
            var segment by remember { mutableStateOf(LibrarySegmentUi.MEDIA) }
            EnclaveTheme {
                LibraryScreen(
                    uiState =
                        LibraryUiState(
                            selectedSegment = segment,
                            albums =
                                listOf(
                                    LibraryAlbumUi(
                                        id = DEFAULT_GALLERY_ALBUM_ID,
                                        name = "Default Album",
                                        items = emptyList(),
                                    ),
                                    LibraryAlbumUi(
                                        id = "other-album",
                                        name = "Other Album",
                                        items = emptyList(),
                                    ),
                                ),
                            documents = LibraryDocumentsUiState(isLoading = false),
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
                    onSelectSegment = { segment = it },
                )
            }
        }

        val mediaTab = hasText("Media") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        val documentsTab = hasText("Documents") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

        composeExtension.onNodeWithText("Library").assertIsDisplayed()
        composeExtension.onNode(mediaTab).assertIsSelected()
        composeExtension.onNodeWithContentDescription("Add album").assertIsDisplayed()

        composeExtension.onNodeWithText("Other Album").performTouchInput { longClick() }
        composeExtension.onNodeWithText("1 Selected").assertIsDisplayed()

        composeExtension.onNode(documentsTab).performClick()
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension
                .onAllNodesWithContentDescription("Add album")
                .fetchSemanticsNodes()
                .isEmpty()
        }
        composeExtension.onNode(documentsTab).assertIsSelected()
        composeExtension.onNodeWithText("Library").assertIsDisplayed()
        composeExtension.onNodeWithText("No documents yet").assertIsDisplayed()
        composeExtension.onAllNodesWithContentDescription("Delete").assertCountEquals(0)
        composeExtension.onAllNodesWithContentDescription("Add album").assertCountEquals(0)

        composeExtension.onNode(mediaTab).performClick()
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension
                .onAllNodesWithContentDescription("Add album")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeExtension.onNode(mediaTab).assertIsSelected()
        composeExtension.onAllNodesWithContentDescription("Delete").assertCountEquals(0)
        composeExtension.onNodeWithText("1 Selected").assertDoesNotExist()
    }
}
