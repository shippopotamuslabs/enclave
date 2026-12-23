package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.memory.Memory

/**
 * Port for composing system prompts with tool contracts and memory context.
 */
interface PromptComposerPort {
    // ENC-943 (LongParameterList, 10 params): Contract surface: parameters are the port/DAO call contract.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    fun compose(
        baseSystemPrompt: String?,
        toolCatalog: List<ToolCatalogEntry>,
        activeTools: List<ToolDefinition>,
        currentChatId: String? = null,
        strategy: ToolCallStrategy = ToolCallStrategy.JSON_XML_ENVELOPE,
        coreMemories: List<Memory> = emptyList(),
        retrievedMemories: List<Memory> = emptyList(),
        retrievedSearchResults: String? = null,
        retrievedXSearchResults: String? = null,
        compactStaticPrompt: Boolean = false,
    ): String

    /**
     * Query-specific memories and pre-retrieval search payloads. Must not be folded into [compose].
     */
    fun composeVolatileTurnContext(
        retrievedMemories: List<Memory> = emptyList(),
        retrievedSearchResults: String? = null,
        retrievedXSearchResults: String? = null,
    ): String? = null
}
