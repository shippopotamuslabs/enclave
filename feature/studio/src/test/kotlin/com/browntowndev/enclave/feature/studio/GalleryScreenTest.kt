package com.browntowndev.enclave.feature.studio

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class GalleryScreenTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun videoItemsRenderStaticThumbnailWithoutPlayerControls() {
        composeExtension.setContent {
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
        composeExtension.onAllNodesWithContentDescription("Delete").assertCountEquals(0)

        // Long click other album to start selection mode
        composeExtension.onNodeWithText("Other Album").performTouchInput { longClick() }
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension
                .onAllNodesWithContentDescription("Delete")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeExtension.onNodeWithContentDescription("Delete").assertIsDisplayed()

        // Select default album
        composeExtension.onNodeWithText("Default Album").performClick()

        // Delete icon should be hidden because default album is selected
        composeExtension.onAllNodesWithContentDescription("Delete").assertCountEquals(0)

        // Deselect default album
        composeExtension.onNodeWithText("Default Album").performClick()

        // Delete icon should be visible again (only other album selected)
        composeExtension.onNodeWithContentDescription("Delete").assertIsDisplayed()
    }
}
