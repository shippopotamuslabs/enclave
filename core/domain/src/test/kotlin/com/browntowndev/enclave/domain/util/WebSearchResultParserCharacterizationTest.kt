package com.browntowndev.enclave.domain.util

import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * ENC-934 characterization pins for [WebSearchResultParser.parse], written
 * before the LongMethod extraction so the refactor preserves current
 * behavior exactly. Cases marked QUIRK pin behavior that looks wrong;
 * they are flagged for a separate fix, not fixed here.
 */
@Tag("characterization")
class WebSearchResultParserCharacterizationTest {
    private fun parsed(
        json: String,
        messageId: MessageId = MessageId("msg1"),
    ): List<WebSearchSource> =
        (WebSearchResultParser.parse(messageId, json) as ParseOutcome.Parsed<List<WebSearchSource>>).value

    private fun assertMalformed(json: String) {
        val outcome = WebSearchResultParser.parse(MessageId("msg1"), json)
        assertEquals("invalid search result payload", (outcome as ParseOutcome.Malformed).reason)
    }

    @Test
    fun `characterization whitespace-only payload is NotThisFormat`() {
        assertEquals(ParseOutcome.NotThisFormat, WebSearchResultParser.parse(MessageId("msg1"), "  \n\t "))
    }

    @Test
    fun `characterization valid JSON scalars and null are NotThisFormat`() {
        listOf("42", "\"hello\"", "true", "null").forEach { json ->
            assertEquals(ParseOutcome.NotThisFormat, WebSearchResultParser.parse(MessageId("msg1"), json), json)
        }
    }

    @Test
    fun `characterization object without results or data is NotThisFormat`() {
        val outcome = WebSearchResultParser.parse(MessageId("msg1"), """{"foo":"bar"}""")
        assertEquals(ParseOutcome.NotThisFormat, outcome)
    }

    @Test
    fun `characterization empty results and empty data parse to empty lists`() {
        assertEquals(0, parsed("""{"results":[]}""").size)
        assertEquals(0, parsed("""{"data":[]}""").size)
    }

    @Test
    fun `characterization results takes precedence over data and messageId propagates`() {
        val messageId = MessageId("msg_assistant_9")
        val json =
            """{"results":[{"title":"R","url":"https://r.example","content":"rc"}],
"data":[{"title":"D","url":"https://d.example","content":"dc"}]}"""
        val sources = parsed(json, messageId)
        assertEquals(1, sources.size)
        assertEquals("R", sources[0].title)
        assertEquals(messageId, sources[0].messageId)
        assertFalse(sources[0].extracted)
    }

    @Test
    fun `characterization data is used when results is absent`() {
        val sources = parsed("""{"data":[{"title":"D","url":"https://d.example","content":"dc","score":0.5}]}""")
        assertEquals(1, sources.size)
        assertEquals("D", sources[0].title)
        assertEquals(0.5, sources[0].score)
    }

    @Test
    fun `characterization QUIRK non-array results is Malformed even when data is a valid array`() {
        assertMalformed("""{"results":{"a":1},"data":[{"url":"https://d.example","content":"dc"}]}""")
    }

    @Test
    fun `characterization QUIRK null results is Malformed even when data is a valid array`() {
        assertMalformed("""{"results":null,"data":[{"url":"https://d.example","content":"dc"}]}""")
    }

    @Test
    fun `characterization malformed JSON variants are Malformed with the fixed reason`() {
        listOf("{", "[", "not json", """{"results":[""").forEach { assertMalformed(it) }
    }

    @Test
    fun `characterization whitespace padded X array still parses`() {
        val sources = parsed("""  [{"text":"t","url":"https://x.example/1"}]  """)
        assertEquals(1, sources.size)
        assertEquals("t", sources[0].content)
    }

    @Test
    fun `characterization X array prefers text over content and falls back to content`() {
        val json =
            """[{"text":"T1","content":"C1","url":"https://x.example/1"},
{"content":"C2","url":"https://x.example/2"}]"""
        val sources = parsed(json)
        assertEquals(listOf("T1", "C2"), sources.map { it.content })
    }

    @Test
    fun `characterization QUIRK X array empty text shadows non-empty content and drops the item`() {
        val sources = parsed("""[{"text":"","content":"Real","url":"https://x.example/1"}]""")
        assertEquals(0, sources.size)
    }

    @Test
    fun `characterization X array skips blank url and missing content but keeps siblings`() {
        val json =
            """[{"text":"a","url":" "},{"url":"https://x.example/2"},
{"text":"kept","url":"https://x.example/3"}]"""
        val sources = parsed(json)
        assertEquals(listOf("kept"), sources.map { it.content })
    }

    @Test
    fun `characterization X array title falls back to username then X Post and ignores title field`() {
        val json =
            """[{"text":"a","url":"https://x.example/1","username":"handle"},
{"text":"b","url":"https://x.example/2","title":"Ignored"}]"""
        val sources = parsed(json)
        assertEquals(listOf("handle", "X Post"), sources.map { it.title })
    }

    @Test
    fun `characterization QUIRK X array empty user_name shadows username leaving a blank title`() {
        val sources = parsed("""[{"text":"a","url":"https://x.example/1","user_name":"","username":"handle"}]""")
        assertEquals(1, sources.size)
        assertEquals("", sources[0].title)
    }

    @Test
    fun `characterization QUIRK X array score uses impact_score only and defaults to 1_0`() {
        val json =
            """[{"text":"a","url":"https://x.example/1","impact_score":5.5},
{"text":"b","url":"https://x.example/2","score":9.9}]"""
        assertEquals(listOf(5.5, 1.0), parsed(json).map { it.score })
    }

    @Test
    fun `characterization QUIRK X array with a non-object element makes the whole payload Malformed`() {
        assertMalformed("""[{"text":"a","url":"https://x.example/1"},42]""")
    }

    @Test
    fun `characterization X array coerces a numeric text primitive to its literal content`() {
        val sources = parsed("""[{"text":123,"url":"https://x.example/1"}]""")
        assertEquals("123", sources[0].content)
    }

    @Test
    fun `characterization object title chain is user_name then username then title then Source`() {
        val json =
            """{"results":[
{"user_name":"U1","username":"h1","title":"T1","url":"https://e.example/1","content":"c"},
{"username":"h2","title":"T2","url":"https://e.example/2","content":"c"},
{"title":"T3","url":"https://e.example/3","content":"c"},
{"url":"https://e.example/4","content":"c"}]}"""
        assertEquals(listOf("U1", "h2", "T3", "Source"), parsed(json).map { it.title })
    }

    @Test
    fun `characterization object score chain is impact_score then score then 0_0`() {
        val json =
            """{"results":[
{"impact_score":3.0,"score":9.0,"url":"https://e.example/1","content":"c"},
{"score":0.25,"url":"https://e.example/2","content":"c"},
{"url":"https://e.example/3","content":"c"}]}"""
        assertEquals(listOf(3.0, 0.25, 0.0), parsed(json).map { it.score })
    }

    @Test
    fun `characterization object prefers text over content and falls back to content`() {
        val json =
            """{"results":[
{"text":"T1","content":"C1","url":"https://e.example/1"},
{"content":"C2","url":"https://e.example/2"}]}"""
        assertEquals(listOf("T1", "C2"), parsed(json).map { it.content })
    }

    @Test
    fun `characterization QUIRK object empty text shadows non-empty content and drops the item`() {
        val sources = parsed("""{"results":[{"text":"","content":"Real","url":"https://e.example/1"}]}""")
        assertEquals(0, sources.size)
    }

    @Test
    fun `characterization object skips missing url and missing content but keeps siblings`() {
        val json =
            """{"results":[{"content":"no-url"},{"url":"https://e.example/2"},
{"url":"https://e.example/3","content":"kept"}]}"""
        assertEquals(listOf("kept"), parsed(json).map { it.content })
    }

    @Test
    fun `characterization QUIRK object results with a non-object element makes the whole payload Malformed`() {
        assertMalformed("""{"results":[{"url":"https://e.example/1","content":"c"},"str"]}""")
    }

    @Test
    fun `characterization QUIRK object null url is kept as the literal string null`() {
        val sources = parsed("""{"results":[{"title":"T","url":null,"content":"C"}]}""")
        assertEquals(1, sources.size)
        assertEquals("null", sources[0].url)
    }
}
