package com.browntowndev.enclave.feature.chat.components

import androidx.compose.runtime.mutableStateOf
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.feature.chat.ResponseHapticPhase
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class StreamingResponseHapticEffectTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun thinkingPhase_startsNothingAndDoesNotVibrate() {
        val controller = FakeStreamingResponseHapticController()
        val phase = mutableStateOf(ResponseHapticPhase.None)

        composeExtension.setContent {
            StreamingResponseHapticEffect(
                hapticsEnabled = true,
                phase = phase.value,
                controller = controller,
            )
        }

        composeExtension.runOnIdle {
            phase.value = ResponseHapticPhase.ThinkingPulse
        }
        composeExtension.waitForIdle()

        assertEquals(0, controller.startGeneratingBuzzCount)
        assertEquals(0, controller.stopCount)
        assertEquals("none", controller.activePattern)
    }

    @Test
    fun generatingPhase_startsBuzzOnEntry() {
        val controller = FakeStreamingResponseHapticController()

        composeExtension.setContent {
            StreamingResponseHapticEffect(
                hapticsEnabled = true,
                phase = ResponseHapticPhase.GeneratingBuzz,
                controller = controller,
            )
        }
        composeExtension.waitForIdle()

        assertEquals(1, controller.startGeneratingBuzzCount)
        assertEquals(0, controller.stopCount)
        assertEquals("generating-buzz", controller.activePattern)
    }

    @Test
    fun generatingPhase_afterThinking_startsBuzzOnce() {
        val controller = FakeStreamingResponseHapticController()
        val phase = mutableStateOf(ResponseHapticPhase.ThinkingPulse)

        composeExtension.setContent {
            StreamingResponseHapticEffect(
                hapticsEnabled = true,
                phase = phase.value,
                controller = controller,
            )
        }
        composeExtension.waitForIdle()

        composeExtension.runOnIdle {
            phase.value = ResponseHapticPhase.GeneratingBuzz
        }
        composeExtension.waitForIdle()

        assertEquals(0, controller.stopCount)
        assertEquals(1, controller.startGeneratingBuzzCount)
        assertEquals("generating-buzz", controller.activePattern)
    }

    @Test
    fun nonePhase_afterThinking_staysSilent() {
        val controller = FakeStreamingResponseHapticController()
        val phase = mutableStateOf(ResponseHapticPhase.ThinkingPulse)

        composeExtension.setContent {
            StreamingResponseHapticEffect(
                hapticsEnabled = true,
                phase = phase.value,
                controller = controller,
            )
        }
        composeExtension.waitForIdle()

        composeExtension.runOnIdle {
            phase.value = ResponseHapticPhase.None
        }
        composeExtension.waitForIdle()

        assertEquals(0, controller.startGeneratingBuzzCount)
        assertEquals(0, controller.stopCount)
        assertEquals("none", controller.activePattern)
    }

    @Test
    fun nonePhase_stopsActiveBuzz() {
        val controller = FakeStreamingResponseHapticController()
        val phase = mutableStateOf(ResponseHapticPhase.GeneratingBuzz)

        composeExtension.setContent {
            StreamingResponseHapticEffect(
                hapticsEnabled = true,
                phase = phase.value,
                controller = controller,
            )
        }

        composeExtension.runOnIdle {
            phase.value = ResponseHapticPhase.None
        }
        composeExtension.waitForIdle()

        assertEquals(1, controller.startGeneratingBuzzCount)
        assertEquals(1, controller.stopCount)
        assertEquals("none", controller.activePattern)
    }

    @Test
    fun disabledPreference_neverStartsHaptics() {
        val controller = FakeStreamingResponseHapticController()

        composeExtension.setContent {
            StreamingResponseHapticEffect(
                hapticsEnabled = false,
                phase = ResponseHapticPhase.GeneratingBuzz,
                controller = controller,
            )
        }

        assertEquals(0, controller.startGeneratingBuzzCount)
        assertEquals(0, controller.stopCount)
        assertEquals("none", controller.activePattern)
    }

    @Test
    fun leavingComposition_stopsActiveBuzz() {
        val controller = FakeStreamingResponseHapticController()
        val showEffect = mutableStateOf(true)

        composeExtension.setContent {
            if (showEffect.value) {
                StreamingResponseHapticEffect(
                    hapticsEnabled = true,
                    phase = ResponseHapticPhase.GeneratingBuzz,
                        controller = controller,
                )
            }
        }

        composeExtension.runOnIdle {
            showEffect.value = false
        }
        composeExtension.waitForIdle()

        assertEquals(1, controller.stopCount)
        assertEquals("none", controller.activePattern)
    }

    @Test
    fun unrelatedRecomposition_doesNotRestartActiveBuzz() {
        val controller = FakeStreamingResponseHapticController()
        val inputText = mutableStateOf("A")

        composeExtension.setContent {
            inputText.value.length
            StreamingResponseHapticEffect(
                hapticsEnabled = true,
                phase = ResponseHapticPhase.GeneratingBuzz,
                controller = controller,
            )
        }

        composeExtension.runOnIdle {
            inputText.value = "AB"
        }
        composeExtension.waitForIdle()

        assertEquals(1, controller.startGeneratingBuzzCount)
        assertEquals(0, controller.stopCount)
        assertEquals("generating-buzz", controller.activePattern)
    }

    @Test
    fun hapticsToggledOffAndOnMidGeneration_buzzesAgain() {
        val controller = FakeStreamingResponseHapticController()
        val hapticsEnabled = mutableStateOf(true)

        composeExtension.setContent {
            StreamingResponseHapticEffect(
                hapticsEnabled = hapticsEnabled.value,
                phase = ResponseHapticPhase.GeneratingBuzz,
                controller = controller,
            )
        }
        composeExtension.waitForIdle()
        assertEquals(1, controller.startGeneratingBuzzCount)

        composeExtension.runOnIdle {
            hapticsEnabled.value = false
        }
        composeExtension.waitForIdle()
        assertEquals(1, controller.stopCount)
        assertEquals("none", controller.activePattern)

        composeExtension.runOnIdle {
            hapticsEnabled.value = true
        }
        composeExtension.waitForIdle()

        // The guard re-armed on toggle-off, so re-enabling mid-generation buzzes again.
        assertEquals(2, controller.startGeneratingBuzzCount)
        assertEquals("generating-buzz", controller.activePattern)
    }

    private class FakeStreamingResponseHapticController : StreamingResponseHapticController {
        var startGeneratingBuzzCount = 0
            private set
        var stopCount = 0
            private set
        var activePattern = "none"
            private set

        override fun startGeneratingBuzz() {
            startGeneratingBuzzCount += 1
            activePattern = "generating-buzz"
        }

        override fun stop() {
            if (activePattern != "none") {
                stopCount += 1
                activePattern = "none"
            }
        }
    }
}
