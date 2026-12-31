package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.PromptComposerPort
import com.browntowndev.enclave.application.port.inference.ToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.telemetry.NoopTelemetry
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.decisionTrace
import com.browntowndev.enclave.application.telemetry.emitDecisionTraceSafely
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentUnconfirmedException
import com.browntowndev.enclave.domain.model.cac.EndpointProbeResult
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.model.telemetry.DecisionPinning
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.DocumentPathVerdict
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.ContextWindowPlanner

internal class ChatInferenceToolPlanBuilder(
    private val monotonicToolActivation: MonotonicToolActivationPort,
    private val promptComposer: PromptComposerPort,
    private val clock: Clock,
    private val embeddingEnginePort: EmbeddingEnginePort,
    private val toolSearchEmbeddingCache: ToolSearchEmbeddingCachePort,
    private val telemetry: Telemetry = NoopTelemetry,
) {
    internal suspend fun resolveToolActivationPlan(
        chatId: ChatId,
        searchConfig: SearchConfiguration,
        turnResolution: TurnResolution,
    ): ToolActivationPlan {
        val strategy = resolveStrategy(searchConfig.config)

        val toolingEnabled = true // Memory tools are always available
        val rawIntentActivatedNames = rawIntentActivatedNames(turnResolution.intentDecision)

        // Pinning reads only prior turns: this turn's intent must not pin
        // the route it is itself subject to (ENC-1092). ENC-1342: a verdict
        // computed from an unsettled entitlement state never pins; the
        // resolver awaits a settled state, so this guard holds by
        // construction and fails closed for any other caller.
        val priorActivatedNames = monotonicToolActivation.activatedNames(chatId)

        // ENC-1354: compute the document-path verdict once and trace it;
        // the same value feeds eligible-tool assembly below.
        // ENC-1356: the verdict runs before this turn's intent names are
        // recorded, so a confirmed-down turn that fails here leaves the
        // monotonic activation store unchanged and never pins the chat.
        val cacDocumentPathActive =
            traceTurnVerdict(searchConfig = searchConfig, priorActivatedNames = priorActivatedNames)

        if (searchConfig.entitlementSettled) {
            monotonicToolActivation.recordActivation(chatId, rawIntentActivatedNames)
        }
        val sessionActivatedNames = monotonicToolActivation.activatedNames(chatId)

        val eligibleTools =
            resolveEligibleTools(
                searchConfig = searchConfig,
                turnResolution = turnResolution,
                cacDocumentPathActive = cacDocumentPathActive,
            )

        val staticActiveToolNames =
            resolvePreloadedActiveToolNames(
                eligibleTools = eligibleTools,
                strategy = strategy,
                sessionActivatedNames = emptySet(),
            )
        val activeToolNames =
            resolvePreloadedActiveToolNames(
                eligibleTools = eligibleTools,
                strategy = strategy,
                sessionActivatedNames = sessionActivatedNames,
            )
        val toolCatalog =
            buildToolCatalog(
                eligibleTools = eligibleTools,
                staticActiveToolNames = staticActiveToolNames,
                sessionActivatedNames = sessionActivatedNames,
            )
        val activeTools =
            eligibleTools.filter { tool ->
                tool.name in activeToolNames
            }
        val deferredCatalog = toolCatalog.filter { it.disclosureMode == ToolDisclosureMode.DISCLOSE_ON_DEMAND }
        val toolSearchIndex =
            resolveToolSearchIndex(
                toolingEnabled = toolingEnabled && deferredCatalog.isNotEmpty(),
                toolCatalog = deferredCatalog,
            )
        return ToolActivationPlan(
            strategy = strategy,
            toolingEnabled = toolingEnabled,
            toolCatalog = toolCatalog,
            activeTools = activeTools,
            toolSearchIndex = toolSearchIndex,
        )
    }

    private suspend fun traceTurnVerdict(
        searchConfig: SearchConfiguration,
        priorActivatedNames: Set<String>,
    ): Boolean {
        val verdict =
            resolveCacDocumentPathVerdict(
                cacProbeResult = searchConfig.cacProbeResult,
                isLocalModel = searchConfig.config?.isLocal == true,
                sessionActivatedNames = priorActivatedNames,
                cacAccess = searchConfig.cacAccess,
            )
        if (verdict == CacDocumentPathVerdict.CONFIRMED_DOWN) {
            throw CacEnvironmentUnconfirmedException()
        }
        val cacDocumentPathActive = verdict == CacDocumentPathVerdict.CAC
        val pinning =
            when {
                priorActivatedNames.any { it in ToolDefinition.CODING_TOOL_NAME_SET } -> DecisionPinning.PINNED_CAC
                priorActivatedNames.any { it in ARTIFACT_TOOL_NAMES } -> DecisionPinning.PINNED_DOCGEN
                else -> DecisionPinning.NONE
            }
        telemetry.emitDecisionTraceSafely(
            decisionTrace(
                clock = clock,
                point = DecisionTracePoint.TURN_VERDICT,
                surface = DecisionSurface.CHAT_TURN,
                correlationId = searchConfig.correlationId,
                pinning = pinning,
                verdict =
                    if (cacDocumentPathActive) {
                        DocumentPathVerdict.CAC_DOCUMENT_PATH
                    } else {
                        DocumentPathVerdict.DOCGEN_PATH
                    },
                isLocal = searchConfig.config?.isLocal,
            ),
        )
        return cacDocumentPathActive
    }

    // ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    internal fun buildPreparedChatRequest(
        prompt: String,
        chatId: ChatId,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        modelType: ModelType,
        searchConfig: SearchConfiguration,
        turnResolution: TurnResolution,
        toolPlan: ToolActivationPlan,
    ): PreparedChatInferenceRequest {
        val resolved = turnResolution.resolved
        val config = searchConfig.config
        val composedPrompts =
            composeInferencePrompts(
                toolingEnabled = toolPlan.toolingEnabled,
                configSystemPrompt = config?.systemPrompt,
                toolCatalog = toolPlan.toolCatalog,
                activeTools = toolPlan.activeTools,
                chatId = chatId.value,
                strategy = toolPlan.strategy,
                coreMemories = resolved.coreMemories,
                retrievedMemories = resolved.retrievedMemories,
                retrievedSearchResults = resolved.retrievedSearchResults,
                retrievedXSearchResults = resolved.retrievedXSearchResults,
                isLocal = config?.isLocal == true,
                contextWindow = config?.contextWindow,
            )

        return PreparedChatInferenceRequest(
            prompt =
                prepareChatPrompt(
                    prompt = promptWithTemporalMetadata(prompt),
                    hasImageContext = turnResolution.hasImageContext,
                    imageHandling = turnResolution.imageHandling,
                    fileAttachments = searchConfig.userMessage?.content?.fileAttachments ?: emptyList(),
                ),
            preRetrievalSources = resolved.preRetrievalSources,
            preRetrievalXResultJson = resolved.retrievedXSearchResults,
            options =
                buildGenerationOptions(
                    reasoningBudget = searchConfig.reasoningBudget,
                    modelType = modelType,
                    config = config,
                    composedPrompts = composedPrompts,
                    imageHandling = turnResolution.imageHandling,
                    resolvedImageUris = turnResolution.resolvedImageTarget?.imageUris.orEmpty(),
                    toolingEnabled = toolPlan.toolingEnabled,
                    toolCatalog = toolPlan.toolCatalog,
                    activeTools = toolPlan.activeTools,
                    toolSearchIndex = toolPlan.toolSearchIndex,
                    strategy = toolPlan.strategy,
                    chatId = chatId,
                    userMessageId = userMessageId,
                    assistantMessageId = assistantMessageId,
                ).copy(
                    hasUntrustedContext =
                        hasUntrustedContext(
                            preRetrievalSources = resolved.preRetrievalSources,
                            userMessage = searchConfig.userMessage,
                        ),
                ),
        )
    }

    internal fun promptWithTemporalMetadata(prompt: String): String {
        val formattedTime = formatSentAtTimestamp(clock.currentTimeMillis())
        return "$prompt\n\n[Metadata: Sent at $formattedTime]"
    }

    // ENC-943 (LongParameterList, 12 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    internal fun composeInferencePrompts(
        toolingEnabled: Boolean,
        configSystemPrompt: String?,
        toolCatalog: List<com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry>,
        activeTools: List<ToolDefinition>,
        chatId: String,
        strategy: ToolCallStrategy,
        coreMemories: List<com.browntowndev.enclave.domain.model.memory.Memory>,
        retrievedMemories: List<com.browntowndev.enclave.domain.model.memory.Memory>,
        retrievedSearchResults: String?,
        retrievedXSearchResults: String?,
        isLocal: Boolean,
        contextWindow: Int?,
    ): ComposedInferencePrompts {
        val compactStaticPrompt = ContextWindowPlanner.isSmallContextLocalWindow(isLocal, contextWindow)
        val rawVolatileTurnContext =
            promptComposer.composeVolatileTurnContext(
                retrievedMemories = retrievedMemories,
                retrievedSearchResults = retrievedSearchResults,
                retrievedXSearchResults = retrievedXSearchResults,
            )
        val volatileTurnContext =
            if (compactStaticPrompt) {
                ContextWindowPlanner.compactVolatileTurnContext(rawVolatileTurnContext, contextWindow)
            } else {
                rawVolatileTurnContext
            }
        val systemPrompt =
            if (toolingEnabled) {
                promptComposer.compose(
                    baseSystemPrompt = configSystemPrompt,
                    toolCatalog = toolCatalog,
                    activeTools = activeTools,
                    currentChatId = chatId,
                    strategy = strategy,
                    coreMemories = coreMemories,
                    retrievedMemories = emptyList(),
                    retrievedSearchResults = null,
                    retrievedXSearchResults = null,
                    compactStaticPrompt = compactStaticPrompt,
                )
            } else {
                configSystemPrompt
            }
        return ComposedInferencePrompts(
            systemPrompt = systemPrompt,
            volatileTurnContext = volatileTurnContext,
        )
    }

    private fun resolveEligibleTools(
        searchConfig: SearchConfiguration,
        turnResolution: TurnResolution,
        cacDocumentPathActive: Boolean,
    ): List<ToolDefinition> =
        eligibleTools(
            skillFlags =
                ToolSkillFlags(
                    webSearchConfigured = searchConfig.webSearchConfigured,
                    xSearchConfigured = searchConfig.xSearchConfigured,
                ),
            cacDocumentPathActive = cacDocumentPathActive,
            imageHandling = turnResolution.imageHandling,
            mediaTools =
                MediaToolSelection(
                    imageTool = turnResolution.imageTool,
                    videoTool = turnResolution.videoTool,
                    musicTool = turnResolution.musicTool,
                ),
        )

    internal suspend fun resolveToolSearchIndex(
        toolingEnabled: Boolean,
        toolCatalog: List<com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry>,
    ): com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot? =
        if (!toolingEnabled) {
            null
        } else {
            ToolSearchCatalogBuilder.build(
                catalog = toolCatalog,
                embeddingEngine = embeddingEnginePort,
                embeddingCache = toolSearchEmbeddingCache,
            )
        }
}

/**
 * ENC-1092 switch evaluation with per-chat pinning: once either document
 * family has been intent-activated in this chat, the route stays pinned
 * for the rest of the chat so a document never silently swaps backends
 * mid-creation. A fresh chat evaluates CAC reachability and model locality
 * anew.
 *
 * ENC-1356: the reachability probe is no longer decisive by itself.
 * For a [CacAccess.Live], non-local turn that would take the CAC path, an
 * unconfirmed probe failure fails open: offer the coding tools and let
 * a real tool call surface its own typed failure. Only a
 * confirmed-down verdict (consecutive failures, no recent success)
 * fails the turn, with [CacEnvironmentUnconfirmedException] — never a
 * silent reroute to docgen. Local models and artifact-only pins win
 * first, so a confirmed-down verdict never touches those turns; when
 * both families are pinned the coding pin wins, as before; non-Live access
 * never fails; and NO_ENDPOINT (no resolved endpoint) stays on docgen
 * because there is nothing to fail open to.
 */
internal enum class CacDocumentPathVerdict {
    CAC,
    DOCGEN,
    CONFIRMED_DOWN,
    ;
}

internal fun resolveCacDocumentPathVerdict(
    cacProbeResult: EndpointProbeResult?,
    isLocalModel: Boolean,
    sessionActivatedNames: Set<String>,
    cacAccess: CacAccess = CacAccess.Hidden,
): CacDocumentPathVerdict {
    val cacReachable = cacProbeResult?.isReachable == true
    val cacConfirmedDown = cacAccess == CacAccess.Live && cacProbeResult?.isConfirmedDown == true
    val hasArtifactPin = sessionActivatedNames.any { it in ARTIFACT_TOOL_NAMES }
    val hasCodingPin = sessionActivatedNames.any { it in ToolDefinition.CODING_TOOL_NAME_SET }
    return when {
        isLocalModel -> CacDocumentPathVerdict.DOCGEN
        hasArtifactPin && !hasCodingPin -> CacDocumentPathVerdict.DOCGEN
        cacConfirmedDown -> CacDocumentPathVerdict.CONFIRMED_DOWN
        hasCodingPin -> CacDocumentPathVerdict.CAC
        cacAccess != CacAccess.Live -> if (cacReachable) CacDocumentPathVerdict.CAC else CacDocumentPathVerdict.DOCGEN
        cacProbeResult == EndpointProbeResult.NO_ENDPOINT -> CacDocumentPathVerdict.DOCGEN
        else -> CacDocumentPathVerdict.CAC
    }
}

private val ARTIFACT_TOOL_NAMES: Set<String> =
    setOf(
        ToolDefinition.START_ARTIFACT.name,
        ToolDefinition.APPEND_BLOCKS.name,
        ToolDefinition.SEARCH_CURRENT_ARTIFACT.name,
    )
