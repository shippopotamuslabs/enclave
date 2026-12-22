package com.browntowndev.enclave.domain.util

import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.util.ArtifactContextCompressor.ArtifactCompressionOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

class ArtifactContextCompressorTest {
    @Test
    fun `compress squashes append_blocks calls and retains last block text`() {
        val history =
            listOf(
                ChatMessage(Role.USER, "Start a report"),
                ChatMessage(Role.ASSISTANT, "call:start_artifact{\"title\":\"Report\"}"),
                ChatMessage(Role.USER, "{\"status\":\"success\",\"artifactId\":\"123\"}"),
                ChatMessage(
                    Role.ASSISTANT,
                    "call:append_blocks{\"artifactId\":\"123\",\"blocks\":[{\"type\":\"paragraph\",\"text\":\"Part 1\"}]}",
                ),
                ChatMessage(Role.USER, "{\"status\":\"success\",\"totalBlocks\":1}"),
                ChatMessage(
                    Role.ASSISTANT,
                    "call:append_blocks{\"artifactId\":\"123\",\"blocks\":[{\"type\":\"paragraph\",\"text\":\"Part 2\"}]}",
                ),
                ChatMessage(Role.USER, "{\"status\":\"success\",\"totalBlocks\":2}"),
                ChatMessage(Role.ASSISTANT, "Now I will continue..."),
            )

        val outcome = ArtifactContextCompressor.compress(history)
        val compressed = (outcome as ArtifactCompressionOutcome.Success).messages

        // Expected:
        // USER: Start a report
        // ASSISTANT: call:start_artifact...
        // USER: {"status":"success","artifactId":"123"}
        // SYSTEM: Summary with "Part 2"
        // ASSISTANT: Now I will continue...

        assertEquals(5, compressed.size)
        assertEquals(Role.USER, compressed[0].role)
        assertEquals(Role.ASSISTANT, compressed[1].role)
        assertEquals(Role.USER, compressed[2].role)
        assertEquals(Role.SYSTEM, compressed[3].role)
        assertEquals(Role.ASSISTANT, compressed[4].role)

        assertTrue(compressed[3].content.contains("generated 2 blocks"))
        assertTrue(compressed[3].content.contains("\"Part 2\""))
    }

    @Test
    fun `compress handles no append_blocks gracefully`() {
        val history =
            listOf(
                ChatMessage(Role.USER, "Hello"),
                ChatMessage(Role.ASSISTANT, "Hi"),
            )
        val outcome = ArtifactContextCompressor.compress(history)
        assertEquals(ArtifactCompressionOutcome.Success(history), outcome)
    }

    @Test
    fun `compress returns Malformed when totalBlocks is not an integer`() {
        val history =
            listOf(
                ChatMessage(Role.USER, "Start a report"),
                ChatMessage(Role.ASSISTANT, "call:append_blocks{\"blocks\":[]}"),
                ChatMessage(Role.USER, "{\"status\":\"success\",\"totalBlocks\":\"two\"}"),
            )
        val outcome = ArtifactContextCompressor.compress(history)
        val malformed = outcome as ArtifactCompressionOutcome.Malformed
        assertEquals("totalBlocks is not an integer", malformed.reason)
    }

    @Test
    fun `compress returns Malformed when totalBlocks is not a primitive`() {
        val history =
            listOf(
                ChatMessage(Role.USER, "{\"status\":\"success\",\"totalBlocks\":{\"count\":2}}"),
            )
        val outcome = ArtifactContextCompressor.compress(history)
        val malformed = outcome as ArtifactCompressionOutcome.Malformed
        assertEquals("totalBlocks is not an integer", malformed.reason)
    }

    @Test
    fun `compress skips non-JSON history entries as ordinary content`() {
        val history =
            listOf(
                ChatMessage(Role.USER, "not json at all"),
                ChatMessage(Role.USER, "{\"status\":\"success\",\"totalBlocks\":3}"),
                ChatMessage(Role.ASSISTANT, "done"),
            )
        val outcome = ArtifactContextCompressor.compress(history)
        val success = outcome as ArtifactCompressionOutcome.Success
        // The non-JSON entry is preserved untouched; only artifact-loop entries compress.
        assertTrue(success.messages.any { it.content == "not json at all" })
    }

    @Test
    @Tag("characterization")
    @DisplayName("characterization: empty history compresses to empty success")
    fun emptyHistory() {
        assertEquals(ArtifactCompressionOutcome.Success(emptyList()), ArtifactContextCompressor.compress(emptyList()))
    }

    @Test
    @Tag("characterization")
    @DisplayName("characterization: non-object JSON and non-success payloads are ordinary content")
    fun nonMatchingPayloadsAreSkipped() {
        val history =
            listOf(
                ChatMessage(Role.USER, "[1,2,3]"),
                ChatMessage(Role.USER, "\"just a string\""),
                ChatMessage(Role.USER, "{\"status\":\"error\",\"totalBlocks\":\"two\"}"),
            )

        assertEquals(ArtifactCompressionOutcome.Success(history), ArtifactContextCompressor.compress(history))
    }

    @Test
    @Tag("characterization")
    @DisplayName("characterization: a success payload from an assistant message does not start a loop")
    fun assistantPayloadDoesNotStartLoop() {
        val history =
            listOf(
                ChatMessage(Role.ASSISTANT, "{\"status\":\"success\",\"totalBlocks\":3}"),
                ChatMessage(Role.ASSISTANT, "hi"),
            )

        assertEquals(ArtifactCompressionOutcome.Success(history), ArtifactContextCompressor.compress(history))
    }

    @Test
    @Tag("characterization")
    @DisplayName("characterization: summary without a last block is the exact generic wording")
    fun genericSummaryExactWording() {
        val history =
            listOf(
                successResult("2"),
                ChatMessage(Role.ASSISTANT, "next"),
            )

        val expected =
            "System Note: Previous document blocks have been saved to the local artifact database. " +
                "You have generated 2 blocks so far. Continue your generation from where you left off. " +
                "Do not repeat any previously generated content."
        assertEquals(
            listOf(ChatMessage(Role.SYSTEM, expected), ChatMessage(Role.ASSISTANT, "next")),
            successMessages(history),
        )
    }

    @Test
    @Tag("characterization")
    @DisplayName("characterization: latex is the fallback last-block text when there is no text field")
    fun latexFallbackLastBlockText() {
        val history =
            listOf(
                ChatMessage(Role.USER, "start"),
                appendCall("[{\"type\":\"equation\",\"latex\":\"E=mc^2\"}]"),
                successResult("1"),
                ChatMessage(Role.ASSISTANT, "next"),
            )

        val summary = successMessages(history).single { it.role == Role.SYSTEM }.content
        assertTrue(summary.contains("The literal text of your last generated block was: \"E=mc^2\"."))
        assertTrue(summary.contains("CONTINUE your generation seamlessly"))
    }

    @Test
    @Tag("characterization")
    @DisplayName("characterization: a list block's last item is NOT retained (regex truncates at the nested array)")
    fun listItemsLastBlockTextIsNotRetained() {
        val history =
            listOf(
                ChatMessage(Role.USER, "start"),
                appendCall("[{\"type\":\"list\",\"items\":[\"a\",\"b\"]}]"),
                successResult("1"),
                ChatMessage(Role.ASSISTANT, "next"),
            )

        val summary = successMessages(history).single { it.role == Role.SYSTEM }.content
        assertTrue(summary.contains("Continue your generation from where you left off."))
        assertFalse(summary.contains("\"b\""))
    }

    @Test
    @Tag("characterization")
    @DisplayName("characterization: totalBlocks of zero is accepted")
    fun zeroTotalBlocksAccepted() {
        val history =
            listOf(
                ChatMessage(Role.USER, "start"),
                appendCall("[{\"type\":\"paragraph\",\"text\":\"Zero\"}]"),
                successResult("0"),
                ChatMessage(Role.ASSISTANT, "next"),
            )

        val summary = successMessages(history).single { it.role == Role.SYSTEM }.content
        assertTrue(summary.contains("generated 0 blocks so far."))
    }

    @Test
    @Tag("characterization")
    @DisplayName("characterization: a trailing append loop is dropped with no summary inserted")
    fun trailingLoopDropsWithoutSummary() {
        val history =
            listOf(
                ChatMessage(Role.USER, "start"),
                appendCall("[{\"type\":\"paragraph\",\"text\":\"Part 1\"}]"),
                successResult("1"),
            )

        assertEquals(listOf(ChatMessage(Role.USER, "start")), successMessages(history))
    }

    @Test
    @Tag("characterization")
    @DisplayName("characterization: two separated loops each get a summary carrying the most recent totals")
    fun twoLoopsEachGetMostRecentSummary() {
        val history =
            listOf(
                ChatMessage(Role.USER, "doc please"),
                appendCall("[{\"type\":\"paragraph\",\"text\":\"One\"}]"),
                successResult("1"),
                ChatMessage(Role.ASSISTANT, "middle"),
                appendCall("[{\"type\":\"paragraph\",\"text\":\"Two\"}]"),
                successResult("2"),
                ChatMessage(Role.ASSISTANT, "end"),
            )

        val compressed = successMessages(history)
        val summaries = compressed.filter { it.role == Role.SYSTEM }
        assertEquals(5, compressed.size)
        assertEquals(2, summaries.size)
        summaries.forEach { summary ->
            assertTrue(summary.content.contains("generated 2 blocks so far."))
            assertTrue(summary.content.contains("\"Two\""))
        }
    }

    @Test
    @Tag("characterization")
    @DisplayName("characterization: prose merely mentioning append_blocks is dropped from a compressed history")
    fun proseMentioningAppendBlocksIsDropped() {
        val history =
            listOf(
                ChatMessage(Role.USER, "start"),
                appendCall("[{\"type\":\"paragraph\",\"text\":\"Part\"}]"),
                successResult("1"),
                ChatMessage(Role.ASSISTANT, "append_blocks is a tool"),
                ChatMessage(Role.ASSISTANT, "continue"),
            )

        val compressed = successMessages(history)
        assertEquals(listOf(Role.USER, Role.SYSTEM, Role.ASSISTANT), compressed.map { it.role })
        assertEquals("continue", compressed.last().content)
    }

    @Test
    @Tag("characterization")
    @DisplayName("characterization: a malformed older payload fails even when the most recent payload is valid")
    fun olderMalformedPayloadStillFails() {
        val history =
            listOf(
                successResult("\"two\""),
                appendCall("[{\"type\":\"paragraph\",\"text\":\"Part\"}]"),
                successResult("2"),
                ChatMessage(Role.ASSISTANT, "next"),
            )

        val malformed = ArtifactContextCompressor.compress(history) as ArtifactCompressionOutcome.Malformed
        assertEquals("totalBlocks is not an integer", malformed.reason)
    }

    @Test
    @Tag("characterization")
    @DisplayName("characterization: a fractional totalBlocks is malformed")
    fun fractionalTotalBlocksIsMalformed() {
        val history = listOf(successResult("2.0"))

        val malformed = ArtifactContextCompressor.compress(history) as ArtifactCompressionOutcome.Malformed
        assertEquals("totalBlocks is not an integer", malformed.reason)
    }

    private fun appendCall(blocksJson: String): ChatMessage =
        ChatMessage(Role.ASSISTANT, "call:append_blocks{\"artifactId\":\"123\",\"blocks\":$blocksJson}")

    private fun successResult(totalBlocks: String): ChatMessage =
        ChatMessage(Role.USER, "{\"status\":\"success\",\"totalBlocks\":$totalBlocks}")

    private fun successMessages(history: List<ChatMessage>): List<ChatMessage> =
        (ArtifactContextCompressor.compress(history) as ArtifactCompressionOutcome.Success).messages
}
