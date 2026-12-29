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
 * - Library document tools → [LibraryToolExecutor] (ENC-1093)
 * - [ToolDefinition.SEARCH_TOOLS] → no-op (handled by inference host)
 * - Coding command/file/process/status/todos tools → CacCodingToolExecutor use case (ENC-393/394/395)
 * - Remaining coding family (start/stop) → gate-handled in inference; soft-fail here without the gate
 */
@Singleton
class CompositeToolExecutor
    // ENC-943 (LongParameterList, 16 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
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
        private val mediaToolExecutor: MediaToolExecutor,
        private val cacCodingToolExecutor: CacCodingToolExecutor,
        private val libraryToolExecutor: LibraryToolExecutor,
        private val eventBus: ToolExecutionEventBus,
        private val telemetryEventPort: TelemetryEventPort,
        // ENC-315: used to surface tool-outcome emit failures exactly once.
        private val loggingPort: LoggingPort? = null,
    ) : ToolExecutorPort {
        override suspend fun execute(request: ToolCallRequest): ToolExecutionResult {
            val startedAtMs = System.currentTimeMillis()
            val eventId = UUID.randomUUID().toString()

            emitStartedEvent(request = request, eventId = eventId)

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

                emitCompositeSuccessTelemetry(
                    request = request,
                    result = result,
                    startedAtMs = startedAtMs,
                )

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
                        errorType = toolExceptionErrorType(e),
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

        private suspend fun emitStartedEvent(
            request: ToolCallRequest,
            eventId: String,
        ) {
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
        }

        private suspend fun emitCompositeSuccessTelemetry(
            request: ToolCallRequest,
            result: ToolExecutionResult,
            startedAtMs: Long,
        ) {
            if (shouldEmitCompositeToolTelemetry(request.toolName)) {
                if (toolResultIndicatesFailure(result.resultJson)) {
                    val softFailureCode = toolResultErrorMessage(result.resultJson)
                    telemetryEventPort.emitToolExecutionOutcome(
                        startedAtMs = startedAtMs,
                        toolName = request.toolName,
                        success = false,
                        severity = TelemetrySeverity.WARNING,
                        errorMessage = softFailureCode,
                        errorType = toolSoftFailureErrorType(softFailureCode),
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

        private val toolDispatch: Map<String, suspend (ToolCallRequest) -> ToolExecutionResult> =
            mapOf(
                ToolDefinition.WEB_SEARCH.name to { request -> searchToolExecutor.execute(request) },
                ToolDefinition.WEB_EXTRACT.name to { request -> extractToolExecutor.execute(request) },
                ToolDefinition.ATTACHED_IMAGE_INSPECT.name to { request -> imageInspectToolExecutor.execute(request) },
                ToolDefinition.SEARCH_CHAT_HISTORY.name to { request -> searchChatHistoryToolExecutor.execute(request) },
                ToolDefinition.SEARCH_CHAT.name to { request -> searchChatToolExecutor.execute(request) },
                ToolDefinition.GET_MESSAGE_CONTEXT.name to { request -> getMessageContextToolExecutor.execute(request) },
                ToolDefinition.MANAGE_MEMORIES.name to { request -> manageMemoriesToolExecutor.execute(request) },
                ToolDefinition.START_ARTIFACT.name to { request -> artifactToolExecutor.execute(request) },
                ToolDefinition.APPEND_BLOCKS.name to { request -> artifactToolExecutor.execute(request) },
                ToolDefinition.SEARCH_CURRENT_ARTIFACT.name to { request -> searchArtifactToolExecutor.execute(request) },
                ToolDefinition.X_SEARCH.name to { request -> xSearchToolExecutor.execute(request) },
                // ENC-1165: thread/trending/user-timeline/mention lookups have no
                // Provided function (server matrix allows only recent search);
                // soft-fail instead of calling api.x.com directly.
                ToolDefinition.X_GET_THREAD.name to { request ->
                    ToolExecutionResult(request.toolName, unsupportedXLookupJson())
                },
                ToolDefinition.X_TRENDING.name to { request ->
                    ToolExecutionResult(request.toolName, unsupportedXLookupJson())
                },
                ToolDefinition.X_USER_TWEETS.name to { request ->
                    ToolExecutionResult(request.toolName, unsupportedXLookupJson())
                },
                ToolDefinition.X_MENTION_SEARCH.name to { request ->
                    ToolExecutionResult(request.toolName, unsupportedXLookupJson())
                },
                ToolDefinition.GENERATE_IMAGE.name to { request -> mediaToolExecutor.execute(request) },
                ToolDefinition.GENERATE_VIDEO.name to { request -> mediaToolExecutor.execute(request) },
                ToolDefinition.GENERATE_MUSIC.name to { request -> mediaToolExecutor.execute(request) },
                ToolDefinition.SEARCH_LIBRARY.name to { request -> libraryToolExecutor.execute(request) },
                ToolDefinition.LIST_LIBRARY_DOCUMENTS.name to { request -> libraryToolExecutor.execute(request) },
                ToolDefinition.ATTACH_LIBRARY_DOCUMENT.name to { request -> libraryToolExecutor.execute(request) },
            )

        private suspend fun routeToolExecution(request: ToolCallRequest): ToolExecutionResult {
            toolDispatch[request.toolName]?.let { return it(request) }
            // Coding command/file/process/status tools: arguments decode at this
            // infrastructure boundary; orchestration lives in the application use case (ENC-393/394).
            if (request.toolName in ToolDefinition.EXECUTOR_BACKED_CODING_TOOL_NAME_SET) {
                return executeCodingTool(request)
            }
            // Remaining coding family: start and stop are handled by the
            // inference host gate (ENC-392/395); sessions reaching this
            // executor without the gate soft-fail so registration in
            // ALL_TOOLS stays supported.
            if (request.toolName == ToolDefinition.START_CODING_SESSION.name ||
                request.toolName == ToolDefinition.STOP_CODING_SESSION.name
            ) {
                return ToolExecutionResult(request.toolName, noActiveCodingSessionJson())
            }
            // Intercepted by RustLoopInferenceService / LiteRtToolCallLoop before reaching this executor.
            if (request.toolName == ToolDefinition.SEARCH_TOOLS.name) {
                throw IllegalStateException(
                    "${ToolDefinition.SEARCH_TOOLS.name} must be handled by the inference host, not CompositeToolExecutor",
                )
            }
            // Intercepted and fully handled by RustLoopInferenceService before reaching this executor.
            if (request.toolName == ToolDefinition.READ_CONTEXT_REFERENCE.name) {
                return ToolExecutionResult(request.toolName, "{}")
            }
            throw IllegalArgumentException("Unsupported tool: ${request.toolName}")
        }

        private suspend fun executeCodingTool(request: ToolCallRequest): ToolExecutionResult =
            ToolExecutionResult(
                request.toolName,
                cacCodingToolExecutor
                    .execute(request.copy(parameters = ToolArgumentsCodec.decode(request)))
                    .toResultJson(),
            )

        private fun shouldEmitCompositeToolTelemetry(toolName: String): Boolean = toolName != ToolDefinition.WEB_SEARCH.name

        private fun unsupportedXLookupJson(): String =
            buildJsonObject {
                put("error", "unsupported")
                put(
                    "message",
                    "This X lookup is not available through Enclave functions. Use x_search (recent search) instead.",
                )
            }.toString()

        private fun noActiveCodingSessionJson(): String {
            val failure = CacToolSoftFailure(CacToolErrorCode.NO_ACTIVE_CODING_SESSION)
            return buildJsonObject {
                put("error", failure.code.code)
                put("message", failure.message)
            }.toString()
        }
    }
