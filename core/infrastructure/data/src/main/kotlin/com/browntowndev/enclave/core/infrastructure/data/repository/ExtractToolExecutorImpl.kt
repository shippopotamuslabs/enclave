package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.auth.AuthManagerPort
import com.browntowndev.enclave.application.port.auth.isNoAccount
import com.browntowndev.enclave.application.port.auth.toAccountPresence
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.AllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.DenyAllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.ExtractedUrlTrackerPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodec
import com.browntowndev.enclave.core.logging.LoggingPort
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
    // ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val loggingPort: LoggingPort,
        private val settingsRepository: SettingsPort,
        private val webSearchSourceDao: WebSearchSourceDao,
        private val eventBus: ToolExecutionEventBus,
        private val extractedUrlTracker: ExtractedUrlTrackerPort,
        private val allowedExtractUrlStore: AllowedExtractUrlStorePort = DenyAllowedExtractUrlStorePort,
        private val providedSearchRepository: ProvidedSearchRepository? = null,
        private val authManager: AuthManagerPort,
    ) : ToolExecutorPort {
        companion object {
            private const val TAG = "ExtractToolExecutor"
        }

        open override suspend fun execute(request: ToolCallRequest): ToolExecutionResult {
            requireSupportedTool(request.toolName)
            val params = ToolArgumentsCodec.decode(request) as WebExtractParams
            val urls = params.urls

            val settings = enabledSearchSettings()

            blockedUrlsResult(request, urls)?.let { return it }

            val extractDepth = params.extract_depth.name
            val format = params.format.name

            emitExtractingEvents(request, urls)

            logExtractExecution(
                request = request,
                settings = settings,
                urls = urls,
                extractDepth = extractDepth,
                format = format,
            )

            val inputs =
                resolveWebSearchInputs(settings, providedSearchRepository)
                    ?: return unavailableProvidedResult(
                        toolName = request.toolName,
                        message = "Web extract runs through Enclave functions and requires sign-in.",
                    )
            val byokCredentialId = inputs.byokCredentialId

            val outcome =
                executeProvidedSearchCall(
                    toolName = request.toolName,
                    tag = TAG,
                    loggingPort = loggingPort,
                    proxyLogPrefix = "Provided extract",
                    networkLogPrefix = "Extract",
                ) {
                    when (settings.searchProvider) {
                        SearchProvider.TAVILY -> {
                            inputs.repository.tavilyExtract(
                                urls = urls,
                                extractDepth = extractDepth,
                                format = format,
                                credentialId = byokCredentialId,
                            )
                        }
                        SearchProvider.EXA -> {
                            inputs.repository.exaExtract(urls = urls, credentialId = byokCredentialId)
                        }
                    }
                }
            val resultJson =
                when (outcome) {
                    is ProvidedSearchCallOutcome.Success -> outcome.resultJson
                    is ProvidedSearchCallOutcome.Failure -> return outcome.result
                }

            return extractSuccessResult(
                request = request,
                urls = urls,
                resultJson = resultJson,
            )
        }

        private fun logExtractExecution(
            request: ToolCallRequest,
            settings: SettingsData,
            urls: List<String>,
            extractDepth: String,
            format: String,
        ) {
            loggingPort.info(
                TAG,
                "Executing extract tool provider=${request.provider} " +
                    "modelType=${request.modelType} tool=${request.toolName} " +
                    "searchProvider=${settings.searchProvider} urls=${urls.size} " +
                    "extractDepth=$extractDepth format=$format",
            )
        }

        private suspend fun enabledSearchSettings(): SettingsData {
            val settings = settingsRepository.settingsFlow.first()
            val isNoAccount =
                authManager.authState.value
                    .toAccountPresence(settings.accountPresenceChoice)
                    .isNoAccount
            if (!settings.searchEnabled || isNoAccount) {
                loggingPort.warning(TAG, "Extract tool invoked but search is disabled in settings")
                throw IllegalStateException("Search is disabled in settings")
            }
            return settings
        }

        private suspend fun extractSuccessResult(
            request: ToolCallRequest,
            urls: List<String>,
            resultJson: String,
        ): ToolExecutionResult {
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
