package com.browntowndev.enclave.core.ui.component.markdown

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.sp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.LlmBodyTextStyle
import com.browntowndev.enclave.core.ui.theme.NeoBrutalistSpec
import com.browntowndev.enclave.core.ui.theme.markdownTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.jupiter.api.Tag
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Verifies that markdownTheme() is memoised inside StreamableMarkdownText so the
 * Markdown renderer does not receive a fresh EnclaveMarkdownTheme object on every
 * token-driven recomposition.
 *
 * The test relies on the `themeFactory` seam: production code calls `remember { themeFactory() }`,
 * so the factory is invoked only once per composable lifetime regardless of how many times
 * `isStreaming` or other inputs change.
 */
@RunWith(RobolectricTestRunner::class)
@Tag("slow")
class StreamableMarkdownTextRecompositionTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `markdownTheme applies custom body style when provided`() {
        val custom = LlmBodyTextStyle.copy(fontSize = 18.sp, lineHeight = 29.sp)
        val theme = markdownTheme(spec = NeoBrutalistSpec.resolve(dark = true), bodyStyle = custom)
        assertEquals(18.sp, theme.typography.text.fontSize)
        assertEquals(29.sp, theme.typography.text.lineHeight)
    }

    @Test
    fun `markdownTheme applies custom body style in light mode when provided`() {
        val custom = LlmBodyTextStyle.copy(fontSize = 18.sp, lineHeight = 29.sp)
        val theme = markdownTheme(spec = NeoBrutalistSpec.resolve(dark = false), bodyStyle = custom)
        assertEquals(18.sp, theme.typography.text.fontSize)
        assertEquals(29.sp, theme.typography.text.lineHeight)
    }

    @Test
    fun `themeFactory is called only once across multiple recompositions of StreamableMarkdownText`() {
        var factoryCallCount = 0
        val countingFactory =
            MarkdownThemeFactory {
                factoryCallCount++
                markdownTheme(spec = NeoBrutalistSpec.resolve(dark = true))
            }
        var isStreaming by mutableStateOf(false)

        composeTestRule.setContent {
            EnclaveTheme {
                StreamableMarkdownText(
                    markdown = "Hello world",
                    isStreaming = isStreaming,
                    themeFactory = countingFactory,
                )
            }
        }

        assertEquals("themeFactory must be called exactly once at initial composition", 1, factoryCallCount)

        // Simulate token-by-token isStreaming toggles that drive recomposition during inference.
        composeTestRule.runOnIdle { isStreaming = true }
        composeTestRule.runOnIdle { isStreaming = false }
        composeTestRule.runOnIdle { isStreaming = true }

        assertEquals(
            "themeFactory must not be called again on recomposition — remember { themeFactory() } must be in place",
            1,
            factoryCallCount,
        )
    }
}
