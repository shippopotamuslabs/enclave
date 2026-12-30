package com.browntowndev.enclave.core.ui.component.markdown

import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class EnclaveMarkdownComponentsTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `admonition renders title and body without the literal marker`() {
        composeExtension.setContent {
            EnclaveTheme {
                StreamableMarkdownText(
                    markdown = "> [!TIP] Handy tip\n> Use the spec colors.",
                    isPreview = true,
                )
            }
        }

        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension.onAllNodesWithText("Handy tip").fetchSemanticsNodes().isNotEmpty()
        }
        composeExtension.onNodeWithText("Handy tip").assertExists()
        composeExtension.onNodeWithText("Use the spec colors.").assertExists()
        assertTrue(
            composeExtension
                .onAllNodesWithText("[!TIP]", substring = true)
                .fetchSemanticsNodes()
                .isEmpty(),
        )
    }

    @Test
    fun `lowercase admonition type renders with the type name as title`() {
        composeExtension.setContent {
            EnclaveTheme {
                StreamableMarkdownText(
                    markdown = "> [!warning]\n> Watch out.",
                    isPreview = true,
                )
            }
        }

        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension.onAllNodesWithText("Warning").fetchSemanticsNodes().isNotEmpty()
        }
        composeExtension.onNodeWithText("Warning").assertExists()
        composeExtension.onNodeWithText("Watch out.").assertExists()
    }

    @Test
    fun `unknown admonition marker stays a literal blockquote`() {
        composeExtension.setContent {
            EnclaveTheme {
                StreamableMarkdownText(
                    markdown = "> [!FOO] Mystery\n> Body text.",
                    isPreview = true,
                )
            }
        }

        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension
                .onAllNodesWithText("[!FOO]", substring = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeExtension.onNodeWithText("[!FOO]", substring = true).assertExists()
    }

    @Test
    fun `code fence header shows the language label and copy button`() {
        composeExtension.setContent {
            EnclaveTheme {
                StreamableMarkdownText(
                    markdown = "```kotlin title=\"Main.kt\"\nval answer = 42\n```",
                    isPreview = true,
                )
            }
        }

        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension.onAllNodesWithText("kotlin").fetchSemanticsNodes().isNotEmpty()
        }
        composeExtension.onNodeWithText("kotlin").assertExists()
        composeExtension.onNodeWithContentDescription("Copy code").assertExists()

        composeExtension.onNodeWithContentDescription("Copy code").performClick()
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension.onAllNodesWithContentDescription("Copied").fetchSemanticsNodes().isNotEmpty()
        }
        composeExtension.onNodeWithContentDescription("Copied").assertExists()
    }

    @Test
    fun `code fence without language still shows the copy button`() {
        composeExtension.setContent {
            EnclaveTheme {
                StreamableMarkdownText(
                    markdown = "```\nval answer = 42\n```",
                    isPreview = true,
                )
            }
        }

        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension
                .onAllNodesWithContentDescription("Copy code")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeExtension.onNodeWithContentDescription("Copy code").assertExists()

        composeExtension.onNodeWithContentDescription("Copy code").performClick()
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension.onAllNodesWithContentDescription("Copied").fetchSemanticsNodes().isNotEmpty()
        }
        composeExtension.onNodeWithContentDescription("Copied").assertExists()
    }

    @Test
    fun `parseAdmonition extracts type title and body`() {
        val admonition = parseAdmonition("> [!TIP] Handy tip\n> Use **spec** colors.")
        assertEquals("TIP", admonition?.type)
        assertEquals("Handy tip", admonition?.title)
        assertEquals("Use **spec** colors.", admonition?.body)
    }

    @Test
    fun `parseAdmonition returns null for plain and unknown quotes`() {
        assertEquals(null, parseAdmonition("> A blockquote line."))
        assertEquals(null, parseAdmonition("> [!FOO] Mystery\n> Body text."))
        assertEquals(null, parseAdmonition("Intro\n> [!TIP] Late"))
    }
}
