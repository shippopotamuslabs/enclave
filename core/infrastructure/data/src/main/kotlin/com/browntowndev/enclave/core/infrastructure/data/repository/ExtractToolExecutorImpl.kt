package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.AllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.DenyAllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.ExtractedUrlTrackerPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodec
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionEvent
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.inference.WebExtractParams
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class ExtractToolExecutorImpl
    @Inject
    constructor(
        private val loggingPort: LoggingPort,
        private val settingsRepository: SettingsPort,
        private val tavilySearchRepository: TavilySearchRepository,
        private val exaSearchRepository: ExaSearchRepository,
        private val webSearchSourceDao: WebSearchSourceDao,
        private val eventBus: ToolExecutionEventBus,
        private val extractedUrlTracker: ExtractedUrlTrackerPort,
        private val allowedExtractUrlStore: AllowedExtractUrlStorePort = DenyAllowedExtractUrlStorePort,
        private val defaultModelPort: DefaultModelPort? = null,
        private val providedSearchRepository: ProvidedSearchRepository? = null,
    ) : ToolExecutorPort {
        companion object {
            private const val TAG = "ExtractToolExecutor"
        }

        open override suspend fun execute(request: ToolCallRequest): ToolExecutionResult {
            requireSupportedTool(request.toolName)
            val params = ToolArgumentsCodec.decode(request) as WebExtractParams
            val urls = params.urls

            val settings = settingsRepository.settingsFlow.first()
            if (!settings.searchEnabled) {
                loggingPort.warning(TAG, "Extract tool invoked but search is disabled in settings")
                throw IllegalStateException("Search is disabled in settings")
            }

            blockedUrlsResult(request, urls)?.let { return it }

            val extractDepth = params.extract_depth.name
            val format = params.format.name

            emitExtractingEvents(request, urls)

            loggingPort.info(
                TAG,
                "Executing extract tool provider=${request.provider} " +
                    "modelType=${request.modelType} tool=${request.toolName} " +
                    "searchProvider=${settings.searchProvider} urls=${urls.size} " +
                    "extractDepth=$extractDepth format=$format",
            )

            val resultJson =
                try {
                    dispatchExtract(
                        request = request,
                        settings = settings,
                        urls = urls,
                        extractDepth = extractDepth,
                        format = format,
                    )
                } catch (e: ProvidedSearchProxyException) {
                    loggingPort.warning(TAG, "Provided extract failed code=${e.code}")
                    return ToolExecutionResult(
                        toolName = request.toolName,
                        resultJson = providedProxyErrorJson(e),
                    )
                } catch (e: UpstreamProviderException) {
                    loggingPort.warning(TAG, "Extract failed with network error: ${e.message}")
                    return ToolExecutionResult(
                        toolName = request.toolName,
                        resultJson = "{\"success\":false,\"error\":\"Network error: ${e.message}\"}",
                    )
                }

            markUrlsExtracted(urls)

            loggingPort.info(
                TAG,
                "Extract tool execution complete provider=${request.provider} " +
                    "modelType=${request.modelType} tool=${request.toolName} " +
                    "resultChars=${resultJson.length}",
            )

            return ToolExecutionResult(
                toolName = request.toolName,
                resultJson = resultJson,
            )
        }

        private suspend fun blockedUrlsResult(
            request: ToolCallRequest,
            urls: List<String>,
        ): ToolExecutionResult? {
            val disallowedUrls = urls.filterNot { allowedExtractUrlStore.isAllowed(request.chatId, it) }
            if (disallowedUrls.isEmpty()) return null
            loggingPort.warning(TAG, "Blocked web_extract for ${disallowedUrls.size} unapproved URL(s)")
            return ToolExecutionResult(
                toolName = request.toolName,
                resultJson =
                    buildJsonObject {
                        put("error", "url_not_allowed")
                        put(
                            "message",
                            "web_extract only accepts URLs explicitly provided by the user or returned by web_search in this session.",
                        )
                        put("blocked_count", disallowedUrls.size)
                    }.toString(),
            )
        }

        private suspend fun emitExtractingEvents(
            request: ToolCallRequest,
            urls: List<String>,
        ) {
            for (url in urls) {
                eventBus.emit(
                    ToolExecutionEvent.Extracting(
                        eventId = UUID.randomUUID().toString(),
                        url = url,
                        chatId = request.chatId,
                        userMessageId = request.userMessageId,
                    ),
                )
            }
        }

        private suspend fun dispatchExtract(
            request: ToolCallRequest,
            settings: com.browntowndev.enclave.application.port.repository.SettingsData,
            urls: List<String>,
            extractDepth: String,
            format: String,
        ): String {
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
            val byokCredentialId = route.byokCredentialId(vaultCredentialId)
            val providedRepository =
                if (route != ProvidedSearchRoute.Direct) proxySearchRepository else null
            return if (providedRepository != null) {
                extractViaProvided(
                    providedRepository = providedRepository,
                    searchProvider = settings.searchProvider,
                    urls = urls,
                    extractDepth = extractDepth,
                    format = format,
                    credentialId = byokCredentialId,
                )
            } else {
                extractViaDirect(
                    searchProvider = settings.searchProvider,
                    urls = urls,
                    extractDepth = extractDepth,
                    format = format,
                )
            }
        }

        private suspend fun extractViaProvided(
            providedRepository: ProvidedSearchRepository,
            searchProvider: SearchProvider,
            urls: List<String>,
            extractDepth: String,
            format: String,
            credentialId: String?,
        ): String =
            when (searchProvider) {
                SearchProvider.TAVILY -> {
                    providedRepository.tavilyExtract(
                        urls = urls,
                        extractDepth = extractDepth,
                        format = format,
                        credentialId = credentialId,
                    )
                }
                SearchProvider.EXA -> {
                    providedRepository.exaExtract(urls = urls, credentialId = credentialId)
                }
            }

        private suspend fun extractViaDirect(
            searchProvider: SearchProvider,
            urls: List<String>,
            extractDepth: String,
            format: String,
        ): String =
            when (searchProvider) {
                SearchProvider.TAVILY -> {
                    tavilySearchRepository.extract(
                        urls = urls,
                        extractDepth = extractDepth,
                        format = format,
                    )
                }
                SearchProvider.EXA -> {
                    exaSearchRepository.extract(urls = urls)
                }
            }

        private suspend fun markUrlsExtracted(urls: List<String>) {
            for (url in urls) {
                try {
                    webSearchSourceDao.markExtracted(url)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    loggingPort.warning(TAG, "Failed to mark source as extracted for url=$url: ${e.message}")
                }
                extractedUrlTracker.add(url)
            }
        }

        private fun requireSupportedTool(toolName: String) {
            require(toolName == ToolDefinition.WEB_EXTRACT.name) {
                "Unsupported tool: $toolName"
            }
        }
    }
