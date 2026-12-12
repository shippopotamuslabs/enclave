package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.inference.ToolEnvelopeBatch
import com.browntowndev.enclave.domain.model.inference.ToolEnvelopeField

/**
 * Pure-domain port exposing the canonical tool-call parser implemented in
 * Rust `agent_core`. The `:core:infrastructure:agent` module provides the UniFFI-backed
 * adapter; tests provide a Fake.
 *
 * Semantics and catalog specs are generated from tool definitions by the
 * infrastructure implementation (ENC-701); callers pass the in-scope tool
 * names, with an empty list meaning the full generated catalog.
 */
interface ToolEnvelopeParserPort {
    fun parse(
        raw: String,
        toolNames: Collection<String> = emptyList(),
    ): ToolEnvelopeBatch

    fun coerceProviderArguments(
        toolName: String,
        argsJson: String,
        toolNames: Collection<String> = emptyList(),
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
        toolNames: Collection<String> = emptyList(),
    ): ToolEnvelopeField

    fun hasLocalToolContract(
        systemPrompt: String?,
        toolNames: Collection<String> = emptyList(),
    ): Boolean

    fun buildToolResultMessage(resultJson: String): String
}
