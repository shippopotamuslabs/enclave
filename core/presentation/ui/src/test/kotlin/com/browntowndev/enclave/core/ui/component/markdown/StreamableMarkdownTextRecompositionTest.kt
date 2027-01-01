package com.browntowndev.enclave.core.ui.component.markdown

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.sp
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.LlmBodyTextStyle
import com.browntowndev.enclave.core.ui.theme.TonalSpec
import com.browntowndev.enclave.core.ui.theme.markdownTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Verifies that markdownTheme() is memoised inside StreamableMarkdownText so the
 * Markdown renderer does not receive a fresh EnclaveMarkdownTheme object on every
 * token-driven recomposition.
 *
 * The test relies on the `themeFactory` seam: production code calls `remember { themeFactory() }`,
 * so the factory is invoked only once per composable lifetime regardless of how many times
 * `isStreaming` or other inputs change.
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class StreamableMarkdownTextRecompositionTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `markdownTheme applies custom body style when provided`() {
        val custom = LlmBodyTextStyle.copy(fontSize = 20.sp, lineHeight = 30.sp)
        val theme = markdownTheme(spec = TonalSpec.resolve(dark = true), bodyStyle = custom)
        assertEquals(20.sp, theme.typography.text.fontSize)
        assertEquals(30.sp, theme.typography.text.lineHeight)
    }

    @Test
    fun `markdownTheme applies custom body style in light mode when provided`() {
        val custom = LlmBodyTextStyle.copy(fontSize = 20.sp, lineHeight = 30.sp)
        val theme = markdownTheme(spec = TonalSpec.resolve(dark = false), bodyStyle = custom)
        assertEquals(20.sp, theme.typography.text.fontSize)
        assertEquals(30.sp, theme.typography.text.lineHeight)
    }

    @Test
    fun `themeFactory is called only once across multiple recompositions of StreamableMarkdownText`() {
        var factoryCallCount = 0
        val countingFactory =
            MarkdownThemeFactory {
                factoryCallCount++
                markdownTheme(spec = TonalSpec.resolve(dark = true))
            }
        var isStreaming by mutableStateOf(false)

        composeExtension.setContent {
            EnclaveTheme {
                StreamableMarkdownText(
                    markdown = "Hello world",
                    isStreaming = isStreaming,
                    themeFactory = countingFactory,
                )
            }
        }

        assertEquals(1, factoryCallCount, "themeFactory must be called exactly once at initial composition")

        // Simulate token-by-token isStreaming toggles that drive recomposition during inference.
        composeExtension.runOnIdle { isStreaming = true }
        composeExtension.runOnIdle { isStreaming = false }
        composeExtension.runOnIdle { isStreaming = true }

        assertEquals(
            1,
            factoryCallCount,
            "themeFactory must not be called again on recomposition — remember { themeFactory() } must be in place",
        )
    }

    @Test
    fun `rendered text survives isStreaming flip from true to false`() {
        var factoryCallCount = 0
        val countingFactory =
            MarkdownThemeFactory {
                factoryCallCount++
                markdownTheme(spec = TonalSpec.resolve(dark = true))
            }
        var isStreaming by mutableStateOf(true)

        composeExtension.setContent {
            EnclaveTheme {
                StreamableMarkdownText(
                    markdown = "Hello world",
                    isStreaming = isStreaming,
                    themeFactory = countingFactory,
                )
            }
        }

        composeExtension.onNodeWithText("Hello world").assertExists()

        composeExtension.runOnIdle { isStreaming = false }

        composeExtension.onNodeWithText("Hello world").assertExists()
        assertEquals(1, factoryCallCount)
    }

    @Test
    fun `completed message re-renders after leaving and re-entering composition`() {
        var show by mutableStateOf(true)

        composeExtension.setContent {
            EnclaveTheme {
                if (show) {
                    StreamableMarkdownText(
                        markdown = "Re-entry hello world",
                        isStreaming = false,
                    )
                }
            }
        }

        // First render parses asynchronously inside the library; wait for the text.
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension.onAllNodesWithText("Re-entry hello world").fetchSemanticsNodes().isNotEmpty()
        }
        composeExtension.onNodeWithText("Re-entry hello world").assertExists()

        composeExtension.runOnIdle { show = false }
        composeExtension.onNodeWithText("Re-entry hello world").assertDoesNotExist()

        composeExtension.runOnIdle { show = true }
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension.onAllNodesWithText("Re-entry hello world").fetchSemanticsNodes().isNotEmpty()
        }
        composeExtension.onNodeWithText("Re-entry hello world").assertExists()
    }

    @Test
    fun `growing prefixes with unclosed constructs render without crash`() {
        val prefixes =
            listOf(
                "Start **bo",
                "Start **bold and `co",
                "Start **bold and `code` rest ~~stri",
                "Start **bold and `code` rest ~~gone~~\n\n```kotlin\nval x =",
                "Start **bold and `code` rest ~~gone~~\n\n```kotlin\nval x = 1\n```\n\nEnd",
            )
        var markdown by mutableStateOf(prefixes.first())

        composeExtension.setContent {
            EnclaveTheme {
                StreamableMarkdownText(
                    markdown = markdown,
                    isStreaming = true,
                )
            }
        }

        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension.onAllNodesWithText("Start", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        prefixes.drop(1).forEach { prefix ->
            composeExtension.runOnIdle { markdown = prefix }
            composeExtension.waitUntil(timeoutMillis = 5_000) {
                composeExtension.onAllNodesWithText("Start", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
        }

        composeExtension.runOnIdle { markdown = prefixes.last() }
        // Streaming appends coalesce (50ms window), so the final prefix may
        // land after a throttle delay; wait for it instead of asserting instantly.
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension.onAllNodesWithText("val x = 1", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeExtension.onNodeWithText("bold", substring = true).assertExists()
        composeExtension.onNodeWithText("val x = 1", substring = true).assertExists()
        composeExtension.onNodeWithText("End", substring = true).assertExists()
    }

    @Test
    fun `inline math replaces literal source with a formula placeholder`() {
        composeExtension.setContent {
            EnclaveTheme {
                StreamableMarkdownText(
                    markdown = "Before \$x^2 + y^2\$ after",
                    isStreaming = false,
                )
            }
        }

        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension.onAllNodesWithContentDescription("x^2 + y^2").fetchSemanticsNodes().isNotEmpty()
        }
        val node = composeExtension.onNodeWithText("Before", substring = true).fetchSemanticsNode()
        val renderedText = node.config[SemanticsProperties.Text].first().text
        assertTrue(renderedText.contains("Before"), renderedText)
        assertTrue(renderedText.contains("after"), renderedText)
        assertFalse(renderedText.contains("$"), renderedText)
        composeExtension.onNodeWithContentDescription("x^2 + y^2").assertExists()
    }

    @Test
    fun `unparseable formula keeps literal source visible`() {
        composeExtension.setContent {
            EnclaveTheme {
                StreamableMarkdownText(
                    markdown = "Before \$\\unknowncmd123\$ after",
                    isStreaming = false,
                )
            }
        }

        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension.onAllNodesWithText("unknowncmd123", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        val node = composeExtension.onNodeWithText("unknowncmd123", substring = true).fetchSemanticsNode()
        val renderedText = node.config[SemanticsProperties.Text].first().text
        assertTrue(renderedText.contains("$"), renderedText)
        assertTrue(renderedText.contains("\\unknowncmd123"), renderedText)
    }

    @Test
    fun `display only formula renders centered block without literal delimiters`() {
        composeExtension.setContent {
            EnclaveTheme {
                StreamableMarkdownText(
                    markdown = "\$\$x^2\$\$",
                    isStreaming = false,
                )
            }
        }

        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension.onAllNodesWithContentDescription("x^2").fetchSemanticsNodes().isNotEmpty()
        }
        composeExtension.onNodeWithContentDescription("x^2").assertExists()
        composeExtension.onAllNodesWithText("\$\$", substring = true).fetchSemanticsNodes().forEach { node ->
            val text = runCatching { node.config[SemanticsProperties.Text].first().text }.getOrNull().orEmpty()
            assertFalse(text.contains("\$\$"), text)
        }
    }

    @Test
    fun `math looking text inside inline code stays literal`() {
        composeExtension.setContent {
            EnclaveTheme {
                StreamableMarkdownText(
                    markdown = "Code `\$x^2\$` and \$y^2\$ done",
                    isStreaming = false,
                )
            }
        }

        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension.onAllNodesWithText("\$x^2\$", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeExtension.onNodeWithText("\$x^2\$", substring = true).assertExists()
    }
}
