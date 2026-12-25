package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.auth.AuthManagerPort
import com.browntowndev.enclave.application.port.auth.isNoAccount
import com.browntowndev.enclave.application.port.auth.toAccountPresence
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.usecase.inference.BuildXQueryUseCase
import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodec
import com.browntowndev.enclave.core.logging.LoggingPort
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
        private val buildXQueryUseCase: BuildXQueryUseCase,
        private val providedSearchRepository: ProvidedSearchRepository? = null,
        private val authManager: AuthManagerPort,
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
            val isNoAccount =
                authManager.authState.value
                    .toAccountPresence(settings.accountPresenceChoice)
                    .isNoAccount
            if (!settings.xSearchEnabled || isNoAccount) {
                loggingPort.warning(TAG, "X Search tool invoked but X search is disabled in settings")
                throw IllegalStateException("X Search is disabled in settings")
            }

            loggingPort.info(
                TAG,
                "Executing X search tool provider=${request.provider} " +
                    "modelType=${request.modelType} tool=${request.toolName} " +
                    "queryChars=${query.length} sortOrder=${params.sort_order.name}",
            )

            val inputs =
                resolveXSearchInputs(settings, providedSearchRepository)
                    ?: return unavailableProvidedResult(
                        toolName = request.toolName,
                        message = "X search runs through Enclave functions and requires sign-in.",
                    )

            val outcome =
                executeProvidedSearchCall(
                    toolName = request.toolName,
                    tag = TAG,
                    loggingPort = loggingPort,
                    proxyLogPrefix = "Provided X search",
                    networkLogPrefix = "X Search",
                ) {
                    inputs.repository.xSearch(query, params.sort_order.name, inputs.byokCredentialId)
                }
            val resultJson =
                when (outcome) {
                    is ProvidedSearchCallOutcome.Success -> outcome.resultJson
                    is ProvidedSearchCallOutcome.Failure -> return outcome.result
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
