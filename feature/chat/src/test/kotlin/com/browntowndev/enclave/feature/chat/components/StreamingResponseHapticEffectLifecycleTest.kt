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
    fun appBackgrounded_stopsActiveBuzz() {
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

        androidComposeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        composeExtension.waitForIdle()

        assertEquals(1, controller.stopCount)
        assertEquals("none", controller.activePattern)
    }

    @Test
    fun appForegrounded_afterBackground_doesNotRestartBuzz() {
        val controller = FakeStreamingResponseHapticController()

        composeExtension.setContent {
            StreamingResponseHapticEffect(
                hapticsEnabled = true,
                phase = ResponseHapticPhase.GeneratingBuzz,
                controller = controller,
            )
        }
        composeExtension.waitForIdle()
        androidComposeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        composeExtension.waitForIdle()

        androidComposeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeExtension.waitForIdle()

        // The buzz already played for this phase entry; returning to the
        // foreground must not replay it.
        assertEquals(1, controller.startGeneratingBuzzCount)
        assertEquals("none", controller.activePattern)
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
