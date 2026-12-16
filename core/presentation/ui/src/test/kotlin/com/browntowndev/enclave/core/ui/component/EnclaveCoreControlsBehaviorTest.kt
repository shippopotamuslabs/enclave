package com.browntowndev.enclave.core.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
 * clickable with the default bounded ripple (Material delegation rejected on
 * Neo goldens; the button renders naked by default since ENC-976), and
 * [EnclaveTextButton] keeps its custom clickable (Material
 * `TextButton` rejected on the 48.dp minimum-size height change). Enabled
 * controls fire once per click; disabled controls report disabled and never
 * fire. ONE `@Test` with a single `runComposeUiTest` block: `enabled` is held
 * in `mutableStateOf` and toggled between phases with `waitForIdle()`
 * (repo wedge caution — JUnit 5 + RobolectricExtension like
 * `GlassHostActivationTest`).
 */
@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
@DisplayName("Core controls behavior (ENC-40)")
class EnclaveCoreControlsBehaviorTest {

    @Composable
    private fun CoreControlsPair(
        enabled: Boolean,
        onIconClick: () -> Unit,
        onTextClick: () -> Unit,
    ) {
        Column {
            EnclaveIconButton(
                onClick = onIconClick,
                icon = Icons.Default.Add,
                contentDescription = "Add item",
                enabled = enabled,
            )
            EnclaveTextButton(text = "Save", onClick = onTextClick, enabled = enabled)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    @DisplayName("enabled icon and text buttons fire; disabled ones never fire")
    fun iconAndTextButtonClickBehavior() {
        var iconClicks = 0
        var textClicks = 0
        runComposeUiTest {
            var enabled by mutableStateOf(true)
            setContent {
                EnclaveTheme {
                    CoreControlsPair(
                        enabled = enabled,
                        onIconClick = { iconClicks++ },
                        onTextClick = { textClicks++ },
                    )
                }
            }
            onNodeWithContentDescription("Add item").assertIsEnabled().performClick()
            onNodeWithText("Save").assertIsEnabled().performClick()
            assertEquals(1, iconClicks, "Enabled EnclaveIconButton must fire onClick once")
            assertEquals(1, textClicks, "Enabled EnclaveTextButton must fire onClick once")

            enabled = false
            waitForIdle()
            iconClicks = 0
            textClicks = 0
            onNodeWithContentDescription("Add item").assertIsNotEnabled()
            onNodeWithText("Save").assertIsNotEnabled()
            runCatching { onNodeWithContentDescription("Add item").performClick() }
            runCatching { onNodeWithText("Save").performClick() }
            assertTrue(iconClicks == 0, "Disabled EnclaveIconButton must not fire onClick")
            assertTrue(textClicks == 0, "Disabled EnclaveTextButton must not fire onClick")
        }
    }
}
