package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.inference.AgentLoopToolCatalogJson
import com.browntowndev.enclave.domain.model.inference.AgentLoopToolSemanticsResources
import com.browntowndev.enclave.domain.model.inference.ToolEnvelopeBatch
import com.browntowndev.enclave.domain.model.inference.ToolEnvelopeField

/**
 * Pure-domain port exposing the canonical tool-call parser implemented in
 * Rust `agent_core`. The `:core:infrastructure:agent` module provides the UniFFI-backed
 * adapter; tests provide a Fake.
 */
interface ToolEnvelopeParserPort {
    fun parse(
        raw: String,
        toolSemanticsJson: String = AgentLoopToolSemanticsResources.enclaveDefaultJson,
        toolCatalogJson: String = AgentLoopToolCatalogJson.fullCatalogFileJson,
    ): ToolEnvelopeBatch

    fun coerceProviderArguments(
        toolName: String,
        argsJson: String,
        toolSemanticsJson: String = AgentLoopToolSemanticsResources.enclaveDefaultJson,
        toolCatalogJson: String = AgentLoopToolCatalogJson.fullCatalogFileJson,
    ): ToolEnvelopeField

    /**
     * Plain-map variant of [coerceProviderArguments] for application callers
     * that hold arguments as a map (ENC-695). Converting the map to wire JSON
     * is infrastructure work, so the implementation owns that conversion;
     * the String overload above remains for infrastructure callers that
     * already hold encoded JSON (e.g. provider-SDK payloads serialized in
     * the infrastructure inference module).
     */
    fun coerceProviderArguments(
        toolName: String,
        arguments: Map<String, *>,
        toolSemanticsJson: String = AgentLoopToolSemanticsResources.enclaveDefaultJson,
        toolCatalogJson: String = AgentLoopToolCatalogJson.fullCatalogFileJson,
    ): ToolEnvelopeField

    fun hasLocalToolContract(
        systemPrompt: String?,
        toolCatalogJson: String = AgentLoopToolCatalogJson.fullCatalogFileJson,
    ): Boolean

    fun buildToolResultMessage(resultJson: String): String
}
