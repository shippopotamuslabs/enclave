@file:Suppress("MaxLineLength")

package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.inference.AgentContextReference
import com.browntowndev.enclave.domain.model.inference.AgentLoopConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionContext
import com.browntowndev.enclave.domain.model.inference.AgentSummaryRequest
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.ContextReferenceNotFoundException
import com.browntowndev.enclave.domain.model.inference.toAgentLoopMessages
import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.application.port.inference.AgentLoopPort
import com.browntowndev.enclave.application.port.inference.AgentManualCompactRequest
import com.browntowndev.enclave.application.port.inference.AgentManualCompactResult
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Drives the UniFFI [FfiAgentEngine] using domain [AgentLoopHostCallbacks].
 *
 * The Rust engine uses a **submit-style** loop: it returns [FfiAgentAction] values and never
 * invokes the UniFFI transport or tool-executor callbacks (those exist for alternate embeddings).
 * Model and tool work run in [Dispatchers.IO] through suspending host callbacks.
 */
@Singleton
class RustAgentEngineAdapter
    @Inject
    constructor(
        private val loggingPort: LoggingPort,
        private val toolStreamGatePort: ToolStreamGatePort,
    ) : AgentLoopPort {
        companion object {
            private const val TAG = "RustAgentEngineAdapter"
        }

        @Volatile
        private var activeEngine: FfiAgentEngine? = null

        @Volatile
        private var activeSession: FfiSession? = null

        @Volatile
        private var activeHost: AgentLoopHostCallbacks? = null

        override fun execute(
            initialMessages: List<ChatMessage>,
            config: AgentLoopConfig,
            sessionContext: AgentLoopSessionContext,
            host: AgentLoopHostCallbacks,
        ): Flow<AgentLoopEvent> =
            channelFlow {
                val engine = createAgentEngine()
                val messages = initialMessages.toAgentLoopMessages()
                val session =
                    try {
                        val toolNames = config.io.toolCatalogNames
                        engine.createSession(
                            initialMessages = messages.map { it.toFfi() },
                            config =
                                config.agent.toFfi(
                                    toolSemantics = ToolSemanticsFfiMapper.semanticsForExact(toolNames),
                                    toolSpecs = ToolCatalogFfiMapper.specsForExact(toolNames),
                                ),
                            capabilities = config.capabilities.toFfi(),
                            sessionContext = sessionContext.toFfi(),
                            io = config.io.toFfi(),
                        )
                    } catch (e: AgentException) {
                        send(AgentLoopEvent.Failed("Failed to create agent session: ${e.message ?: e.toString()}"))
                        return@channelFlow
                    } catch (e: IllegalArgumentException) {
                        send(AgentLoopEvent.Failed("Invalid agent tool configuration: ${e.message}"))
                        return@channelFlow
                    }
                if (activeSession != null) {
                    loggingPort.warning(
                        TAG,
                        "execute() superseding a live agent session; manual compact and " +
                            "context reads now target the new session",
                    )
                }
                activeEngine = engine
                activeSession = session
                activeHost = host

                try {
                    // Uniform engine-failure policy (thermos): any AgentException
                    // from an engine call in this loop surfaces as a Failed event.
                    try {
                    while (true) {
                        for (ev in engine.drainEvents(session)) {
                            AgentEventMapper.log(ev, loggingPort)
                            AgentEventMapper.toDomain(ev)?.let { send(it) }
                        }
                        when (val action = engine.nextAction(session)) {
                            is FfiAgentAction.CallModel -> {
                                action.request.retryAfterMs?.takeIf { it > 0uL }?.let { backoffMs ->
                                    loggingPort.info(
                                        TAG,
                                        "model api retry backoff ${backoffMs}ms " +
                                            "(attempt ${action.request.modelRetryAttempt ?: 0})",
                                    )
                                    delay(backoffMs.toLong())
                                }
                                val textGate =
                                    ModelTurnStreamGate(
                                        toolStreamGatePort,
                                        action.request.allowToolCall,
                                        config.agent.toolCallFormat,
                                    )
                                val resp =
                                    try {
                                        withContext(Dispatchers.IO) {
                                            host.completeModelTurn(
                                                sessionMessages =
                                                    action.request.sessionMessages.map { it.toDomain() },
                                                systemPrompt = action.request.systemPrompt,
                                                activeToolNames = action.request.activeTools,
                                                allowToolCall = action.request.allowToolCall,
                                                contextReferenceIds = action.request.contextReferenceIds,
                                                cacheHints = action.request.cacheHints,
                                                transcriptRevision =
                                                    action.request.providerContext.transcriptRevision
                                                        .toLong(),
                                                onTextToken = { text ->
                                                    textGate.onProviderTextChunk(text) { emitted ->
                                                        channel.send(AgentLoopEvent.TextToken(emitted))
                                                    }
                                                },
                                                onThinkingToken = { text ->
                                                    channel.send(AgentLoopEvent.ThinkingToken(text))
                                                },
                                            )
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Throwable) {
                                        val partialChars = safeBufferedTextLength(textGate)
                                        val report =
                                            ModelTurnFailureClassifier.classify(
                                                error = e,
                                                partialOutputChars = partialChars,
                                            )
                                        loggingPort.error(
                                            TAG,
                                            "model turn failed (${report.errorClass}): ${report.message}",
                                            e,
                                        )
                                        engine.submitModelTurnFailure(session, report)
                                        continue
                                    }
                                val bufferedText =
                                    textGate.finish(resp.toolCalls.isNotEmpty()) { trailing ->
                                        if (trailing.isNotEmpty()) {
                                            channel.send(AgentLoopEvent.TextToken(trailing))
                                        }
                                    }
                                loggingPort.debug(TAG, "model turn raw text (${bufferedText.length} chars)")
                                bufferedText.chunked(3000).forEachIndexed { i, part ->
                                    loggingPort.debug(TAG, "model turn raw[$i]: $part")
                                }
                                engine.submitModelResponse(
                                    session,
                                    resp.copy(assistantText = bufferedText.takeIf { it.isNotBlank() }).toFfi(loggingPort),
                                )
                            }
                            is FfiAgentAction.ExecuteTools -> {
                                val domainCalls =
                                    action.calls.map { c ->
                                        AgentToolCall(
                                            callId = c.callId,
                                            name = c.name,
                                            argumentsJson = c.argumentsJson,
                                        )
                                    }
                                val results =
                                    withContext(Dispatchers.IO) {
                                        host.executeTools(domainCalls)
                                    }
                                domainCalls.zip(results).forEach { (call, result) ->
                                    host.onToolResult(call.name, call.argumentsJson, result.resultJson)
                                    send(
                                        AgentLoopEvent.ToolCallExecuted(
                                            toolName = call.name,
                                            resultJson = result.resultJson,
                                        ),
                                    )
                                }
                                try {
                                    engine.submitToolResults(session, results.map { it.toFfi() })
                                } catch (e: AgentException) {
                                    send(AgentLoopEvent.Failed("Failed to submit tool results: ${e.message ?: e.toString()}"))
                                    return@channelFlow
                                }
                            }
                            is FfiAgentAction.RequestSummary -> {
                                val summary =
                                    withContext(Dispatchers.IO) {
                                        host.summarize(
                                            AgentSummaryRequest(
                                                messagesToSummarize =
                                                    action.request.messagesToSummarize.map { it.toDomain() },
                                                instruction = action.request.instruction,
                                                lastMessageId = action.request.lastMessageId,
                                                trigger = action.request.trigger.toDomain(),
                                                focusInstruction = action.request.focusInstruction,
                                                historyRef = action.request.historyRef,
                                                stateLedger = action.request.stateLedgerSnapshot?.toDomain(),
                                            ),
                                        )
                                    }
                                engine.submitSummary(session, summary.toFfi())
                            }
                            is FfiAgentAction.Finished -> {
                                drainEvents(engine, session)
                                send(AgentLoopEvent.Finished)
                                return@channelFlow
                            }
                            is FfiAgentAction.Failed -> {
                                drainEvents(engine, session)
                                send(AgentLoopEvent.Failed(action.error.message ?: "agent failed"))
                                return@channelFlow
                            }
                            is FfiAgentAction.ManualCompactCompleted -> {
                                drainEvents(engine, session)
                            }
                        }
                    }
                    } catch (e: AgentException) {
                        send(AgentLoopEvent.Failed("Agent engine failed: ${e.message ?: e.toString()}"))
                    }
                } finally {
                    // A newer execute() may have replaced the active references while this
                    // session was still draining; only clear them if they are still ours,
                    // otherwise a finishing background session would break manual compact
                    // and context-reference reads for the newer session.
                    if (activeSession === session) {
                        activeEngine = null
                        activeSession = null
                        activeHost = null
                    }
                }
            }

        override suspend fun requestManualCompact(request: AgentManualCompactRequest): AgentManualCompactResult {
            val engine = requireNotNull(activeEngine) { "No active Rust agent session" }
            val session = requireNotNull(activeSession) { "No active Rust agent session" }
            val action =
                engine.requestManualCompact(
                    session,
                    FfiManualCompactRequest(
                        focusInstruction = request.focusInstruction,
                        forceSummary = request.forceSummary,
                    ),
                )
            val requestEvents = collectDomainEvents(engine, session)
            return when (action) {
                is FfiAgentAction.ManualCompactCompleted -> action.result.toDomain(requestEvents)
                is FfiAgentAction.RequestSummary -> {
                    val host = requireNotNull(activeHost) { "No active Rust agent host" }
                    val summary =
                        host.summarize(
                            AgentSummaryRequest(
                                messagesToSummarize = action.request.messagesToSummarize.map { it.toDomain() },
                                instruction = action.request.instruction,
                                lastMessageId = action.request.lastMessageId,
                                trigger = action.request.trigger.toDomain(),
                                focusInstruction = action.request.focusInstruction,
                                historyRef = action.request.historyRef,
                                stateLedger = action.request.stateLedgerSnapshot?.toDomain(),
                            ),
                        )
                    engine.submitSummary(session, summary.toFfi())
                    val summaryEvents = collectDomainEvents(engine, session)
                    val events = requestEvents + summaryEvents
                    val compaction = events.filterIsInstance<AgentLoopEvent.CompactionApplied>().lastOrNull()
                    val postCompact = events.filterIsInstance<AgentLoopEvent.PostCompact>().lastOrNull()
                    requireNotNull(compaction) {
                        "Manual compact summary completed without compaction metadata"
                    }.let { applied ->
                        AgentManualCompactResult(
                            summaryRef = postCompact?.summaryRef,
                            historyRef = postCompact?.historyRef ?: action.request.historyRef,
                            tokensBefore = applied.tokensBefore,
                            tokensAfter = applied.tokensAfter,
                            events = events,
                        )
                    }
                }
                else -> error("Unexpected manual compact action: ${action::class.simpleName}")
            }
        }

        override suspend fun readContextReference(referenceId: String): String {
            val engine = requireNotNull(activeEngine) { "No active Rust agent session" }
            val session = requireNotNull(activeSession) { "No active Rust agent session" }
            return try {
                engine.readContextReference(session, referenceId)
            } catch (e: AgentException.ContextReferenceNotFound) {
                throw ContextReferenceNotFoundException(e.referenceId, e)
            }
        }

        override suspend fun searchContextReferences(
            query: String,
            limit: Int,
        ): List<AgentContextReference> {
            val engine = requireNotNull(activeEngine) { "No active Rust agent session" }
            val session = requireNotNull(activeSession) { "No active Rust agent session" }
            return engine.searchContextReferences(session, query, limit.toUInt()).map { it.toDomain() }
        }

        private suspend fun kotlinx.coroutines.channels.ProducerScope<AgentLoopEvent>.drainEvents(
            engine: FfiAgentEngine,
            session: FfiSession,
        ) {
            collectDomainEvents(engine, session).forEach { send(it) }
        }

        private fun collectDomainEvents(
            engine: FfiAgentEngine,
            session: FfiSession,
        ): List<AgentLoopEvent> =
            engine.drainEvents(session).mapNotNull { event ->
                AgentEventMapper.log(event, loggingPort)
                AgentEventMapper.toDomain(event)
            }

    }

internal fun safeBufferedTextLength(textGate: ModelTurnStreamGate): Int =
    runCatching { textGate.bufferedText().length }.getOrElse { 0 }
