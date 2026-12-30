package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.cac.CacEffectiveEndpointPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.SearchIntentClassifierPort
import com.browntowndev.enclave.application.port.repository.AllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.telemetry.DecisionTraceLevel
import com.browntowndev.enclave.application.telemetry.NoopTelemetry
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.emitDecisionTrace
import com.browntowndev.enclave.application.util.ToolIntentActivationPolicy
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.EndpointProbeResult
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.DecisionConfigId
import com.browntowndev.enclave.domain.model.telemetry.DecisionFailureReason
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.EntitlementStateKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryModelId
import com.browntowndev.enclave.domain.model.telemetry.toTraceKind
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

// Mirrors FirebaseEntitlementPort CHECK_TIMEOUT_MS in :core:infrastructure:data
// (internal there, so this module keeps its own bound with the same value).
private const val ENTITLEMENT_SETTLE_TIMEOUT_MS = 10_000L

// ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class ChatInferenceSearchResolver(
    private val turnContextDependencies: TurnContextDependencies,
    private val settingsRepository: SettingsPort,
    private val entitlementPort: EntitlementPort,
    private val cacEffectiveEndpointPort: CacEffectiveEndpointPort,
    private val allowedExtractUrlStore: AllowedExtractUrlStorePort,
    private val searchIntentClassifier: SearchIntentClassifierPort,
    private val embeddingEnginePort: EmbeddingEnginePort,
    private val turnContextContributors: List<TurnContextContributor>,
    private val clock: Clock,
    private val telemetry: Telemetry = NoopTelemetry,
) {
    // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    internal suspend fun resolveSearchConfiguration(
        prompt: String,
        chatId: ChatId,
        userMessageId: MessageId,
        modelType: ModelType,
        explicitConfiguration: ActiveModelConfiguration?,
        historyMessages: List<Message>?,
    ): SearchConfiguration {
        val correlationId = CorrelationId(UUID.randomUUID().toString())
        val settings = settingsRepository.settingsFlow.first()
        val config = explicitConfiguration ?: turnContextDependencies.activeModelProvider.getActiveConfiguration(modelType)
        allowedExtractUrlStore.registerUrlsFromText(chatId, prompt)
        // ENC-1156: a Provided assignment for this slot also configures
        // search when the user toggle is on — the tool executors route
        // to the Provided proxy when no BYOK key is present and fall
        // back to the existing direct path signed-out (executor gates
        // on the ID token), so eligibility widens here but execution
        // routing stays in the executors.
        val providedAssignment =
            turnContextDependencies.defaultModelRepository.getDefault(modelType)?.source == ModelSource.PROVIDED
        val webSearchConfigured =
            settings.isWebSearchSkillConfigured || (settings.searchEnabled && providedAssignment)
        val xSearchConfigured =
            settings.isXSearchSkillConfigured || (settings.xSearchEnabled && providedAssignment)
        // ENC-1342: never decide a document route from a transient Checking
        // read. Suspend until the entitlement machine settles (bounded), then
        // compute cacAccess/cacReachable once. A timeout treats the state as
        // Checking: Hidden access, docgen this turn, and nothing pins.
        val settledEntitlementState = awaitSettledEntitlementState(correlationId)
        val settledState = settledEntitlementState ?: EntitlementState.Checking
        val cacAccess = settledState.toCacAccess()
        // ENC-1092 availability switch input: "configured and reachable" is
        // an entitled user whose daemon gateway answers a probe at turn
        // start. The local-model half of the switch is applied when tools
        // are assembled (eligibleTools), where the active config is known.
        // ENC-1354: probeEndpoint keeps the live/cached distinction for
        // tracing; reachability semantics are unchanged.
        val probeResult = cacEffectiveEndpointPort.probeEndpoint()
        val cacReachable = cacAccess == CacAccess.Live && probeResult.isReachable
        emitTurnInputsTrace(
            correlationId = correlationId,
            settledState = settledState,
            settled = settledEntitlementState != null,
            cacAccess = cacAccess,
            probeResult = probeResult,
            config = config,
        )
        // Turn-local history snapshot (ENC-641): the executor loads the conversation
        // once and shares it with URL registration, image resolution, and
        // rehydration. Standalone callers load here only when web-search URL
        // registration actually needs history (WEB_EXTRACT is unavailable
        // otherwise); on any other path they fall back to the repository reads.
        val turnHistory =
            resolveTurnHistory(
                historyMessages = historyMessages,
                webSearchConfigured = webSearchConfigured,
                chatId = chatId,
            )
        registerHistoryUrls(
            chatId = chatId,
            turnHistory = turnHistory,
        )
        // Turn snapshot first for the current message; standalone callers
        // keep the repository read exactly as before.
        val userMessage =
            resolveUserMessage(
                historyMessages = historyMessages,
                userMessageId = userMessageId,
            )
        val reasoningBudget = resolveLocalReasoningBudget(config)
        return SearchConfiguration(
            settings = settings,
            config = config,
            webSearchConfigured = webSearchConfigured,
            xSearchConfigured = xSearchConfigured,
            cacAccess = cacAccess,
            cacReachable = cacReachable,
            userMessage = userMessage,
            reasoningBudget = reasoningBudget,
            entitlementSettled = settledEntitlementState != null,
            correlationId = correlationId,
            settledStateKind = settledState.toTraceKind(),
            probeResult = probeResult,
        )
    }

    private suspend fun emitTurnInputsTrace(
        correlationId: CorrelationId,
        settledState: EntitlementState,
        settled: Boolean,
        cacAccess: CacAccess,
        probeResult: EndpointProbeResult,
        config: ActiveModelConfiguration?,
    ) {
        telemetry.emitDecisionTrace(
            event =
                DecisionTraceOutcome(
                    eventId = TelemetryEventId(UUID.randomUUID().toString()),
                    timestampMs = clock.currentTimeMillis(),
                    point = DecisionTracePoint.TURN_INPUTS,
                    surface = DecisionSurface.CHAT_TURN,
                    correlationId = correlationId,
                    entitlementStateKind = settledState.toTraceKind(),
                    cacAccess = cacAccess,
                    probeResult = probeResult,
                    configId = config?.id?.value?.let(::DecisionConfigId),
                    modelId = config?.modelId?.let(::TelemetryModelId),
                    isLocal = config?.isLocal,
                    settled = settled,
                ),
            level = DecisionTraceLevel.DECISION,
            isVerboseEnabled = { false },
        )
    }

    /**
     * First settled (non-[EntitlementState.Checking]) entitlement state, or
     * null when the bounded wait times out. SignedOut is settled. Outer
     * cancellation still propagates through [withTimeoutOrNull].
     */
    internal suspend fun awaitSettledEntitlementState(correlationId: CorrelationId? = null): EntitlementState? {
        val startedMs = clock.currentTimeMillis()
        val entryKind = entitlementPort.entitlementState.value.toTraceKind()
        telemetry.emitDecisionTrace(
            event =
                DecisionTraceOutcome(
                    eventId = TelemetryEventId(UUID.randomUUID().toString()),
                    timestampMs = startedMs,
                    point = DecisionTracePoint.GATE_ENTRY,
                    surface = DecisionSurface.CHAT_TURN,
                    correlationId = correlationId,
                    entitlementStateKind = entryKind,
                ),
            level = DecisionTraceLevel.DECISION,
            isVerboseEnabled = { false },
        )
        val settled =
            withTimeoutOrNull(ENTITLEMENT_SETTLE_TIMEOUT_MS) {
                entitlementPort.entitlementState.first { it != EntitlementState.Checking }
            }
        val latencyMs = (clock.currentTimeMillis() - startedMs).coerceAtLeast(0L)
        telemetry.emitDecisionTrace(
            event =
                DecisionTraceOutcome(
                    eventId = TelemetryEventId(UUID.randomUUID().toString()),
                    timestampMs = clock.currentTimeMillis(),
                    point = DecisionTracePoint.GATE_EXIT,
                    surface = DecisionSurface.CHAT_TURN,
                    correlationId = correlationId,
                    entitlementStateKind = settled?.toTraceKind() ?: EntitlementStateKind.CHECKING,
                    settled = settled != null,
                    latencyMs = latencyMs,
                    failureReason = if (settled == null) DecisionFailureReason("settle_timeout") else null,
                ),
            level = DecisionTraceLevel.DECISION,
            isVerboseEnabled = { false },
        )
        return settled
    }

    // ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    internal suspend fun resolveTurnContributions(
        prompt: String,
        chatId: ChatId,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        modelType: ModelType,
        historyMessages: List<Message>?,
        searchConfig: SearchConfiguration,
    ): TurnResolution {
        val embedding = resolveEmbedding(prompt)

        val intentDecision =
            ToolIntentActivationPolicy.resolve(
                prompt = prompt,
                embedding = embedding,
                settings = searchConfig.settings,
                classifier = searchIntentClassifier,
                cacAccess = searchConfig.cacAccess,
            )

        val turnContext =
            TurnContext(
                prompt = prompt,
                chatId = chatId,
                userMessageId = userMessageId,
                assistantMessageId = assistantMessageId,
                modelType = modelType,
                config = searchConfig.config,
                embedding = embedding,
                intentDecision = intentDecision,
                xSearchConfigured = searchConfig.xSearchConfigured,
                historyMessages = historyMessages,
            )
        // Local-lane contributors run first: their failures abort before
        // any external dispatch. Embedding computation above is
        // local-only work. Results merge in original list order.
        val contributions = runContributions(turnContext)
        val resolved = resolveContributions(contributions)
        val resolvedImageTarget = resolved.visionContribution?.resolvedImageTarget
        val hasImageContext = resolvedImageTarget != null
        val imageHandling = resolved.visionContribution?.imageHandling ?: ChatImageHandling.NONE
        val imageTool = resolved.mediaContribution?.imageTool
        val videoTool = resolved.mediaContribution?.videoTool
        val musicTool = resolved.mediaContribution?.musicTool
        return TurnResolution(
            intentDecision = intentDecision,
            resolved = resolved,
            resolvedImageTarget = resolvedImageTarget,
            hasImageContext = hasImageContext,
            imageHandling = imageHandling,
            imageTool = imageTool,
            videoTool = videoTool,
            musicTool = musicTool,
        )
    }

    /**
     * Turn-local history snapshot when supplied; standalone callers load only when
     * web-search URL registration actually needs history, degrading to null on failure.
     */
    internal suspend fun resolveTurnHistory(
        historyMessages: List<Message>?,
        webSearchConfigured: Boolean,
        chatId: ChatId,
    ): List<Message>? =
        historyMessages
            ?: if (webSearchConfigured) {
                try {
                    turnContextDependencies.messageRepository.getMessagesForChat(chatId)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }

    /** Registers extractable URLs found in prior USER messages of the turn snapshot. */
    internal fun registerHistoryUrls(
        chatId: ChatId,
        turnHistory: List<Message>?,
    ) {
        turnHistory
            ?.asSequence()
            ?.filter { it.role == Role.USER }
            ?.forEach { message ->
                allowedExtractUrlStore.registerUrlsFromText(chatId, message.content.text)
            }
    }

    /** The current user message from the turn snapshot, or the standalone repository read. */
    internal suspend fun resolveUserMessage(
        historyMessages: List<Message>?,
        userMessageId: MessageId,
    ): Message? =
        historyMessages?.firstOrNull { it.id == userMessageId }
            ?: turnContextDependencies.messageRepository.getMessageById(userMessageId)

    /** Prompt embedding for intent/memory retrieval; null for blank prompts. */
    internal suspend fun resolveEmbedding(prompt: String): FloatArray? =
        if (prompt.isNotBlank()) embeddingEnginePort.getEmbedding(prompt) else null

    /**
     * Runs turn-context contributors: LOCAL lane first (failures abort before any
     * external dispatch), then EXTERNAL lane concurrently; results merge in list order.
     */
    internal suspend fun runContributions(turnContext: TurnContext): List<TurnContextContribution> =
        coroutineScope {
            val slots = arrayOfNulls<TurnContextContribution>(turnContextContributors.size)
            turnContextContributors.forEachIndexed { index, contributor ->
                if (contributor.lane == TurnContextLane.LOCAL) {
                    slots[index] = contributor.contribute(turnContext)
                }
            }
            val externalIndices =
                turnContextContributors.mapIndexedNotNull { index, contributor ->
                    index.takeIf { contributor.lane == TurnContextLane.EXTERNAL }
                }
            val externalResults =
                externalIndices.map { index -> async { turnContextContributors[index].contribute(turnContext) } }.awaitAll()
            externalIndices.forEachIndexed { position, index -> slots[index] = externalResults[position] }
            slots.requireNoNulls().toList()
        }
}
