package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.AllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.DenyAllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodec
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.inference.WebSearchParams
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class SearchToolExecutorImpl
    @Inject
    constructor(
        private val loggingPort: LoggingPort,
        private val settingsRepository: SettingsPort,
        private val tavilySearchRepository: TavilySearchRepository,
        private val exaSearchRepository: ExaSearchRepository,
        private val telemetryEventPort: TelemetryEventPort? = null,
        private val allowedExtractUrlStore: AllowedExtractUrlStorePort = DenyAllowedExtractUrlStorePort,
        private val defaultModelPort: DefaultModelPort? = null,
        private val providedSearchRepository: ProvidedSearchRepository? = null,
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
            if (!settings.searchEnabled) {
                loggingPort.warning(TAG, "Search tool invoked but search is disabled in settings")
                throw IllegalStateException("Search is disabled in settings")
            }

            loggingPort.info(
                TAG,
                "Executing search tool provider=${request.provider} " +
                    "modelType=${request.modelType} tool=${request.toolName} " +
                    "searchProvider=${settings.searchProvider} queryChars=${query.length}",
            )

            val byokKeyPresent =
                when (settings.searchProvider) {
                    SearchProvider.TAVILY -> settings.tavilyKeyPresent
                    SearchProvider.EXA -> settings.exaKeyPresent
                }
            val vaultCredentialId =
                when (settings.searchProvider) {
                    SearchProvider.TAVILY -> settings.tavilyVaultCredentialId
                    SearchProvider.EXA -> settings.exaVaultCredentialId
                }
            val proxySearchRepository = providedSearchRepository
            val route =
                resolveProvidedSearchRoute(
                    defaultModelPort = defaultModelPort,
                    modelType = request.modelType,
                    byokKeyPresent = byokKeyPresent,
                    vaultCredentialId = vaultCredentialId,
                    providedSearchRepository = proxySearchRepository,
                )
            val providedRepository =
                if (route != ProvidedSearchRoute.Direct) proxySearchRepository else null
            val byokCredentialId = route.byokCredentialId(vaultCredentialId)

            val resultJson =
                try {
                    when {
                        providedRepository != null ->
                            when (settings.searchProvider) {
                                SearchProvider.TAVILY -> providedRepository.tavilySearch(query, byokCredentialId)
                                SearchProvider.EXA -> providedRepository.exaSearch(query, byokCredentialId)
                            }

                        else ->
                            when (settings.searchProvider) {
                                SearchProvider.TAVILY -> tavilySearchRepository.search(query)
                                SearchProvider.EXA -> exaSearchRepository.search(query)
                            }
                    }
                } catch (e: ProvidedSearchProxyException) {
                    loggingPort.warning(TAG, "Provided search failed code=${e.code}")
                    telemetryEventPort?.emitToolExecutionOutcome(
                        startedAtMs = startedAtMs,
                        toolName = request.toolName,
                        success = false,
                        severity = TelemetrySeverity.WARNING,
                        errorMessage = e.message,
                        loggingPort = loggingPort,
                    )
                    return ToolExecutionResult(
                        toolName = request.toolName,
                        resultJson = providedProxyErrorJson(e),
                    )
                } catch (e: UpstreamProviderException) {
                    loggingPort.warning(
                        TAG,
                        "Search failed with network error: ${
                            com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
                                .scrub(e.message)
                                .orEmpty()
                        }",
                    )
                    telemetryEventPort?.emitToolExecutionOutcome(
                        startedAtMs = startedAtMs,
                        toolName = request.toolName,
                        success = false,
                        severity = TelemetrySeverity.WARNING,
                        errorMessage = e.message,
                        loggingPort = loggingPort,
                    )
                    return ToolExecutionResult(
                        toolName = request.toolName,
                        resultJson = "{\"success\":false,\"error\":\"Network error: ${e.message}\"}",
                    )
                }

            val resultUrls = extractSearchResultUrls(resultJson)
            if (resultUrls.isNotEmpty()) {
                allowedExtractUrlStore.registerUrls(request.chatId, resultUrls)
            }

            loggingPort.info(
                TAG,
                "Search tool execution complete provider=${request.provider} " +
                    "modelType=${request.modelType} tool=${request.toolName} " +
                    "resultChars=${resultJson.length}",
            )

            telemetryEventPort?.emitToolExecutionOutcome(
                startedAtMs = startedAtMs,
                toolName = request.toolName,
                success = true,
                loggingPort = loggingPort,
            )

            return ToolExecutionResult(
                toolName = request.toolName,
                resultJson = resultJson,
            )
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
