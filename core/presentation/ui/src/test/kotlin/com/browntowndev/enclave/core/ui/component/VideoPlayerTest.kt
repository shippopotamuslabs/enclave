package com.browntowndev.enclave.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class VideoPlayerTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun mutedByDefault_toggleUpdatesPlaybackHandleAndControls() {
        lateinit var playbackHandle: FakeVideoPlaybackHandle

        composeExtension.setContent {
            EnclaveTheme {
                VideoPlayer(
                    localUri = "file:///preview-video.mp4",
                    contentDescription = "Studio clip",
                    modifier = Modifier.size(120.dp),
                    playerFactory = { _, _, autoPlay, muted ->
                        FakeVideoPlaybackHandle(
                            autoPlay = autoPlay,
                            muted = muted,
                        ).also { handle -> playbackHandle = handle }
                    },
                    playerContent = { _, modifier ->
                        Box(
                            modifier =
                                modifier
                                    .background(Color.Black)
                                    .testTag("player-surface"),
                        )
                    },
                )
            }
        }

        composeExtension.onNodeWithContentDescription("Unmute video").assertIsDisplayed()

        composeExtension.runOnIdle {
            assertEquals(0f, playbackHandle.volume)
            assertFalse(playbackHandle.playWhenReady)
        }

        composeExtension.onNodeWithContentDescription("Unmute video").performClick()

        composeExtension.runOnIdle {
            assertEquals(1f, playbackHandle.volume)
        }
        composeExtension.onNodeWithContentDescription("Mute video").assertIsDisplayed()

        composeExtension.onNodeWithContentDescription("Play video").performClick()

        composeExtension.runOnIdle {
            assertTrue(playbackHandle.playWhenReady)
        }
        composeExtension.onNodeWithContentDescription("Pause video").assertIsDisplayed()
    }

    @Test
    fun changingLocalUri_resetsMutedStateAndReleasesPreviousHandle() {
        val handles = linkedMapOf<String, FakeVideoPlaybackHandle>()
        var localUri by mutableStateOf("file:///clip-1.mp4")

        composeExtension.setContent {
            EnclaveTheme {
                VideoPlayer(
                    localUri = localUri,
                    contentDescription = "Studio clip",
                    modifier = Modifier.size(120.dp),
                    playerFactory = { _, uri, autoPlay, muted ->
                        handles.getOrPut(uri) {
                            FakeVideoPlaybackHandle(
                                autoPlay = autoPlay,
                                muted = muted,
                            )
                        }
                    },
                    playerContent = { _, modifier ->
                        Box(
                            modifier =
                                modifier
                                    .background(Color.Black)
                                    .testTag("player-surface"),
                        )
                    },
                )
            }
        }

        composeExtension.onNodeWithContentDescription("Unmute video").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Unmute video").performClick()

        composeExtension.runOnIdle {
            assertEquals(1f, handles.getValue("file:///clip-1.mp4").volume)
        }

        composeExtension.runOnIdle {
            localUri = "file:///clip-2.mp4"
        }
        composeExtension.waitForIdle()

        composeExtension.onNodeWithContentDescription("Unmute video").assertIsDisplayed()

        composeExtension.runOnIdle {
            assertEquals(0f, handles.getValue("file:///clip-2.mp4").volume)
            assertTrue(handles.getValue("file:///clip-1.mp4").released)
        }
    }

    /**
     * Minimal [Player] backed by media3's [SimpleBasePlayer] (ENC-28): the composable
     * only registers listeners and reads videoSize, so an idle state is faithful.
     */
    private class FakePlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        override fun getState(): State =
            State.Builder()
                .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
                .setPlaybackState(Player.STATE_IDLE)
                .setPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
                .build()
    }

    private class FakeVideoPlaybackHandle(
        autoPlay: Boolean = false,
        muted: Boolean = false,
    ) : VideoPlaybackHandle {
        override val player: Player = FakePlayer()
        override var playWhenReady: Boolean = autoPlay
        override var volume: Float = if (muted) 0f else 1f
        var released: Boolean = false

        override fun release() {
            released = true
        }
    }
}
