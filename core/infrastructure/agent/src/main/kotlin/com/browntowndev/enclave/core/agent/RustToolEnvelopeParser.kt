package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.application.port.inference.ToolEnvelopeParserPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.ToolEnvelopeBatch
import com.browntowndev.enclave.domain.model.inference.ToolEnvelopeFailure
import com.browntowndev.enclave.domain.model.inference.ToolEnvelopeFailureReason
import com.browntowndev.enclave.domain.model.inference.ToolEnvelopeField
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

private fun rustParseToolCalls(
    raw: String,
    toolCallFormat: FfiToolCallFormat,
    toolSemantics: FfiToolSemantics?,
    toolSpecs: List<FfiToolSpec>,
): FfiToolParseBatch = parseToolCalls(raw, toolCallFormat, toolSemantics, toolSpecs)

private fun rustCoerceProviderArguments(
    toolName: String,
    argsJson: String,
    toolSemantics: FfiToolSemantics?,
    toolSpecs: List<FfiToolSpec>,
): FfiToolParseField = coerceProviderArguments(toolName, argsJson, toolSemantics, toolSpecs)

private fun rustHasLocalToolContract(
    systemPrompt: String,
    toolCallFormat: FfiToolCallFormat,
    toolSemantics: FfiToolSemantics?,
    toolSpecs: List<FfiToolSpec>,
): Boolean = hasLocalToolContract(systemPrompt, toolCallFormat, toolSemantics, toolSpecs)

/**
 * Hilt-injected adapter wiring [ToolEnvelopeParserPort] to the UniFFI-exported
 * Rust `tool_parse` pipeline in `agent_core`.
 *
 * Semantics/catalog specs are generated from tool definitions by
 * [ToolSemanticsFfiMapper]/[ToolCatalogFfiMapper] (ENC-701). The Rust parser
 * mines exactly one declared envelope format per call (ENC-300), so `parse`
 * detects which of Enclave's known shapes the raw text carries (via the Rust
 * contract detector) and declares that shape; undetected text falls back to
 * the primary XML tool-call shape and fails loud there.
 */
@Singleton
class RustToolEnvelopeParser
    @Inject
    constructor(
        private val loggingPort: LoggingPort,
    ) : ToolEnvelopeParserPort {
        internal var parseToolCallsDelegate: (
            String,
            FfiToolCallFormat,
            FfiToolSemantics?,
            List<FfiToolSpec>,
        ) -> FfiToolParseBatch = ::rustParseToolCalls
        internal var coerceProviderArgumentsDelegate: (
            String,
            String,
            FfiToolSemantics?,
            List<FfiToolSpec>,
        ) -> FfiToolParseField = ::rustCoerceProviderArguments
        internal var hasLocalToolContractDelegate: (
            String,
            FfiToolCallFormat,
            FfiToolSemantics?,
            List<FfiToolSpec>,
        ) -> Boolean = ::rustHasLocalToolContract

        override fun parse(
            raw: String,
            toolNames: Collection<String>,
        ): ToolEnvelopeBatch =
            runCatching {
                val semantics = ToolSemanticsFfiMapper.semanticsFor(toolNames)
                val specs = ToolCatalogFfiMapper.specsFor(toolNames)
                val format = detectFormat(raw, semantics, specs) ?: FfiToolCallFormat.XML_TOOL_CALL
                parseToolCallsDelegate(raw, format, semantics, specs).toDomain()
            }
                .onSuccess { batch ->
                    if (batch.failures.isNotEmpty()) {
                        batch.failures.forEach { failure ->
                            loggingPort.warning(
                                "RustToolEnvelopeParser",
                                "Tool call envelope parsing failure: reason=${failure.reason} original=${failure.original}",
                            )
                        }
                    }
                }.getOrElse { error ->
                    loggingPort.error("RustToolEnvelopeParser", "Failed to parse tool calls. raw=$raw", error)
                    throw IllegalStateException("Rust tool parser unavailable", error)
                }

        override fun coerceProviderArguments(
            toolName: String,
            argsJson: String,
            toolNames: Collection<String>,
        ): ToolEnvelopeField =
            runCatching {
                coerceProviderArgumentsDelegate(
                    toolName,
                    argsJson,
                    ToolSemanticsFfiMapper.semanticsFor(toolNames),
                    ToolCatalogFfiMapper.specsFor(toolNames),
                ).toDomain()
            }.getOrElse { error ->
                loggingPort.error(
                    "RustToolEnvelopeParser",
                    "Failed to coerce provider arguments toolName=$toolName argsJson=$argsJson",
                    error,
                )
                throw IllegalStateException("Rust tool parser unavailable", error)
            }

        override fun coerceProviderArguments(
            toolName: String,
            arguments: Map<String, *>,
            toolNames: Collection<String>,
        ): ToolEnvelopeField =
            coerceProviderArguments(
                toolName,
                buildJsonObjectFromMap(arguments).toString(),
                toolNames,
            )

        override fun hasLocalToolContract(
            systemPrompt: String?,
            toolNames: Collection<String>,
        ): Boolean {
            val semantics =
                try {
                    ToolSemanticsFfiMapper.semanticsFor(toolNames)
                } catch (e: IllegalArgumentException) {
                    throw IllegalStateException("Rust tool parser unavailable", e)
                }
            val specs =
                try {
                    ToolCatalogFfiMapper.specsFor(toolNames)
                } catch (e: IllegalArgumentException) {
                    throw IllegalStateException("Rust tool parser unavailable", e)
                }
            var firstFailure: Throwable? = null
            KNOWN_FORMATS.forEach { format ->
                val result =
                    runCatching {
                        hasLocalToolContractDelegate(systemPrompt.orEmpty(), format, semantics, specs)
                    }
                if (result.getOrNull() == true) return true
                result.exceptionOrNull()?.let { firstFailure = firstFailure ?: it }
            }
            if (firstFailure != null) {
                throw IllegalStateException("Rust tool parser unavailable", firstFailure)
            }
            return false
        }

        override fun buildToolResultMessage(resultJson: String): String = "<tool_result>$resultJson</tool_result>"

        private fun detectFormat(
            raw: String,
            semantics: FfiToolSemantics,
            specs: List<FfiToolSpec>,
        ): FfiToolCallFormat? =
            sniffFormat(raw)
                ?: KNOWN_FORMATS.firstOrNull { format ->
                    runCatching { hasLocalToolContractDelegate(raw, format, semantics, specs) }.getOrNull() == true
                }

        /**
         * Host-side shape declaration (ENC-300): the Rust parser mines exactly
         * the declared shape, so Enclave declares by inspecting the known
         * markers first. Catalog-aware contract detection alone misses
         * envelopes naming unknown tools, which must still parse (and fail)
         * in their own shape.
         */
        private fun sniffFormat(raw: String): FfiToolCallFormat? =
            when {
                raw.contains("DSML", ignoreCase = true) -> FfiToolCallFormat.DSML
                raw.contains("[TOOL_CALLS]") -> FfiToolCallFormat.BRACKET_ARRAY
                raw.contains("<![CDATA[") -> FfiToolCallFormat.CDATA
                raw.contains("<tool_call") -> FfiToolCallFormat.XML_TOOL_CALL
                CALL_BRACE_MARKER.containsMatchIn(raw) -> FfiToolCallFormat.CALL_BRACE
                raw.trimStart().startsWith("{") && raw.contains("\"name\"") -> FfiToolCallFormat.RAW_JSON
                else -> null
            }

        private fun FfiToolParseBatch.toDomain(): ToolEnvelopeBatch =
            ToolEnvelopeBatch(
                successes = successes.map { it.toDomain() },
                failures = failures.map { it.toDomain() },
                visiblePrefix = visiblePrefix,
                visibleSuffix = visibleSuffix,
            )

        private fun FfiToolParseField.toDomain(): ToolEnvelopeField =
            ToolEnvelopeField(
                toolName = toolName,
                argumentsJson = argumentsJson,
                repaired = repaired,
                repairs = repairs,
            )

        private fun FfiToolParseFailure.toDomain(): ToolEnvelopeFailure =
            ToolEnvelopeFailure(
                reason = reason.toDomain(),
                original = original,
                formatHint = formatHint,
            )

        private fun FfiToolParseFailureReason.toDomain(): ToolEnvelopeFailureReason =
            when (this) {
                FfiToolParseFailureReason.MalformedEnvelope ->
                    ToolEnvelopeFailureReason.MalformedEnvelope
                is FfiToolParseFailureReason.InvalidJson ->
                    ToolEnvelopeFailureReason.InvalidJson(detail = detail)
                is FfiToolParseFailureReason.UnknownTool ->
                    ToolEnvelopeFailureReason.UnknownTool(name = name)
                is FfiToolParseFailureReason.UnknownParameter ->
                    ToolEnvelopeFailureReason.UnknownParameter(tool = tool, param = param)
                is FfiToolParseFailureReason.DuplicateParameter ->
                    ToolEnvelopeFailureReason.DuplicateParameter(tool = tool, param = param)
                is FfiToolParseFailureReason.MissingRequiredParameter ->
                    ToolEnvelopeFailureReason.MissingRequiredParameter(tool = tool, param = param)
                is FfiToolParseFailureReason.SchemaCoercionFailed ->
                    ToolEnvelopeFailureReason.SchemaCoercionFailed(tool = tool, param = param, expected = expected)
            }

        companion object {
            // Mirrors agent_core's call-brace marker (`\bcall\s*:\s*[a-zA-Z_]\w*\s*\{`).
            private val CALL_BRACE_MARKER = Regex("""\bcall\s*:\s*[a-zA-Z_]\w*\s*\{""", RegexOption.IGNORE_CASE)

            private val KNOWN_FORMATS =
                listOf(
                    FfiToolCallFormat.XML_TOOL_CALL,
                    FfiToolCallFormat.DSML,
                    FfiToolCallFormat.BRACKET_ARRAY,
                    FfiToolCallFormat.CALL_BRACE,
                    FfiToolCallFormat.CDATA,
                    FfiToolCallFormat.RAW_JSON,
                )
        }
    }

// Map-to-wire-JSON conversion for provider arguments, moved verbatim from
// the application facade in ENC-695: null -> JsonNull, Boolean/Number/String
// primitives, nested Map/List recursion, anything else via toString, keys in
// map iteration order.
private fun buildJsonObjectFromMap(map: Map<String, *>): JsonObject =
    buildJsonObject {
        map.forEach { (key, value) ->
            put(key, toJsonElement(value))
        }
    }

private fun toJsonElement(value: Any?): JsonElement =
    when (value) {
        null -> JsonNull
        is Boolean -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is String -> JsonPrimitive(value)
        is Map<*, *> ->
            @Suppress("UNCHECKED_CAST")
            (buildJsonObjectFromMap(value as Map<String, *>))
        is List<*> ->
            buildJsonArray {
                value.forEach { add(toJsonElement(it)) }
            }
        else -> JsonPrimitive(value.toString())
    }
