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

private fun rustDetectToolCallFormat(raw: String): FfiToolCallFormat? = detectToolCallFormat(raw)

/**
 * Hilt-injected adapter wiring [ToolEnvelopeParserPort] to the UniFFI-exported
 * Rust `tool_parse` pipeline in `agent_core`.
 *
 * Semantics/catalog specs are generated from tool definitions by
 * [ToolSemanticsFfiMapper]/[ToolCatalogFfiMapper] (ENC-701). Envelope shape
 * is one FFI crossing, [detectToolCallFormat] (CHOMP-91): the earliest
 * canonical strong marker commits the shape, and [parse] then calls the
 * existing declared-format parser. Plain text (no marker) falls back to
 * XML_TOOL_CALL and fails loud there. An unknown tool fails as UnknownTool
 * in the committed shape.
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
        internal var detectToolCallFormatDelegate: (String) -> FfiToolCallFormat? = ::rustDetectToolCallFormat

        override fun parse(
            raw: String,
            toolNames: Collection<String>,
        ): ToolEnvelopeBatch =
            runCatching {
                val semantics = ToolSemanticsFfiMapper.semanticsFor(toolNames)
                val specs = ToolCatalogFfiMapper.specsFor(toolNames)
                val format = detectToolCallFormatDelegate(raw) ?: FfiToolCallFormat.XML_TOOL_CALL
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
            val prompt = systemPrompt.orEmpty()
            val format =
                runCatching { detectToolCallFormatDelegate(prompt) }
                    .getOrElse { throw IllegalStateException("Rust tool parser unavailable", it) }
                    ?: return false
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
            return runCatching { hasLocalToolContractDelegate(prompt, format, semantics, specs) }
                .getOrElse { throw IllegalStateException("Rust tool parser unavailable", it) }
        }

        override fun buildToolResultMessage(resultJson: String): String = "<tool_result>$resultJson</tool_result>"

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
