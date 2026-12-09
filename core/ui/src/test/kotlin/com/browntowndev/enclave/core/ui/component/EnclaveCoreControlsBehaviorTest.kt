package com.browntowndev.enclave.core.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-40 core-controls behavior pin: [EnclaveIconButton] keeps its custom
 * surface with the default bounded ripple (Material delegation rejected on
 * Neo goldens), and [EnclaveTextButton] keeps its custom clickable (Material
 * `TextButton` rejected on the 48.dp minimum-size height change). Enabled
 * controls fire once per click; disabled controls report disabled and never
 * fire. ONE `@Test` with sequential `runComposeUiTest` blocks (repo wedge
 * caution — JUnit 5 + RobolectricExtension like `GlassHostActivationTest`).
 */
@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
@DisplayName("Core controls behavior (ENC-40)")
class EnclaveCoreControlsBehaviorTest {

    @OptIn(ExperimentalTestApi::class)
    @Test
    @DisplayName("enabled icon and text buttons fire; disabled ones never fire")
    fun iconAndTextButtonClickBehavior() {
        var iconClicks = 0
        var textClicks = 0
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    Column {
                        EnclaveIconButton(
                            onClick = { iconClicks++ },
                            icon = Icons.Default.Add,
                            contentDescription = "Add item",
                        )
                        EnclaveTextButton(text = "Save", onClick = { textClicks++ })
                    }
                }
            }
            onNodeWithContentDescription("Add item").assertIsEnabled().performClick()
            onNodeWithText("Save").assertIsEnabled().performClick()
        }
        assertEquals(1, iconClicks, "Enabled EnclaveIconButton must fire onClick once")
        assertEquals(1, textClicks, "Enabled EnclaveTextButton must fire onClick once")

        var disabledIconClicks = 0
        var disabledTextClicks = 0
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    Column {
                        EnclaveIconButton(
                            onClick = { disabledIconClicks++ },
                            icon = Icons.Default.Add,
                            contentDescription = "Add item",
                            enabled = false,
                        )
                        EnclaveTextButton(
                            text = "Save",
                            onClick = { disabledTextClicks++ },
                            enabled = false,
                        )
                    }
                }
            }
            onNodeWithContentDescription("Add item").assertIsNotEnabled()
            onNodeWithText("Save").assertIsNotEnabled()
            runCatching { onNodeWithContentDescription("Add item").performClick() }
            runCatching { onNodeWithText("Save").performClick() }
        }
        assertTrue(disabledIconClicks == 0, "Disabled EnclaveIconButton must not fire onClick")
        assertTrue(disabledTextClicks == 0, "Disabled EnclaveTextButton must not fire onClick")
    }
}
