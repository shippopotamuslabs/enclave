package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.cac.CacCodingToolExecutor
import com.browntowndev.enclave.core.infrastructure.data.artifact.ArtifactToolExecutor
import com.browntowndev.enclave.core.infrastructure.data.cac.toResultJson
import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodec
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.cac.CacToolErrorCode
import com.browntowndev.enclave.domain.model.cac.CacToolSoftFailure
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionEvent
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.inference.ToolParameters
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Composite tool executor that dispatches tool execution requests
 * to the appropriate executor based on the tool name.
 *
 * Routes:
 * - [ToolDefinition.WEB_SEARCH] → [SearchToolExecutorImpl]
 * - [ToolDefinition.WEB_EXTRACT] → [ExtractToolExecutorImpl]
 * - [ToolDefinition.ATTACHED_IMAGE_INSPECT] → [ImageInspectToolExecutor]
 * - [ToolDefinition.SEARCH_CHAT_HISTORY] → [SearchChatHistoryToolExecutor]
 * - [ToolDefinition.SEARCH_CHAT] → [SearchChatToolExecutor]
 * - [ToolDefinition.GET_MESSAGE_CONTEXT] → [GetMessageContextToolExecutor]
 * - [ToolDefinition.MANAGE_MEMORIES] → [ManageMemoriesToolExecutor]
 * - [ToolDefinition.START_ARTIFACT] → [ArtifactToolExecutor]
 * - [ToolDefinition.APPEND_BLOCKS] → [ArtifactToolExecutor]
 * - [ToolDefinition.SEARCH_CURRENT_ARTIFACT] → [SearchArtifactToolExecutor]
 * - [ToolDefinition.X_SEARCH] → [XSearchToolExecutorImpl]
 * - [ToolDefinition.SEARCH_TOOLS] → no-op (handled by inference host)
 * - Coding command/file/process/status/todos tools → CacCodingToolExecutor use case (ENC-393/394/395)
 * - Remaining coding family (start/stop) → gate-handled in inference; soft-fail here without the gate
 */
@Singleton
class CompositeToolExecutor
    @Inject
    constructor(
        private val searchToolExecutor: SearchToolExecutorImpl,
        private val extractToolExecutor: ExtractToolExecutorImpl,
        private val imageInspectToolExecutor: ImageInspectToolExecutor,
        private val searchChatHistoryToolExecutor: SearchChatHistoryToolExecutor,
        private val searchChatToolExecutor: SearchChatToolExecutor,
        private val getMessageContextToolExecutor: GetMessageContextToolExecutor,
        private val manageMemoriesToolExecutor: ManageMemoriesToolExecutor,
        private val artifactToolExecutor: ArtifactToolExecutor,
        private val searchArtifactToolExecutor: com.browntowndev.enclave.core.infrastructure.data.artifact.SearchArtifactToolExecutor,
        private val xSearchToolExecutor: XSearchToolExecutorImpl,
        private val xGetThreadToolExecutor: XGetThreadToolExecutor,
        private val xTrendingToolExecutor: XTrendingToolExecutor,
        private val xUserTweetsToolExecutor: XUserTweetsToolExecutor,
        private val xMentionSearchToolExecutor: XMentionSearchToolExecutor,
        private val mediaToolExecutor: MediaToolExecutor,
        private val cacCodingToolExecutor: CacCodingToolExecutor,
        private val eventBus: ToolExecutionEventBus,
        private val telemetryEventPort: TelemetryEventPort,
        // ENC-315: used to surface tool-outcome emit failures exactly once.
        private val loggingPort: LoggingPort? = null,
    ) : ToolExecutorPort {
        override suspend fun execute(request: ToolCallRequest): ToolExecutionResult {
            val startedAtMs = System.currentTimeMillis()
            val eventId = UUID.randomUUID().toString()

            eventBus.emit(
                ToolExecutionEvent.Started(
                    eventId = eventId,
                    toolName = request.toolName,
                    argumentsJson = request.argumentsJson,
                    chatId = request.chatId,
                    userMessageId = request.userMessageId,
                    modelType = request.modelType,
                    decodedParameters = decodedArtifactParametersOrNull(request),
                ),
            )

            return try {
                val result = routeToolExecution(request)

                eventBus.emit(
                    ToolExecutionEvent.Finished(
                        eventId = eventId,
                        chatId = request.chatId,
                        userMessageId = request.userMessageId,
                        resultJson = result.resultJson,
                    ),
                )

                if (shouldEmitCompositeToolTelemetry(request.toolName)) {
                    if (toolResultIndicatesFailure(result.resultJson)) {
                        telemetryEventPort.emitToolExecutionOutcome(
                            startedAtMs = startedAtMs,
                            toolName = request.toolName,
                            success = false,
                            severity = TelemetrySeverity.WARNING,
                            errorMessage = toolResultErrorMessage(result.resultJson),
                            provider = request.provider,
                            modelId = request.modelId ?: request.modelType.name,
                            loggingPort = loggingPort,
                        )
                    } else {
                        telemetryEventPort.emitToolExecutionOutcome(
                            startedAtMs = startedAtMs,
                            toolName = request.toolName,
                            success = true,
                            provider = request.provider,
                            modelId = request.modelId ?: request.modelType.name,
                            loggingPort = loggingPort,
                        )
                    }
                }

                result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (shouldEmitCompositeToolTelemetry(request.toolName)) {
                    telemetryEventPort.emitToolExecutionOutcome(
                        startedAtMs = startedAtMs,
                        toolName = request.toolName,
                        success = false,
                        severity = TelemetrySeverity.ERROR,
                        errorMessage = e.message,
                        provider = request.provider,
                        modelId = request.modelId ?: request.modelType.name,
                        loggingPort = loggingPort,
                    )
                }
                eventBus.emit(
                    ToolExecutionEvent.Finished(
                        eventId = eventId,
                        chatId = request.chatId,
                        userMessageId = request.userMessageId,
                        error = e.message ?: "Unknown error",
                    ),
                )
                throw e
            }
        }

        // The chat banner needs decoded artifact params (title / parse check) on the
        // Started event; other tools keep the raw request untouched for executors.
        private fun decodedArtifactParametersOrNull(request: ToolCallRequest): ToolParameters? =
            if (request.toolName == ToolDefinition.START_ARTIFACT.name ||
                request.toolName == ToolDefinition.APPEND_BLOCKS.name
            ) {
                request.parameters ?: runCatching { ToolArgumentsCodec.decode(request) }.getOrNull()
            } else {
                request.parameters
            }

        private suspend fun routeToolExecution(request: ToolCallRequest): ToolExecutionResult =
            when (request.toolName) {
                ToolDefinition.WEB_SEARCH.name -> searchToolExecutor.execute(request)
                ToolDefinition.WEB_EXTRACT.name -> extractToolExecutor.execute(request)
                ToolDefinition.ATTACHED_IMAGE_INSPECT.name -> imageInspectToolExecutor.execute(request)
                ToolDefinition.SEARCH_CHAT_HISTORY.name -> searchChatHistoryToolExecutor.execute(request)
                ToolDefinition.SEARCH_CHAT.name -> searchChatToolExecutor.execute(request)
                ToolDefinition.GET_MESSAGE_CONTEXT.name -> getMessageContextToolExecutor.execute(request)
                ToolDefinition.MANAGE_MEMORIES.name -> manageMemoriesToolExecutor.execute(request)
                ToolDefinition.START_ARTIFACT.name -> artifactToolExecutor.execute(request)
                ToolDefinition.APPEND_BLOCKS.name -> artifactToolExecutor.execute(request)
                ToolDefinition.SEARCH_CURRENT_ARTIFACT.name -> searchArtifactToolExecutor.execute(request)
                ToolDefinition.X_SEARCH.name -> xSearchToolExecutor.execute(request)
                ToolDefinition.X_GET_THREAD.name -> xGetThreadToolExecutor.execute(request)
                ToolDefinition.X_TRENDING.name -> xTrendingToolExecutor.execute(request)
                ToolDefinition.X_USER_TWEETS.name -> xUserTweetsToolExecutor.execute(request)
                ToolDefinition.X_MENTION_SEARCH.name -> xMentionSearchToolExecutor.execute(request)
                ToolDefinition.GENERATE_IMAGE.name -> mediaToolExecutor.execute(request)
                ToolDefinition.GENERATE_VIDEO.name -> mediaToolExecutor.execute(request)
                ToolDefinition.GENERATE_MUSIC.name -> mediaToolExecutor.execute(request)
                // Coding command/file/process/status tools: arguments decode at this
                // infrastructure boundary; orchestration lives in the application use case (ENC-393/394).
                ToolDefinition.LIST_CODING_ENVIRONMENTS.name,
                ToolDefinition.RUN_COMMAND.name,
                ToolDefinition.READ_FILE.name,
                ToolDefinition.WRITE_FILE.name,
                ToolDefinition.EDIT_FILE.name,
                ToolDefinition.LIST_PROCESSES.name,
                ToolDefinition.READ_PROCESS_LOG.name,
                ToolDefinition.KILL_PROCESS.name,
                ToolDefinition.CODING_SESSION_STATUS.name,
                ToolDefinition.SET_CODING_TODOS.name,
                ->
                    ToolExecutionResult(
                        request.toolName,
                        cacCodingToolExecutor
                            .execute(request.copy(parameters = ToolArgumentsCodec.decode(request)))
                            .toResultJson(),
                    )
                // Remaining coding family: start and stop are handled by the
                // inference host gate (ENC-392/395); sessions reaching this
                // executor without the gate soft-fail so registration in
                // ALL_TOOLS stays supported.
                ToolDefinition.START_CODING_SESSION.name,
                ToolDefinition.STOP_CODING_SESSION.name,
                -> ToolExecutionResult(request.toolName, noActiveCodingSessionJson())
                // Intercepted by RustLoopInferenceService / LiteRtToolCallLoop before reaching this executor.
                ToolDefinition.SEARCH_TOOLS.name ->
                    throw IllegalStateException(
                        "${ToolDefinition.SEARCH_TOOLS.name} must be handled by the inference host, not CompositeToolExecutor",
                    )
                // Intercepted and fully handled by RustLoopInferenceService before reaching this executor.
                ToolDefinition.READ_CONTEXT_REFERENCE.name -> ToolExecutionResult(request.toolName, "{}")
                else -> throw IllegalArgumentException("Unsupported tool: ${request.toolName}")
            }

        private fun shouldEmitCompositeToolTelemetry(toolName: String): Boolean = toolName != ToolDefinition.WEB_SEARCH.name

        private fun noActiveCodingSessionJson(): String {
            val failure = CacToolSoftFailure(CacToolErrorCode.NO_ACTIVE_CODING_SESSION)
            return buildJsonObject {
                put("error", failure.code.code)
                put("message", failure.message)
            }.toString()
        }
    }
