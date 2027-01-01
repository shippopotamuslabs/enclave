package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.auth.AuthManagerPort
import com.browntowndev.enclave.application.port.auth.isNoAccount
import com.browntowndev.enclave.application.port.auth.toAccountPresence
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.AllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.DenyAllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodec
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.inference.WebSearchParams
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

private class SearchOutcomeContext(
    val request: ToolCallRequest,
    val settings: SettingsData,
    val inputs: ProvidedSearchInputs,
)

@Singleton
open class SearchToolExecutorImpl
    @Inject
    constructor(
        private val settingsRepository: SettingsPort,
        private val telemetry: Telemetry? = null,
        private val allowedExtractUrlStore: AllowedExtractUrlStorePort = DenyAllowedExtractUrlStorePort,
        private val providedSearchRepository: ProvidedSearchRepository? = null,
        private val authManager: AuthManagerPort,
    ) : ToolExecutorPort {
        companion object {
            private const val TAG = "SearchToolExecutor"
        }

        open override suspend fun execute(request: ToolCallRequest): ToolExecutionResult {
            val startedAtMs = System.currentTimeMillis()
            requireSupportedTool(request.toolName)
            val params = ToolArgumentsCodec.decode(request) as WebSearchParams
            val query = params.query.trim()

            if (query.isEmpty()) {
                require(false) { "Tool argument 'query' is required" }
            }

            val settings = settingsRepository.settingsFlow.first()
            requireSearchEnabled(settings)

            DebugLog.i(
                TAG,
                "Executing search tool provider=${request.provider} " +
                    "modelType=${request.modelType} tool=${request.toolName} " +
                    "searchProvider=${settings.searchProvider} queryChars=${query.length}",
            )

            val inputs = resolveWebSearchInputs(settings, providedSearchRepository)
            if (inputs == null) {
                emitSearchFailureOutcome(
                    request = request,
                    startedAtMs = startedAtMs,
                    errorType =
                        providedSearchProxyErrorType(
                            ProvidedSearchProxyException.CODE_UNAUTHENTICATED,
                        ),
                )
                return unavailableProvidedResult(
                    toolName = request.toolName,
                    message = "Web search runs through Enclave functions and requires sign-in.",
                )
            }
            val byokCredentialId = inputs.byokCredentialId

            val outcome =
                executeSearchOutcome(
                    context =
                        SearchOutcomeContext(
                            request = request,
                            settings = settings,
                            inputs = inputs,
                        ),
                    query = query,
                    byokCredentialId = byokCredentialId,
                    startedAtMs = startedAtMs,
                )
            val resultJson =
                when (outcome) {
                    is ProvidedSearchCallOutcome.Success -> outcome.resultJson
                    is ProvidedSearchCallOutcome.Failure -> return outcome.result
                }

            return searchSuccessResult(
                request = request,
                resultJson = resultJson,
                startedAtMs = startedAtMs,
            )
        }

        private suspend fun executeSearchOutcome(
            context: SearchOutcomeContext,
            query: String,
            byokCredentialId: String?,
            startedAtMs: Long,
        ): ProvidedSearchCallOutcome =
            executeProvidedSearchCall(
                toolName = context.request.toolName,
                logging =
                    ProvidedSearchCallLogging(
                        tag = TAG,
                        proxyLogPrefix = "Provided search",
                        networkLogPrefix = "Search",
                    ),
                onFailure = { _, errorType ->
                    emitSearchFailureOutcome(
                        request = context.request,
                        startedAtMs = startedAtMs,
                        errorType = errorType,
                    )
                },
            ) {
                when (context.settings.searchProvider) {
                    SearchProvider.TAVILY -> context.inputs.repository.tavilySearch(query, byokCredentialId)
                    SearchProvider.EXA -> context.inputs.repository.exaSearch(query, byokCredentialId)
                }
            }

        private suspend fun emitSearchFailureOutcome(
            request: ToolCallRequest,
            startedAtMs: Long,
            errorType: OperationErrorType,
        ) {
            telemetry?.emitToolExecutionOutcome(
                startedAtMs = startedAtMs,
                toolName = request.toolName,
                success = false,
                provider = request.provider,
                modelId = request.modelId ?: request.modelType.name,
                errorType = errorType,
            )
        }

        private suspend fun searchSuccessResult(
            request: ToolCallRequest,
            resultJson: String,
            startedAtMs: Long,
        ): ToolExecutionResult {
            registerResultUrls(request = request, resultJson = resultJson)

            DebugLog.i(
                TAG,
                "Search tool execution complete provider=${request.provider} " +
                    "modelType=${request.modelType} tool=${request.toolName} " +
                    "resultChars=${resultJson.length}",
            )

            telemetry?.emitToolExecutionOutcome(
                startedAtMs = startedAtMs,
                toolName = request.toolName,
                success = true,
            )

            return ToolExecutionResult(
                toolName = request.toolName,
                resultJson = resultJson,
            )
        }

        private fun requireSearchEnabled(settings: SettingsData) {
            val isNoAccount =
                authManager.authState.value
                    .toAccountPresence(settings.accountPresenceChoice)
                    .isNoAccount
            if (!settings.searchEnabled || isNoAccount) {
                throw IllegalStateException("Search is disabled in settings")
            }
        }

        private fun registerResultUrls(
            request: ToolCallRequest,
            resultJson: String,
        ) {
            val resultUrls = extractSearchResultUrls(resultJson)
            if (resultUrls.isNotEmpty()) {
                allowedExtractUrlStore.registerUrls(request.chatId, resultUrls)
            }
        }

        private fun extractSearchResultUrls(resultJson: String): List<String> =
            runCatching {
                val root = Json.parseToJsonElement(resultJson) as? JsonObject ?: return@runCatching emptyList()
                val items = (root["results"] ?: root["data"])?.jsonArray ?: return@runCatching emptyList()
                items.mapNotNull { item ->
                    (item as? JsonObject)
                        ?.get("url")
                        ?.jsonPrimitive
                        ?.contentOrNull
                        ?.takeIf { it.isNotBlank() }
                }
            }.getOrDefault(emptyList())

        private fun requireSupportedTool(toolName: String) {
            require(toolName == ToolDefinition.WEB_SEARCH.name) {
                "Unsupported tool: $toolName"
            }
        }
    }
