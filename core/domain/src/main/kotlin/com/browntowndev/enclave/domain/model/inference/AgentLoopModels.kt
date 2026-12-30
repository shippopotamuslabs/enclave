package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry

/**
 * Configuration for a Rust-backed agent session (maps to `FfiAgentConfig` + capabilities + IO).
 */
data class AgentLoopConfig(
    val agent: AgentLoopAgentConfig = AgentLoopAgentConfig(),
    val capabilities: AgentLoopSessionCapabilities = AgentLoopSessionCapabilities(),
    val io: AgentLoopSessionIoParams,
)

enum class AgentLoopToolCallFormat {
    STRUCTURED,
    DSML,
    CDATA,
    BRACKET_ARRAY,
    XML_TOOL_CALL,
    RAW_JSON,
    CALL_BRACE,
}

data class AgentLoopAgentConfig(
    val maxTurns: UInt = 20u,
    val thresholdRatio: Float = 0.80f,
    val microKeepRecent: UInt = 4u,
    val toolRetryLimit: UInt = 3u,
    val modelApiRetryLimit: UInt = 3u,
    val modelApiRetryBaseDelayMs: ULong = 1_000uL,
    val toolResultBudgetCloudBytes: ULong = 16384uL,
    val toolResultBudgetRelaxedBytes: ULong = 131072uL,
    val toolResultTruncationPressureRatio: Float = 0.85f,
    val midTurnThresholdRatio: Float = 0.93f,
    val postToolResultThresholdRatio: Float = 0.92f,
    val manualCompactThresholdRatio: Float = 0.80f,
    val allowFifoOnPreflight: Boolean = true,
    val allowFifoOnMidTurn: Boolean = false,
    val allowFifoOnPostToolResult: Boolean = false,
    val requireSnapshotBeforeFifo: Boolean = true,
    val enableContextStore: Boolean = true,
    val enableStateLedger: Boolean = true,
    val enableToolSchemaDeferral: Boolean = true,
    val enableFileCondensation: Boolean = true,
    val enableManualCompact: Boolean = true,
    val toolSpillThresholdBytes: ULong = 8192uL,
    val terminalSpillThresholdBytes: ULong = 8192uL,
    val historySnapshotThresholdTokens: UInt = 1024u,
    val fileOutlineThresholdTokens: UInt = 2048u,
    val promptCacheAnchorThresholdTokens: UInt = 0u,
    val outputReserveRatio: Float = 0.05f,
    val outputReserveFloorTokens: UInt = 4096u,
    val outputReserveMaxTokens: UInt = 16384u,
    val preflightTokenThreshold: UInt? = null,
    val midTurnTokenThreshold: UInt? = null,
    val postToolResultTokenThreshold: UInt? = null,
    val messageThreshold: UInt? = null,
    val retentionWindowTokens: UInt = 0u,
    val maxModelRequestsPerTurn: UInt = 1u,
    val enableLoopHooks: Boolean = false,
    val enablePendingWorkGuard: Boolean = false,
    val longLoop: AgentLoopLongLoopPolicy = AgentLoopLongLoopPolicy(),
    /**
     * Host-declared tool-call envelope shape (ENC-300 in agent_core).
     * Default [AgentLoopToolCallFormat.XML_TOOL_CALL]: the local llama text
     * path submits raw assistant text and relies on the engine mining
     * tool_call envelopes; SDK-native providers submit structured calls
     * and are unaffected (no markers, nothing mined).
     */
    val toolCallFormat: AgentLoopToolCallFormat = AgentLoopToolCallFormat.XML_TOOL_CALL,
)

data class AgentLoopToolSemanticsConfig(
    val discovery: AgentLoopToolDiscoverySemantics?,
    val artifact: AgentLoopArtifactToolSemantics?,
    val greedyExtensionTools: List<AgentLoopToolGreedyExtensionSemantics>,
    val compaction: AgentLoopCompactionSemantics? = null,
) {
    companion object {
        fun agnostic(): AgentLoopToolSemanticsConfig =
            AgentLoopToolSemanticsConfig(
                discovery = null,
                artifact = null,
                greedyExtensionTools = emptyList(),
                compaction = null,
            )

        fun enclaveDefault(): AgentLoopToolSemanticsConfig {
            val idField = "artifactId"
            val appendBlocksField = "blocks"
            val completionField = "isComplete"
            val discoveryRequestField = "capability"
            requireDefaultSchemaFields(discoveryRequestField = discoveryRequestField)
            return AgentLoopToolSemanticsConfig(
                discovery = defaultDiscoverySemantics(discoveryRequestField = discoveryRequestField),
                artifact =
                    defaultArtifactSemantics(
                        idField = idField,
                        appendBlocksField = appendBlocksField,
                        completionField = completionField,
                    ),
                greedyExtensionTools =
                    ToolDefinition.ALL_TOOLS.mapNotNull { def ->
                        def.greedyExtensionTurns?.let { turns ->
                            AgentLoopToolGreedyExtensionSemantics(
                                toolName = def.name,
                                extraTurns = turns,
                            )
                        }
                    },
                compaction =
                    defaultCompactionSemantics(
                        idField = idField,
                        appendBlocksField = appendBlocksField,
                    ),
            )
        }

        private fun requireDefaultSchemaFields(discoveryRequestField: String) {
            // Literal AppendBlocksParams/SearchToolsParams field names, verified
            // against the generated schemas so a rename fails here naming the
            // tool+field instead of silently rebinding semantics by position.
            val appendProps = ToolDefinition.APPEND_BLOCKS.schema.properties.keys
            listOf("artifactId", "blocks", "isComplete").forEach { field ->
                require(field in appendProps) {
                    "Tool '${ToolDefinition.APPEND_BLOCKS.name}' artifact field '$field' " +
                        "is not a schema property (properties: ${appendProps.joinToString()})"
                }
            }
            require(discoveryRequestField in ToolDefinition.SEARCH_TOOLS.schema.properties) {
                "Tool '${ToolDefinition.SEARCH_TOOLS.name}' discovery request field " +
                    "'$discoveryRequestField' is not a schema property"
            }
        }

        private fun defaultDiscoverySemantics(discoveryRequestField: String): AgentLoopToolDiscoverySemantics =
            AgentLoopToolDiscoverySemantics(
                toolName = ToolDefinition.SEARCH_TOOLS.name,
                requestFieldName = discoveryRequestField,
                gateExemptions =
                    listOf(
                        AgentLoopDiscoveryGateExemption(
                            toolName = ToolDefinition.SEARCH_TOOLS.name,
                            activates = false,
                            reason = "Discovery entry point: callable without activation so it can activate tools",
                        ),
                        AgentLoopDiscoveryGateExemption(
                            toolName = ToolDefinition.READ_CONTEXT_REFERENCE.name,
                            activates = true,
                            reason = "Companion callable with discovery: context retrieval before tool activation",
                        ),
                    ),
            )

        private fun defaultArtifactSemantics(
            idField: String,
            appendBlocksField: String,
            completionField: String,
        ): AgentLoopArtifactToolSemantics =
            AgentLoopArtifactToolSemantics(
                startToolName = ToolDefinition.START_ARTIFACT.name,
                appendToolName = ToolDefinition.APPEND_BLOCKS.name,
                idField = idField,
                appendBlocksField = appendBlocksField,
                completionField = completionField,
                statusField = "status",
                successStatusValue = "success",
                syntheticCallIdPrefix = "auto-finalize-",
                emptyAppendPayload = ToolDefaultValue.EmptyList,
            )

        private fun defaultCompactionSemantics(
            idField: String,
            appendBlocksField: String,
        ): AgentLoopCompactionSemantics =
            AgentLoopCompactionSemantics(
                artifactSquash =
                    AgentLoopArtifactSquashSemantics(
                        appendToolName = ToolDefinition.APPEND_BLOCKS.name,
                        idField = idField,
                        blocksField = appendBlocksField,
                        totalBlocksResultField = "totalBlocks",
                        statusField = "status",
                        successStatusValue = "success",
                        summaryTemplate =
                            "Artifact generation in progress. {total} blocks written so far. " +
                                "Last block: `{snippet}`. Continue appending.",
                        continuationInstruction = "Continue appending.",
                        snippetMaxChars = 200u,
                    ),
            )
    }
}

data class AgentLoopDiscoveryGateExemption(
    val toolName: String,
    val activates: Boolean,
    val reason: String,
)

data class AgentLoopToolDiscoverySemantics(
    val toolName: String,
    val requestFieldName: String,
    val gateExemptions: List<AgentLoopDiscoveryGateExemption> = emptyList(),
)

data class AgentLoopArtifactToolSemantics(
    val startToolName: String,
    val appendToolName: String,
    val idField: String,
    val appendBlocksField: String,
    val completionField: String,
    val statusField: String,
    val successStatusValue: String,
    val syntheticCallIdPrefix: String,
    val emptyAppendPayload: ToolDefaultValue,
)

data class AgentLoopCompactionSemantics(
    val artifactSquash: AgentLoopArtifactSquashSemantics? = null,
)

data class AgentLoopArtifactSquashSemantics(
    val appendToolName: String,
    val idField: String,
    val blocksField: String,
    val totalBlocksResultField: String,
    val statusField: String,
    val successStatusValue: String,
    val summaryTemplate: String,
    val continuationInstruction: String,
    val snippetMaxChars: UInt,
)

data class AgentLoopToolGreedyExtensionSemantics(
    val toolName: String,
    val extraTurns: UInt,
)

data class AgentLoopLongLoopPolicy(
    val maxToolTurns: UInt = 40u,
    val sidecarByteBudgetPerCall: ULong = 8192uL,
    val sidecarTotalByteBudget: ULong = 16384uL,
    val summarizeAfterToolTurns: UInt = 0u,
    val compactEveryNToolTurns: UInt = 0u,
)

data class AgentLoopSessionCapabilities(
    val summarizationAllowed: Boolean = true,
    val kvFixed: Boolean = false,
    val toolResultBudgetTokens: UInt? = null,
    val contextPolicyTier: AgentLoopContextPolicyTier = AgentLoopContextPolicyTier.HOSTED_MUTABLE,
    val toolSchemaDeferralSupported: Boolean = false,
    val fileBackedContextSupported: Boolean = false,
    val promptCacheSupported: Boolean = false,
    val historyRewriteSupported: Boolean = true,
    val lifecycleHooksSupported: Boolean = false,
)

enum class AgentLoopContextPolicyTier {
    HOSTED_MUTABLE,
    HOSTED_PROXY,
    LOCAL_MUTABLE,
    FIXED_KV,
    HIGH_CONTEXT,
    SMALL_CONTEXT,
}

data class AgentLoopToolSchemaEntry(
    val name: String,
    val description: String? = null,
    val reproducible: Boolean? = null,
    val deferrable: Boolean? = null,
    val maxResultBytes: ULong? = null,
)

/**
 * Session IO inputs in plain domain form (ENC-701/ENC-297):
 * [toolSchemas] are the initially active tools (engine-consumed fields
 * only; full parameter schemas stay host-side in definitions),
 * [toolCatalogNames] scopes catalog/semantics generation in the
 * infrastructure boundary mapper (empty = no catalog tools).
 */
data class AgentLoopSessionIoParams(
    val provider: String,
    val contextWindowTokens: UInt,
    val toolSchemas: List<AgentLoopToolSchemaEntry> = emptyList(),
    val systemPrompt: String,
    val toolCatalogNames: List<String> = emptyList(),
)

data class AgentLoopSessionContext(
    val chatId: String? = null,
    val userMessageId: String? = null,
    val assistantMessageId: String? = null,
    val historySnapshotIds: List<String> = emptyList(),
    val pendingWork: List<String> = emptyList(),
    val forceFinishBlocked: Boolean = false,
    val includedFiles: List<AgentIncludedFile> = emptyList(),
)

data class AgentLoopMessage(
    val id: String,
    val role: Role,
    val content: String,
    val metadataJson: String = "null",
)

data class AgentContextReference(
    val id: String,
    val kind: String,
    val title: String,
    val byteLen: ULong,
    val tokenEstimate: UInt,
    val preview: String,
    val retrievalHint: String,
)

/** Token usage and provider-reported cost captured from an upstream response (ENC-1321). */
data class AgentModelTurnUsage(
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val cacheReadInputTokens: Int? = null,
    val reportedCostUsd: java.math.BigDecimal? = null,
)

data class AgentModelTurnResult(
    val assistantText: String?,
    val toolCalls: List<AgentRawToolCall>,
    val finishReason: AgentFinishReason,
    val providerReasoningContent: String? = null,
    val telemetry: com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry? = null,
    /**
     * Resolved model slug reported by the upstream response (e.g. OpenRouter
     * SSE `model` field after routing/fallback substitution). Null when the
     * provider did not report one or the attempt failed before a chunk arrived.
     */
    val resolvedModelId: String? = null,
    /** Usage and provider-reported cost parsed from the upstream response (ENC-1321). */
    val usage: AgentModelTurnUsage? = null,
    /**
     * Messages this provider folded into the session mid-turn itself (ENC-1236:
     * the llama steer fold — partial assistant slice, then the steer envelope
     * as a user message), in order, between the session prefix and the final
     * assistant reply. The committed provider transcript inserts them there.
     * Empty for providers whose engine folds steers into the session messages
     * (cloud), which must not also report them here.
     */
    val midTurnMessages: List<AgentLoopMessage> = emptyList(),
    /**
     * Producer-stated folded partial (ENC-1210 F3): when a provider folded a
     * partial assistant slice mid-turn, [assistantText] is the concatenation
     * partial+remainder and this field names that exact partial prefix. The
     * committed transcript subtracts precisely this prefix for its final
     * assistant message (the partial already sits in its own slot via
     * [midTurnMessages]). Null when nothing was folded.
     */
    val foldedPartialText: String? = null,
)

data class AgentRawToolCall(
    val id: String?,
    val name: String,
    val argumentsJson: String,
)

sealed class AgentFinishReason {
    data object ToolUse : AgentFinishReason()

    data object Stop : AgentFinishReason()

    data object MaxTokens : AgentFinishReason()

    data class Other(
        val reason: String,
    ) : AgentFinishReason()
}

data class AgentToolCall(
    val callId: String,
    val name: String,
    val argumentsJson: String,
)

data class AgentToolResult(
    val callId: String,
    val resultJson: String,
    val truncated: Boolean,
    val softFailure: Boolean,
    val activatedToolNames: List<String> = emptyList(),
    /** Wall-clock execution time measured per call in the tool dispatch; null when unmeasured. */
    val durationMs: Long? = null,
)

data class AgentSummaryRequest(
    val messagesToSummarize: List<AgentLoopMessage>,
    val instruction: String,
    val lastMessageId: String,
    val trigger: AgentLoopCompactionTrigger = AgentLoopCompactionTrigger.PREFLIGHT,
    val focusInstruction: String? = null,
    val historyRef: String? = null,
    val stateLedger: AgentLoopStateLedger? = null,
)

enum class AgentLoopCompactionTrigger {
    PREFLIGHT,
    MID_TURN,
    POST_TOOL_RESULT,
    MANUAL,
}

data class AgentArtifactStateAnchor(
    val artifactId: String,
    val observedTotalBlocks: UInt? = null,
    val lastBlockPreview: String,
    val continuationInstruction: String,
)

data class AgentLoopStateLedger(
    val objective: String? = null,
    val constraints: List<String> = emptyList(),
    val decisions: List<String> = emptyList(),
    val openQuestions: List<String> = emptyList(),
    val touchedFiles: List<String> = emptyList(),
    val toolDecisions: List<String> = emptyList(),
    val artifactStates: List<AgentArtifactStateAnchor> = emptyList(),
    val summaryRefs: List<String> = emptyList(),
    val historyRefs: List<String> = emptyList(),
    val retired: List<String> = emptyList(),
    val retirementArtifacts: List<String> = emptyList(),
)

data class AgentSummaryResult(
    val summaryText: String,
    val lastMessageId: String,
)

/**
 * Non-token lifecycle signal emitted from inside one model turn (ENC-1239).
 * Drivers deliver these through the same channel as the token callbacks, so
 * a buffered collector observes each signal after the tokens that preceded
 * it — an answer-stream boundary split a stopped slice must not overtake
 * that slice's tokens.
 */
sealed interface AgentModelTurnLifecycleEvent {
    data class EngineLoading(
        val modelType: ModelType,
    ) : AgentModelTurnLifecycleEvent

    data class Processing(
        val modelType: ModelType,
    ) : AgentModelTurnLifecycleEvent

    data class AnswerStreamBoundary(
        val modelType: ModelType,
    ) : AgentModelTurnLifecycleEvent

    data class TelemetryCaptured(
        val telemetry: TurnTelemetry,
        val modelType: ModelType,
    ) : AgentModelTurnLifecycleEvent
}

/**
 * Host-side hooks for model, tool, and optional summary tiers.
 * Implementations must not block the Android main thread.
 */
interface AgentLoopHostCallbacks {
    /**
     * Complete one model turn, streaming tokens through [onTextToken] and
     * [onThinkingToken].
     *
     * ENC-1239 hazard: [onLifecycleEvent] defaults to a no-op for
     * compatibility with direct/unit-test callers. Omitting it silently
     * drops mid-turn lifecycle signals — notably AnswerStreamBoundary and
     * host TelemetryCaptured. Production drivers must wire it onto the same
     * channel as the token callbacks, in emission order.
     */
    // ENC-943 (LongParameterList, 9 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    suspend fun completeModelTurn(
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        activeToolNames: List<String> = emptyList(),
        allowToolCall: Boolean,
        contextReferenceIds: List<String> = emptyList(),
        cacheHints: List<String> = emptyList(),
        transcriptRevision: Long = 0L,
        onTextToken: suspend (String) -> Unit = {},
        onThinkingToken: suspend (String) -> Unit = {},
        // ENC-1239: emit through the same channel as the token callbacks above.
        onLifecycleEvent: suspend (AgentModelTurnLifecycleEvent) -> Unit = {},
    ): AgentModelTurnResult

    suspend fun executeTools(calls: List<AgentToolCall>): List<AgentToolResult>

    // Invoked after each tool result for UI side effects (web search sources, artifacts, media).
    suspend fun onToolResult(
        toolName: String,
        argumentsJson: String,
        resultJson: String,
    ) {}

    suspend fun summarize(request: AgentSummaryRequest): AgentSummaryResult {
        error("Summarization requested but host did not implement summarize()")
    }

    /** Pending steer for the live cloud turn, or null when this host does not steer. */
    suspend fun pendingCloudSteer(): CloudSteerSubmit? = null

    /** The engine folded [steerId] into the model request the host is about to send. */
    suspend fun onCloudSteerFolded(steerId: String) {}

    /**
     * The folded steer [steerId] never reached the model: its provider call was cancelled or failed before success.
     * Return it to pending so a retry can fold it again or turn-end degrade saves it plain (ENC-1232).
     */
    suspend fun onCloudSteerFoldFailed(steerId: String) {}
}

/** Verbatim steer text the cloud loop submits to the live engine. */
data class CloudSteerSubmit(
    val id: String,
    val verbatim: String,
)

/**
 * Maps [ChatMessage] to engine messages with stable synthetic ids.
 */
fun List<ChatMessage>.toAgentLoopMessages(): List<AgentLoopMessage> =
    mapIndexed { index, message ->
        AgentLoopMessage(
            id = "chat-$index",
            role = message.role,
            content = message.content,
            metadataJson = message.metadataJson,
        )
    }
