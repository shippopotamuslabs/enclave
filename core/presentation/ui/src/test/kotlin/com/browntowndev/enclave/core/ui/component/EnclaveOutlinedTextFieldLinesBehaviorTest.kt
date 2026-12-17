package com.browntowndev.enclave.core.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-977 multiline-intent pin: a caller asking for multiple lines via
 * `minLines`/`maxLines` (with `singleLine` left at its default) must get a
 * multiline field, while a default field stays single-line. Heights are the
 * observable: the same long text measures taller in the multiline fields.
 * `@Tag("slow")` + one `runComposeUiTest` environment mirror
 * [EnclaveInputsSelectionBehaviorTest].
 */
@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
@DisplayName("Outlined text field line-count precedence (ENC-977)")
class EnclaveOutlinedTextFieldLinesBehaviorTest {

    @OptIn(ExperimentalTestApi::class)
    @Test
    @DisplayName("minLines/maxLines intent renders multiline without singleLine=false")
    fun multilineIntentRendersMultiline() {
        val longText =
            "You are a careful assistant who answers questions clearly and concisely. " +
                "Always explain your reasoning step by step, cite sources when you can, " +
                "and ask a clarifying question whenever the request is ambiguous or incomplete."
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    // Scrollable so every field measures at full height even when
                    // the stack exceeds the test root viewport.
                    Column(modifier = Modifier.width(300.dp).verticalScroll(rememberScrollState())) {
                        EnclaveOutlinedTextField(
                            value = longText,
                            onValueChange = {},
                            label = { Text("Single") },
                        )
                        EnclaveOutlinedTextField(
                            value = longText,
                            onValueChange = {},
                            label = { Text("Preview") },
                            minLines = 4,
                            maxLines = 4,
                        )
                        EnclaveOutlinedTextField(
                            value = longText,
                            onValueChange = {},
                            label = { Text("Min only") },
                            minLines = 4,
                        )
                        EnclaveOutlinedTextField(
                            value = longText,
                            onValueChange = {},
                            label = { Text("Capped at one") },
                            singleLine = false,
                            maxLines = 1,
                        )
                        EnclaveOutlinedTextField(
                            value = longText,
                            onValueChange = {},
                            label = { Text("Min exceeds max") },
                            minLines = 6,
                            maxLines = 4,
                        )
                    }
                }
            }

            val editable = onAllNodes(hasSetTextAction())
            val singleLineHeight = editable[0].fetchSemanticsNode().boundsInRoot.height
            val previewHeight = editable[1].fetchSemanticsNode().boundsInRoot.height
            val minOnlyHeight = editable[2].fetchSemanticsNode().boundsInRoot.height
            val cappedAtOneHeight = editable[3].fetchSemanticsNode().boundsInRoot.height
            // The last field sits below the fold; scroll it into view so its
            // measured bounds are the full height, not the clipped remainder.
            editable[4].performScrollTo()
            val minExceedsMaxHeight = editable[4].fetchSemanticsNode().boundsInRoot.height

            assertTrue(
                previewHeight > singleLineHeight,
                "minLines=4/maxLines=4 field must render taller than the single-line field " +
                    "(single=$singleLineHeight, preview=$previewHeight)",
            )
            assertTrue(
                minOnlyHeight > singleLineHeight,
                "minLines-only field must render taller than the single-line field " +
                    "(single=$singleLineHeight, minOnly=$minOnlyHeight)",
            )
            assertTrue(
                minOnlyHeight >= previewHeight,
                "uncapped minLines-only field must be at least as tall as the 4-line-capped field " +
                    "(minOnly=$minOnlyHeight, preview=$previewHeight)",
            )
            assertTrue(
                cappedAtOneHeight == singleLineHeight,
                "singleLine=false with explicit maxLines=1 must render at the single-line height " +
                    "(single=$singleLineHeight, cappedAtOne=$cappedAtOneHeight)",
            )
            assertTrue(
                minExceedsMaxHeight >= previewHeight,
                "minLines=6/maxLines=4 field must compose (clamped) and render at least as tall " +
                    "as the 4-line field (minExceedsMax=$minExceedsMaxHeight, preview=$previewHeight)",
            )
        }
    }
}
