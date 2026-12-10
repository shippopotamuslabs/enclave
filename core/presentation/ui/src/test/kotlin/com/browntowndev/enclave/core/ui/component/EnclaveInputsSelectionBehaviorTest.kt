package com.browntowndev.enclave.core.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveFilterChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveStepper
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveToggleRow
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-41 inputs &amp; selection behavior pin (IME-smoke substitute — emulator
 * BLOCKED stack-wide): text input into [EnclaveOutlinedTextField] and
 * [EnclaveSearchField] reaches their callbacks, row tap toggles
 * [EnclaveToggleRow], and taps fire [EnclaveFilterChip],
 * [EnclaveSelectionCard], and [EnclaveStepper] +/- callbacks. ONE `@Test`
 * with a single `runComposeUiTest` environment and state held in
 * `mutableStateOf` (ENC-40 pattern — never two environments).
 */
@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
@DisplayName("Inputs and selection behavior (ENC-41)")
class EnclaveInputsSelectionBehaviorTest {

    @OptIn(ExperimentalTestApi::class)
    @Test
    @DisplayName("text input, toggle, chip, card, and stepper fire their callbacks")
    fun inputsAndSelectionBehavior() {
        var outlineText by mutableStateOf("")
        var searchText by mutableStateOf("")
        var toggleChecked by mutableStateOf(false)
        var stepperValue by mutableStateOf(3)
        var chipClicks = 0
        var cardClicks = 0
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    Column {
                        EnclaveOutlinedTextField(
                            value = outlineText,
                            onValueChange = { outlineText = it },
                            label = { Text("Model name") },
                        )
                        EnclaveSearchField(
                            value = searchText,
                            onValueChange = { searchText = it },
                            placeholder = "Search history",
                        )
                        EnclaveToggleRow(
                            title = "Haptic Response",
                            checked = toggleChecked,
                            onCheckedChange = { toggleChecked = it },
                        )
                        EnclaveFilterChip(
                            label = "A-Z",
                            selected = false,
                            onClick = { chipClicks++ },
                        )
                        EnclaveSelectionCard(
                            title = "On-device model",
                            onClick = { cardClicks++ },
                        )
                        EnclaveStepper(
                            value = stepperValue,
                            onValueChange = { stepperValue = it },
                        )
                    }
                }
            }

            val editable = onAllNodes(hasSetTextAction())
            editable[0].performTextInput("llama")
            assertEquals("llama", outlineText, "EnclaveOutlinedTextField must receive typed text")
            editable[1].performTextInput("enclave")
            assertEquals("enclave", searchText, "EnclaveSearchField must receive typed text")

            assertFalse(toggleChecked, "ToggleRow must start unchecked")
            onNodeWithText("Haptic Response").performClick()
            assertTrue(toggleChecked, "Tapping EnclaveToggleRow must flip checked to true")

            onNodeWithText("A-Z").performClick()
            assertEquals(1, chipClicks, "EnclaveFilterChip tap must fire onClick once")

            onNodeWithText("On-device model").performClick()
            assertEquals(1, cardClicks, "EnclaveSelectionCard tap must fire onClick once")

            onNodeWithContentDescription("Increase").performClick()
            assertEquals(4, stepperValue, "Stepper Increase must increment the value")
            onNodeWithContentDescription("Decrease").performClick()
            assertEquals(3, stepperValue, "Stepper Decrease must decrement the value")
        }
    }
}
