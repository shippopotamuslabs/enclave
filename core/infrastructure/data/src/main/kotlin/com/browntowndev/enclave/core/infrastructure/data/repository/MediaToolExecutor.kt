package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.usecase.media.GenerateMediaUseCase
import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodec
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.mapper.MediaGenerationRequestMapper
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.media.GeneratedMediaAsset
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class MediaToolExecutor
    @Inject
    constructor(
        private val generateMediaUseCase: GenerateMediaUseCase,
        private val telemetry: Telemetry? = null,
    ) : ToolExecutorPort {
        open override suspend fun execute(request: ToolCallRequest): ToolExecutionResult =
            when (request.toolName) {
                ToolDefinition.GENERATE_IMAGE.name,
                ToolDefinition.GENERATE_VIDEO.name,
                ToolDefinition.GENERATE_MUSIC.name,
                -> executeMedia(request)
                else -> throw IllegalArgumentException("Unsupported media tool: ${request.toolName}")
            }

        private suspend fun executeMedia(request: ToolCallRequest): ToolExecutionResult {
            val startedAtMs = System.currentTimeMillis()
            return try {
                val decodedRequest =
                    request.copy(parameters = ToolArgumentsCodec.decode(request))
                val mediaRequest = MediaGenerationRequestMapper.fromToolCall(decodedRequest)
                DebugLog.d(TAG, "Executing ${request.toolName}: promptChars=${mediaRequest.prompt.length}")
                val mediaResult = generateMediaUseCase(mediaRequest)
                val toolResult =
                    mediaResult.fold(
                        onSuccess = { assets ->
                            ToolExecutionResult(
                                toolName = request.toolName,
                                resultJson = buildResultJson(assets),
                            )
                        },
                        onFailure = { error ->
                            val message =
                                if (error is java.io.IOException) {
                                    "Network error: ${error.message}"
                                } else {
                                    error.message ?: "Unknown error during media generation"
                                }
                            ToolExecutionResult(
                                toolName = request.toolName,
                                resultJson = buildErrorJson(message),
                            )
                        },
                    )
                emitMediaOutcome(request = request, startedAtMs = startedAtMs, failure = mediaResult.exceptionOrNull())
                toolResult
            } catch (e: java.io.IOException) {
                DebugLog.w(
                    TAG,
                    "Media generation failed with network error: ${
                        com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
                            .scrub(e.message)
                            .orEmpty()
                    }",
                )
                emitMediaOutcome(request = request, startedAtMs = startedAtMs, failure = e)
                ToolExecutionResult(
                    toolName = request.toolName,
                    resultJson = buildErrorJson("Network error: ${e.message}"),
                )
            }
        }

        private suspend fun emitMediaOutcome(
            request: ToolCallRequest,
            startedAtMs: Long,
            failure: Throwable?,
        ) {
            telemetry.emitToolExecutionOutcome(
                startedAtMs = startedAtMs,
                toolName = request.toolName,
                success = failure == null,
                errorType = failure?.let { mediaSoftFailureErrorType(it) },
                provider = request.provider,
                modelId = request.modelId ?: request.modelType.name,
            )
        }

        private fun buildResultJson(assets: List<GeneratedMediaAsset>): String =
            buildResultJson(
                uris = assets.map { it.localUri },
                ids = assets.map { it.id },
                types = assets.map { it.mediaType },
                prompts = assets.map { it.prompt },
            )

        private fun buildResultJson(
            uris: List<String>,
            ids: List<String>,
            types: List<String>,
            prompts: List<String>,
        ): String =
            buildJsonObject {
                put("success", true)
                put("count", uris.size)
                putJsonArray("asset_uris") {
                    uris.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
                }
                putJsonArray("asset_ids") {
                    ids.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
                }
                putJsonArray("asset_types") {
                    types.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
                }
                putJsonArray("asset_prompts") {
                    prompts.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
                }
                put("message", "Media generated successfully and available in Studio.")
            }.toString()

        private fun buildErrorJson(error: String): String =
            buildJsonObject {
                put("success", false)
                put("error", error)
            }.toString()

        private companion object {
            private const val TAG = "MediaToolExecutor"
        }
    }
