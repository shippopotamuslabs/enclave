package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.usecase.inference.BuildXQueryUseCase
import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodec
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.inference.XSearchParams
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class XSearchToolExecutorImpl
    @Inject
    constructor(
        private val loggingPort: LoggingPort,
        private val settingsRepository: SettingsPort,
        private val xSearchRepository: XSearchRepository,
        private val buildXQueryUseCase: BuildXQueryUseCase,
        private val defaultModelPort: DefaultModelPort? = null,
        private val providedSearchRepository: ProvidedSearchRepository? = null,
    ) : ToolExecutorPort {
        companion object {
            private const val TAG = "XSearchToolExecutor"
        }

        open override suspend fun execute(request: ToolCallRequest): ToolExecutionResult {
            requireSupportedTool(request.toolName)
            val params = ToolArgumentsCodec.decode(request) as XSearchParams

            val query = buildXQueryUseCase(params)

            if (query.isEmpty()) {
                require(false) { "At least one search parameter (keywords, phrases, hashtags, etc.) is required" }
            }

            val settings = settingsRepository.settingsFlow.first()
            if (!settings.xSearchEnabled) {
                loggingPort.warning(TAG, "X Search tool invoked but X search is disabled in settings")
                throw IllegalStateException("X Search is disabled in settings")
            }

            loggingPort.info(
                TAG,
                "Executing X search tool provider=${request.provider} " +
                    "modelType=${request.modelType} tool=${request.toolName} " +
                    "queryChars=${query.length} sortOrder=${params.sort_order.name}",
            )

            val vaultCredentialId = settings.xVaultCredentialId
            val proxySearchRepository = providedSearchRepository
            val route =
                resolveProvidedSearchRoute(
                    defaultModelPort = defaultModelPort,
                    modelType = request.modelType,
                    byokKeyPresent = settings.xApiKeyPresent,
                    vaultCredentialId = vaultCredentialId,
                    providedSearchRepository = proxySearchRepository,
                )
            val providedRepository =
                if (route != ProvidedSearchRoute.Direct) proxySearchRepository else null
            val byokCredentialId = route.byokCredentialId(vaultCredentialId)

            val resultJson =
                try {
                    if (providedRepository != null) {
                        providedRepository.xSearch(query, params.sort_order.name, byokCredentialId)
                    } else {
                        xSearchRepository.search(query, params.sort_order.name)
                    }
                } catch (e: ProvidedSearchProxyException) {
                    loggingPort.warning(TAG, "Provided X search failed code=${e.code}")
                    return ToolExecutionResult(
                        toolName = request.toolName,
                        resultJson = providedProxyErrorJson(e),
                    )
                } catch (e: UpstreamProviderException) {
                    loggingPort.warning(
                        TAG,
                        "X Search failed with network error: ${
                            com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
                                .scrub(e.message)
                                .orEmpty()
                        }",
                    )
                    return ToolExecutionResult(
                        toolName = request.toolName,
                        resultJson = "{\"success\":false,\"error\":\"Network error: ${e.message}\"}",
                    )
                }

            loggingPort.info(
                TAG,
                "X search tool execution complete provider=${request.provider} " +
                    "modelType=${request.modelType} tool=${request.toolName} " +
                    "resultChars=${resultJson.length}",
            )

            return ToolExecutionResult(
                toolName = request.toolName,
                resultJson = resultJson,
            )
        }

        private fun requireSupportedTool(toolName: String) {
            require(toolName == ToolDefinition.X_SEARCH.name) {
                "Unsupported tool: $toolName"
            }
        }
    }
