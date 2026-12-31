package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.feature.chat.ToolCallStatusUi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Pins the ENC-1197 wave label grammar, duration format, and per-family card detail. */
class ToolCallUiMapperTest {
    private fun record(
        toolName: String = "web_search",
        status: ToolCallStatus = ToolCallStatus.COMPLETED,
        durationMs: Long? = 400L,
        summary: String? = "Searched the web",
        detailJson: String? = null,
        argumentsJson: String = "{}",
        resultJson: String? = null,
        failureMessage: String? = null,
        argumentsTruncated: Boolean = false,
        resultTruncated: Boolean = false,
    ) = ToolCallRecord(
        callId = "c-${toolName}-${status.name}",
        toolName = toolName,
        status = status,
        durationMs = durationMs,
        summary = summary,
        detailJson = detailJson,
        argumentsJson = argumentsJson,
        resultJson = resultJson,
        failureMessage = failureMessage,
        argumentsTruncated = argumentsTruncated,
        resultTruncated = resultTruncated,
    )

    @Test
    fun `label grammar running singular and plural`() {
        assertEquals(
            "Running 1 tool call",
            ToolCallUiMapper.waveLabel(listOf(record(status = ToolCallStatus.RUNNING))),
        )
        assertEquals(
            "Running 2 tool calls",
            ToolCallUiMapper.waveLabel(
                listOf(
                    record(status = ToolCallStatus.RUNNING),
                    record(status = ToolCallStatus.COMPLETED),
                ),
            ),
        )
    }

    @Test
    fun `label grammar performed singular and plural`() {
        assertEquals(
            "Performed 1 tool call",
            ToolCallUiMapper.waveLabel(listOf(record())),
        )
        assertEquals(
            "Performed 3 tool calls",
            ToolCallUiMapper.waveLabel(listOf(record(), record(), record())),
        )
    }

    @Test
    fun `label grammar all failed`() {
        assertEquals(
            "1 tool call failed",
            ToolCallUiMapper.waveLabel(listOf(record(status = ToolCallStatus.FAILED))),
        )
        assertEquals(
            "2 tool calls failed",
            ToolCallUiMapper.waveLabel(
                listOf(record(status = ToolCallStatus.FAILED), record(status = ToolCallStatus.FAILED)),
            ),
        )
    }

    @Test
    fun `label grammar mixed wave keeps performed and cancelled wave names outcome`() {
        assertEquals(
            "Performed 2 tool calls",
            ToolCallUiMapper.waveLabel(
                listOf(record(), record(status = ToolCallStatus.FAILED)),
            ),
        )
        assertEquals(
            "1 tool call cancelled",
            ToolCallUiMapper.waveLabel(listOf(record(status = ToolCallStatus.CANCELLED))),
        )
        assertEquals(
            "2 tool calls cancelled",
            ToolCallUiMapper.waveLabel(
                listOf(
                    record(status = ToolCallStatus.CANCELLED),
                    record(status = ToolCallStatus.CANCELLED),
                ),
            ),
        )
        assertEquals(
            "1 tool call interrupted",
            ToolCallUiMapper.waveLabel(listOf(record(status = ToolCallStatus.INTERRUPTED))),
        )
        assertEquals(
            "2 tool calls interrupted",
            ToolCallUiMapper.waveLabel(
                listOf(
                    record(status = ToolCallStatus.INTERRUPTED),
                    record(status = ToolCallStatus.INTERRUPTED),
                ),
            ),
        )
    }

    @Test
    fun `label grammar mixed stopped wave names the stopped part`() {
        assertEquals(
            "Performed 1 of 2 tool calls, 1 cancelled",
            ToolCallUiMapper.waveLabel(
                listOf(record(), record(status = ToolCallStatus.CANCELLED)),
            ),
        )
        assertEquals(
            "Performed 1 of 2 tool calls, 1 interrupted",
            ToolCallUiMapper.waveLabel(
                listOf(record(), record(status = ToolCallStatus.INTERRUPTED)),
            ),
        )
        assertEquals(
            "2 tool calls, 1 cancelled",
            ToolCallUiMapper.waveLabel(
                listOf(record(status = ToolCallStatus.FAILED), record(status = ToolCallStatus.CANCELLED)),
            ),
        )
        assertEquals(
            "3 tool calls, 1 cancelled, 1 interrupted",
            ToolCallUiMapper.waveLabel(
                listOf(
                    record(status = ToolCallStatus.FAILED),
                    record(status = ToolCallStatus.CANCELLED),
                    record(status = ToolCallStatus.INTERRUPTED),
                ),
            ),
        )
    }

    @Test
    fun `wave failed count drives the mixed-wave row chip`() {
        assertEquals(0, ToolCallUiMapper.waveFailedCount(listOf(record(), record())))
        assertEquals(
            1,
            ToolCallUiMapper.waveFailedCount(
                listOf(record(), record(status = ToolCallStatus.FAILED)),
            ),
        )
        assertEquals(
            2,
            ToolCallUiMapper.waveFailedCount(
                listOf(
                    record(status = ToolCallStatus.FAILED),
                    record(status = ToolCallStatus.FAILED),
                ),
            ),
        )
        // Running waves keep the existing label even with a failure present.
        assertEquals(
            "Running 2 tool calls",
            ToolCallUiMapper.waveLabel(
                listOf(
                    record(status = ToolCallStatus.RUNNING),
                    record(status = ToolCallStatus.FAILED),
                ),
            ),
        )
    }

    @Test
    fun `duration formats tenths minutes and hours and hides while running`() {
        assertEquals("0.4s", ToolCallUiMapper.formatToolDuration(400L))
        assertEquals("1.2s", ToolCallUiMapper.formatToolDuration(1200L))
        assertEquals("1m 05s", ToolCallUiMapper.formatToolDuration(65_000L))
        assertEquals("1h 02m", ToolCallUiMapper.formatToolDuration(3_720_000L))
        assertEquals("1m 00s", ToolCallUiMapper.formatToolDuration(59_999L))
        assertEquals("1m 00s", ToolCallUiMapper.formatToolDuration(59_950L))
        assertNull(ToolCallUiMapper.formatToolDuration(null))
        val running =
            ToolCallUiMapper.toCardUi(record(status = ToolCallStatus.RUNNING, durationMs = 900L))
        assertEquals(ToolCallStatusUi.RUNNING, running.status)
        assertNull(running.durationText)
    }

    @Test
    fun `web search detail renders result rows with domains`() {
        val card =
            ToolCallUiMapper.toCardUi(
                record(
                    detailJson =
                        """{"query":"cats","count":2,"results":[{"title":"All about cats","url":"https://example.com/cats"},{"title":"Dogs","url":"https://pets.example.org/dogs"}]}""",
                ),
            )
        assertEquals("Web search", card.title)
        assertEquals(
            listOf("example.com", "pets.example.org"),
            card.rows.map { it.subtitle },
        )
        assertEquals(listOf("All about cats", "Dogs"), card.rows.map { it.title })
        assertTrue(card.fields.any { it.label == "Query" && it.value == "cats" })
        assertTrue(card.fields.none { it.label == "Results" })
    }

    @Test
    fun `web extract detail renders fields and bounded preview`() {
        val card =
            ToolCallUiMapper.toCardUi(
                record(
                    toolName = "web_extract",
                    detailJson = """{"url":"https://example.com/a","host":"example.com","size":42}""",
                    resultJson = """{"url":"https://example.com/a","content":"Extracted body text"}""",
                ),
            )
        assertEquals("Web page", card.title)
        assertTrue(card.fields.any { it.label == "Host" && it.value == "example.com" })
        assertEquals("Extracted body text", card.previewText)
    }

    @Test
    fun `library media coding x memory generic details render fields`() {
        val artifact =
            ToolCallUiMapper.toCardUi(
                record(
                    toolName = "search_library",
                    detailJson = """{"title":"Quarterly Plan","artifactId":"art-1","blocks":3}""",
                ),
            )
        assertEquals("Library search", artifact.title)
        assertTrue(artifact.fields.any { it.label == "Artifact id" && it.value == "art-1" })

        val media =
            ToolCallUiMapper.toCardUi(
                record(
                    toolName = "generate_image",
                    detailJson = """{"type":"image","count":1,"prompt":"a red kite"}""",
                ),
            )
        assertEquals("Image", media.title)
        assertTrue(media.fields.any { it.label == "Prompt" && it.value == "a red kite" })

        val coding =
            ToolCallUiMapper.toCardUi(
                record(
                    toolName = "run_command",
                    argumentsJson = """{"command":"ls -la","cwd":"/workspace"}""",
                ),
            )
        assertEquals("Command", coding.title)
        assertTrue(coding.fields.any { it.label == "Command" && it.value == "ls -la" })

        val xCard =
            ToolCallUiMapper.toCardUi(
                record(
                    toolName = "search_x_recent",
                    detailJson =
                        """{"query":"kotlin","count":1,"results":[{"title":"Kotlin 2.0 ships","url":"https://x.com/kotlin/status/1"}]}""",
                ),
            )
        assertEquals("X search", xCard.title)
        assertEquals(listOf("x.com"), xCard.rows.map { it.subtitle })

        val memory =
            ToolCallUiMapper.toCardUi(
                record(
                    toolName = "search_chat_history",
                    argumentsJson = """{"queries":["trip plan","flights"]}""",
                ),
            )
        assertEquals("Chat history", memory.title)
        assertTrue(memory.fields.any { it.value.contains("trip plan") })

        val generic =
            ToolCallUiMapper.toCardUi(
                record(
                    toolName = "some_future_tool",
                    argumentsJson = """{"input":"hello"}""",
                    summary = null,
                ),
            )
        assertEquals("Some Future Tool", generic.title)
        assertEquals("Some Future Tool", generic.summary)
        assertTrue(generic.fields.any { it.label == "Input" && it.value == "hello" })
    }

    @Test
    fun `failed card carries failure message as error field and raw payloads pass through`() {
        val card =
            ToolCallUiMapper.toCardUi(
                record(
                    status = ToolCallStatus.FAILED,
                    failureMessage = "network timed out",
                    argumentsJson = """{"query":"cats"}""",
                    resultJson = """{"error":"network timed out"}""",
                    resultTruncated = true,
                ),
            )
        assertEquals(ToolCallStatusUi.FAILED, card.status)
        assertTrue(card.fields.any { it.label == "Error" && it.value == "network timed out" })
        assertEquals("""{"query":"cats"}""", card.argumentsJson)
        assertEquals("""{"error":"network timed out"}""", card.resultJson)
        assertTrue(card.resultTruncated)
    }

    @Test
    fun `error field survives when detail fields already fill the cap`() {
        val manyArgs = (1..10).joinToString(",") { "\"k$it\":\"v$it\"" }
        val card =
            ToolCallUiMapper.toCardUi(
                record(status = ToolCallStatus.FAILED, failureMessage = "boom", argumentsJson = "{$manyArgs}"),
            )
        assertTrue(card.fields.any { it.label == "Error" && it.value == "boom" })
        assertEquals(8, card.fields.size)
    }

    @Test
    fun `livevoice banner derives from tool visuals`() {
        val banner = toolBannerUiFor("web_search")
        assertEquals("Web search", banner.label)
        val vision = toolBannerUiFor("attached_image_inspect")
        assertEquals(com.browntowndev.enclave.feature.chat.ToolCallBannerKind.IMAGE, vision.kind)
        val unknown = toolBannerUiFor("not_a_real_tool")
        assertEquals("Not A Real Tool", unknown.label)
    }
}
