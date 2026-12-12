package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

class ProfileAnalysisToolDefinitionTest {
    @Test
    fun `PP-100 LIST_CONVERSATIONS is in ALL_TOOLS and resolves by name`() {
        val found = ProfileAnalysisTools.fromName("list_conversations")
        assertNotNull(found)
        assertEquals(ProfileAnalysisTools.LIST_CONVERSATIONS, found)
    }

    @Test
    fun `PP-101 READ_CONVERSATION is in ALL_TOOLS and resolves by name`() {
        assertNotNull(ProfileAnalysisTools.fromName("read_conversation"))
    }

    @Test
    fun `PP-102 SEARCH_CONVERSATIONS is in ALL_TOOLS and resolves by name`() {
        assertNotNull(ProfileAnalysisTools.fromName("search_conversations"))
    }

    @Test
    fun `PP-103 RECORD_FINDING is in ALL_TOOLS and resolves by name`() {
        assertNotNull(ProfileAnalysisTools.fromName("record_finding"))
    }

    @Test
    fun `PP-104 READ_FINDINGS is in ALL_TOOLS and resolves by name`() {
        assertNotNull(ProfileAnalysisTools.fromName("read_findings"))
    }

    // PP-105..PP-108 decode cases moved to ToolArgumentsCodecTest (ENC-686).
}
