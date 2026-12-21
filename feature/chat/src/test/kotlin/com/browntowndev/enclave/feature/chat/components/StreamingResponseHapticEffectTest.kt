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
    fun thinkingPhase_startsHeartbeatPulseExactlyOnce() {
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

        assertEquals(1, controller.startThinkingPulseCount)
        assertEquals(0, controller.startGeneratingBuzzCount)
        assertEquals(0, controller.stopCount)
        assertEquals("thinking-pulse", controller.activePattern)
    }

    @Test
    fun generatingPhase_withPulseKey_startsRapidBuzz() {
        val controller = FakeStreamingResponseHapticController()
        val pulseKey = mutableStateOf(0L)

        composeExtension.setContent {
            StreamingResponseHapticEffect(
                hapticsEnabled = true,
                phase = ResponseHapticPhase.GeneratingBuzz,
                pulseKey = pulseKey.value,
                controller = controller,
            )
        }

        composeExtension.runOnIdle {
            pulseKey.value = 1L
        }
        composeExtension.waitForIdle()

        assertEquals(0, controller.startThinkingPulseCount)
        assertEquals(1, controller.startGeneratingBuzzCount)
        assertEquals(0, controller.stopCount)
        assertEquals("generating-buzz", controller.activePattern)
    }

    @Test
    fun generatingPhase_afterThinkingPulse_stopsHeartbeatBeforeBuzz() {
        val controller = FakeStreamingResponseHapticController()
        val phase = mutableStateOf(ResponseHapticPhase.ThinkingPulse)
        val pulseKey = mutableStateOf(0L)

        composeExtension.setContent {
            StreamingResponseHapticEffect(
                hapticsEnabled = true,
                phase = phase.value,
                pulseKey = pulseKey.value,
                controller = controller,
            )
        }
        composeExtension.waitForIdle()

        composeExtension.runOnIdle {
            phase.value = ResponseHapticPhase.GeneratingBuzz
            pulseKey.value = 1L
        }
        composeExtension.waitForIdle()

        assertEquals(1, controller.startThinkingPulseCount)
        assertEquals(1, controller.stopCount)
        assertEquals(1, controller.startGeneratingBuzzCount)
        assertEquals("generating-buzz", controller.activePattern)
    }

    @Test
    fun nonePhase_afterThinkingPulse_stopsHeartbeat() {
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

        assertEquals(1, controller.startThinkingPulseCount)
        assertEquals(1, controller.stopCount)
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
                pulseKey = 1L,
                controller = controller,
            )
        }

        composeExtension.runOnIdle {
            phase.value = ResponseHapticPhase.None
        }
        composeExtension.waitForIdle()

        assertEquals(0, controller.startThinkingPulseCount)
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
                pulseKey = 1L,
                controller = controller,
            )
        }

        assertEquals(0, controller.startThinkingPulseCount)
        assertEquals(0, controller.startGeneratingBuzzCount)
        assertEquals(0, controller.stopCount)
        assertEquals("none", controller.activePattern)
    }

    @Test
    fun leavingComposition_stopsActivePulse() {
        val controller = FakeStreamingResponseHapticController()
        val showEffect = mutableStateOf(true)

        composeExtension.setContent {
            if (showEffect.value) {
                StreamingResponseHapticEffect(
                    hapticsEnabled = true,
                    phase = ResponseHapticPhase.GeneratingBuzz,
                    pulseKey = 1L,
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
                pulseKey = 1L,
                controller = controller,
            )
        }

        composeExtension.runOnIdle {
            inputText.value = "AB"
        }
        composeExtension.waitForIdle()

        assertEquals(0, controller.startThinkingPulseCount)
        assertEquals(1, controller.startGeneratingBuzzCount)
        assertEquals(0, controller.stopCount)
        assertEquals("generating-buzz", controller.activePattern)
    }

    @Test
    fun pulseKeyChange_restartsActiveBuzz() {
        val controller = FakeStreamingResponseHapticController()
        val pulseKey = mutableStateOf(1L)

        composeExtension.setContent {
            StreamingResponseHapticEffect(
                hapticsEnabled = true,
                phase = ResponseHapticPhase.GeneratingBuzz,
                pulseKey = pulseKey.value,
                controller = controller,
            )
        }

        composeExtension.runOnIdle {
            pulseKey.value = 2L
        }
        composeExtension.waitForIdle()

        assertEquals(0, controller.startThinkingPulseCount)
        assertEquals(2, controller.startGeneratingBuzzCount)
        assertEquals("generating-buzz", controller.activePattern)
    }

    private class FakeStreamingResponseHapticController : StreamingResponseHapticController {
        var startThinkingPulseCount = 0
            private set
        var startGeneratingBuzzCount = 0
            private set
        var stopCount = 0
            private set
        var activePattern = "none"
            private set

        override fun startThinkingPulse() {
            if (activePattern != "thinking-pulse") {
                startThinkingPulseCount += 1
                activePattern = "thinking-pulse"
            }
        }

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
