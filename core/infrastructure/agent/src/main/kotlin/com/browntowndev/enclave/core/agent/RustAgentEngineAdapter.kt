@file:Suppress("MaxLineLength")

package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.inference.AgentContextReference
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.inference.AgentLoopConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionContext
import com.browntowndev.enclave.domain.model.inference.ContextReferenceNotFoundException
import com.browntowndev.enclave.domain.model.inference.toAgentLoopMessages
import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.application.port.inference.AgentLoopPort
import com.browntowndev.enclave.application.port.inference.AgentManualCompactRequest
import com.browntowndev.enclave.application.port.inference.AgentManualCompactResult
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.application.telemetry.Telemetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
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
        private val telemetry: Telemetry,
    ) : AgentLoopPort {
        private val actionLoop =
            RustAgentActionLoop(
                loggingPort = loggingPort,
                toolStreamGatePort = toolStreamGatePort,
                telemetry = telemetry,
            )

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
                val session =
                    createSessionOrNull(engine, initialMessages, config, sessionContext) ?: return@channelFlow
                registerActiveSession(engine, session, host)
                try {
                    with(actionLoop) { runActionLoop(engine, session, host, config) }
                } finally {
                    clearActiveSessionIfOurs(session)
                }
            }

        private suspend fun kotlinx.coroutines.channels.ProducerScope<AgentLoopEvent>.createSessionOrNull(
            engine: FfiAgentEngine,
            initialMessages: List<ChatMessage>,
            config: AgentLoopConfig,
            sessionContext: AgentLoopSessionContext,
        ): FfiSession? {
            val toolNames = config.io.toolCatalogNames
            // Hoisted above the try: mapping failures are caller bugs, not
            // tool-configuration failures, and must not be misattributed below.
            val ffiMessages = initialMessages.toAgentLoopMessages().map { it.toFfi() }
            return try {
                engine.createSession(
                    initialMessages = ffiMessages,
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
                send(e.toFailedEvent(message = "Failed to create agent session: ${e.message ?: e.toString()}"))
                null
            } catch (e: IllegalArgumentException) {
                send(
                    AgentLoopEvent.Failed(
                        message = "Invalid agent tool configuration: ${e.message}",
                        cause = e,
                        failureKind = ChatInferenceFailureKind.AGENT_INTERNAL,
                    ),
                )
                null
            }
        }

        private fun registerActiveSession(
            engine: FfiAgentEngine,
            session: FfiSession,
            host: AgentLoopHostCallbacks,
        ) {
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
        }

        private fun clearActiveSessionIfOurs(session: FfiSession) {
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
                    val summary = host.summarize(summaryRequestFrom(action.request))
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
