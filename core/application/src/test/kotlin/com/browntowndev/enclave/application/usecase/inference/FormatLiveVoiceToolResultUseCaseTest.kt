package com.browntowndev.enclave.application.usecase.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FormatLiveVoiceToolResultUseCaseTest {
    private val useCase = FormatLiveVoiceToolResultUseCase()

    @Test
    fun `toolNotAllowedResultJson delegates to the domain formatter`() {
        assertEquals(
            """{"error":"tool_not_allowed","tool":"web_search"}""",
            useCase.toolNotAllowedResultJson("web_search"),
        )
    }

    @Test
    fun `toolErrorResultJson delegates to the domain formatter with fallback message`() {
        assertEquals("""{"error":"boom"}""", useCase.toolErrorResultJson("boom"))
        assertEquals("""{"error":"tool execution failed"}""", useCase.toolErrorResultJson(null))
    }

    @Test
    fun `toolOutboundBlockedResultJson delegates to the domain formatter`() {
        assertEquals(
            """{"error":"outbound_tool_blocked","reason":"User declined outbound network request after private vault access."}""",
            useCase.toolOutboundBlockedResultJson(),
        )
    }
}
