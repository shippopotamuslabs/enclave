package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.util.ToolEnvelopeParser
import com.browntowndev.enclave.domain.model.inference.AgentToolResult

/**
 * Activates tools referenced by context-management `retrieval_hint` strings so the model can
 * follow spill envelopes and sidecar references without a prior `tool_discovery_tool` call.
 */
object RetrievalHintActivation {
    private val readContextReferenceHint =
        Regex("""^read_context_reference\(".*"\)$""")

    /** Mirrors agent_core default [`tool_spill_threshold_bytes`] for hosted tiers. */
    const val DEFAULT_TOOL_SPILL_THRESHOLD_BYTES: Int = 8_192

    fun toolsFromRetrievalHint(retrievalHint: String): List<String> =
        if (readContextReferenceHint.matches(retrievalHint.trim())) {
            listOf("read_context_reference")
        } else {
            emptyList()
        }

    fun toolsFromToolResults(
        results: List<AgentToolResult>,
        spillThresholdBytes: Int = DEFAULT_TOOL_SPILL_THRESHOLD_BYTES,
    ): List<String> =
        results
            .flatMap { result ->
                toolsFromSpilledEnvelope(result.resultJson) +
                    if (result.resultJson.length > spillThresholdBytes) {
                        listOf("read_context_reference")
                    } else {
                        emptyList()
                    }
            }.distinct()

    private fun toolsFromSpilledEnvelope(resultJson: String): List<String> =
        ToolEnvelopeParser
            .retrievalHintFromSpilledEnvelope(resultJson)
            ?.let(::toolsFromRetrievalHint)
            .orEmpty()
}
