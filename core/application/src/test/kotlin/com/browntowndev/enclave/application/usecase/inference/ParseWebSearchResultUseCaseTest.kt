package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.util.ParseOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ParseWebSearchResultUseCaseTest {
    private val useCase = ParseWebSearchResultUseCase()
    private val messageId = MessageId("msg1")

    @Test
    fun `execute delegates standard results preserving order`() {
        val json =
            """{"results":[{"title":"A","url":"https://a.example","content":"first","score":0.5},""" +
                """{"title":"B","url":"https://b.example","content":"second","score":0.9}]}"""
        val sources = (useCase.execute(messageId, json) as ParseOutcome.Parsed).value

        assertEquals(listOf("https://a.example", "https://b.example"), sources.map { it.url })
        assertEquals(listOf("A", "B"), sources.map { it.title })
    }

    @Test
    fun `execute returns empty parsed list for empty array payload`() {
        val outcome = useCase.execute(messageId, "[]")
        assertEquals(0, (outcome as ParseOutcome.Parsed).value.size)
    }

    @Test
    fun `execute returns NotThisFormat for blank and error-shaped payloads`() {
        assertEquals(ParseOutcome.NotThisFormat, useCase.execute(messageId, ""))
        assertEquals(ParseOutcome.NotThisFormat, useCase.execute(messageId, """{"error":"tool failed"}"""))
    }

    @Test
    fun `execute returns Malformed with bounded reason for invalid json`() {
        val outcome = useCase.execute(messageId, "{not json")
        assertEquals("invalid search result payload", (outcome as ParseOutcome.Malformed).reason)
    }
}
