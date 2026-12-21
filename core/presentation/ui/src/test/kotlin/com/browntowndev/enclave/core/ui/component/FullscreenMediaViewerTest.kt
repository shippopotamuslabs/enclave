package com.browntowndev.enclave.core.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class FullscreenMediaViewerTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun imageMedia_rendersImageSlot() {
        var imageRendered = false
        var videoRendered = false

        composeExtension.setContent {
            EnclaveTheme {
                FullscreenMediaViewer(
                    localUri = "file:///preview-image.png",
                    mediaType = AlbumMediaTypeUi.IMAGE,
                    contentDescription = "Preview image",
                    videoContent = { _, _, modifier ->
                        videoRendered = true
                        Box(
                            modifier = modifier.testTag("video-slot"),
                        )
                    },
                    imageContent = { _, _, modifier ->
                        imageRendered = true
                        Box(
                            modifier =
                                modifier
                                    .fillMaxSize()
                                    .testTag("image-slot"),
                        )
                    },
                )
            }
        }

        composeExtension.runOnIdle {
            assertTrue(imageRendered)
            assertFalse(videoRendered)
        }
        composeExtension.onNodeWithTag("image-slot").assertIsDisplayed()
    }

    @Test
    fun videoMedia_rendersVideoSlot() {
        var imageRendered = false
        var videoRendered = false

        composeExtension.setContent {
            EnclaveTheme {
                FullscreenMediaViewer(
                    localUri = "file:///preview-video.mp4",
                    mediaType = AlbumMediaTypeUi.VIDEO,
                    contentDescription = "Preview video",
                    videoContent = { _, _, modifier ->
                        videoRendered = true
                        Box(
                            modifier =
                                modifier
                                    .fillMaxSize()
                                    .testTag("video-slot"),
                        )
                    },
                    imageContent = { _, _, modifier ->
                        imageRendered = true
                        Box(
                            modifier = modifier.testTag("image-slot"),
                        )
                    },
                )
            }
        }

        composeExtension.runOnIdle {
            assertTrue(videoRendered)
            assertFalse(imageRendered)
        }
        composeExtension.onNodeWithTag("video-slot").assertIsDisplayed()
    }
}
