package com.browntowndev.enclave.feature.chat.components

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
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
class StreamingResponseHapticEffectLifecycleTest {
    val androidComposeRule = createAndroidComposeRule<ComponentActivity>()

    @RegisterExtension
    val composeExtension = ComposeRuleExtension(androidComposeRule)

    @Test
    fun appBackgrounded_stopsActiveThinkingPulse() {
        val controller = FakeStreamingResponseHapticController()

        composeExtension.setContent {
            StreamingResponseHapticEffect(
                hapticsEnabled = true,
                phase = ResponseHapticPhase.ThinkingPulse,
                controller = controller,
            )
        }
        composeExtension.waitForIdle()

        assertEquals(1, controller.startThinkingPulseCount)

        androidComposeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        composeExtension.waitForIdle()

        assertEquals(1, controller.stopCount)
        assertEquals("none", controller.activePattern)
    }

    @Test
    fun appForegrounded_afterBackground_resumesThinkingPulseWhenStillThinking() {
        val controller = FakeStreamingResponseHapticController()

        composeExtension.setContent {
            StreamingResponseHapticEffect(
                hapticsEnabled = true,
                phase = ResponseHapticPhase.ThinkingPulse,
                controller = controller,
            )
        }
        composeExtension.waitForIdle()
        androidComposeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        composeExtension.waitForIdle()

        androidComposeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeExtension.waitForIdle()

        assertEquals(2, controller.startThinkingPulseCount)
        assertEquals("thinking-pulse", controller.activePattern)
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
