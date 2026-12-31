package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.docgen.DocumentValidationPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.cac.CacCodingToolExecutor
import com.browntowndev.enclave.application.usecase.chat.AnalyzeImageUseCase
import com.browntowndev.enclave.application.usecase.inference.BuildXQueryUseCase
import com.browntowndev.enclave.application.usecase.media.GenerateImageUseCase
import com.browntowndev.enclave.application.usecase.media.GenerateMediaUseCase
import com.browntowndev.enclave.application.usecase.media.GenerateMusicUseCase
import com.browntowndev.enclave.application.usecase.media.GenerateVideoUseCase
import com.browntowndev.enclave.application.usecase.media.LocalStableDiffusionTargetResolver
import com.browntowndev.enclave.application.usecase.media.ResolveAssignedImageGenerationTargetUseCase
import com.browntowndev.enclave.application.usecase.media.ResolveAssignedMediaProviderUseCase
import com.browntowndev.enclave.application.usecase.media.ResolveMediaModelTypeUseCase
import com.browntowndev.enclave.application.usecase.media.SelectLocalImageGenerationBackendUseCase
import com.browntowndev.enclave.core.infrastructure.data.FakeApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.FakeEnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.artifact.ArtifactToolExecutor
import com.browntowndev.enclave.core.infrastructure.data.artifact.SearchArtifactToolExecutor
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeGpuCapability
import com.browntowndev.enclave.core.testing.FakeImageGenerationPort
import com.browntowndev.enclave.core.testing.FakeInferenceFactory
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeMemoriesPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeMusicGenerationPort
import com.browntowndev.enclave.core.testing.FakeQnnModelDirectoryPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeUtilityModelFile
import com.browntowndev.enclave.core.testing.FakeVideoGenerationPort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacExecOutcome
import com.browntowndev.enclave.domain.model.cac.CacProcessInfo
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.StartArtifactParams
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionEvent
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import java.io.IOException
import java.net.SocketTimeoutException
import javax.inject.Provider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

@Tag("slow")
class CompositeToolExecutorTest {
    private lateinit var searchToolExecutor: FakeSearchToolExecutor
    private lateinit var imageInspectToolExecutor: FakeImageInspectToolExecutor
    private lateinit var extractToolExecutor: FakeExtractToolExecutor
    private lateinit var searchChatHistoryToolExecutor: FakeSearchChatHistoryToolExecutor
    private lateinit var searchChatToolExecutor: FakeSearchChatToolExecutor
    private lateinit var getMessageContextToolExecutor: FakeGetMessageContextToolExecutor
    private lateinit var manageMemoriesToolExecutor: FakeManageMemoriesToolExecutor
    private lateinit var artifactToolExecutor: FakeArtifactToolExecutor
    private lateinit var searchArtifactToolExecutor: FakeSearchArtifactToolExecutor
    private lateinit var xSearchToolExecutor: FakeXSearchToolExecutor
    private lateinit var mediaToolExecutor: FakeMediaToolExecutor
    private lateinit var cacSessionPort: FakeCacSessionPort
    private lateinit var cacBindingStore: FakeCacChatBindingStorePort
    private lateinit var cacSettingsPort: FakeSettingsPort
    private lateinit var cacEntitlementPort: FakeEntitlementPort
    private lateinit var telemetry: FakeTelemetry
    private lateinit var eventBus: ToolExecutionEventBus
    private lateinit var compositeToolExecutor: CompositeToolExecutor

    @BeforeEach
    fun setup() {
        val deps = InertDeps(FakeEnclaveDatabase(), FakeApiKeyManager())

        searchToolExecutor = FakeSearchToolExecutor(deps)
        imageInspectToolExecutor = FakeImageInspectToolExecutor(deps)
        extractToolExecutor = FakeExtractToolExecutor(deps)
        searchChatHistoryToolExecutor = FakeSearchChatHistoryToolExecutor(deps)
        searchChatToolExecutor = FakeSearchChatToolExecutor(deps)
        getMessageContextToolExecutor = FakeGetMessageContextToolExecutor(deps)
        manageMemoriesToolExecutor = FakeManageMemoriesToolExecutor(deps)
        artifactToolExecutor = FakeArtifactToolExecutor(deps)
        searchArtifactToolExecutor = FakeSearchArtifactToolExecutor(deps)
        xSearchToolExecutor = FakeXSearchToolExecutor(deps)
        mediaToolExecutor = FakeMediaToolExecutor(deps)
        cacSessionPort = FakeCacSessionPort()
        cacBindingStore = FakeCacChatBindingStorePort()
        cacSettingsPort = FakeSettingsPort()
        cacEntitlementPort = FakeEntitlementPort()
        telemetry = FakeTelemetry()
        eventBus = ToolExecutionEventBus()
        compositeToolExecutor =
            CompositeToolExecutor(
                searchToolExecutor = searchToolExecutor,
                imageInspectToolExecutor = imageInspectToolExecutor,
                extractToolExecutor = extractToolExecutor,
                searchChatHistoryToolExecutor = searchChatHistoryToolExecutor,
                searchChatToolExecutor = searchChatToolExecutor,
                getMessageContextToolExecutor = getMessageContextToolExecutor,
                manageMemoriesToolExecutor = manageMemoriesToolExecutor,
                artifactToolExecutor = artifactToolExecutor,
                searchArtifactToolExecutor = searchArtifactToolExecutor,
                xSearchToolExecutor = xSearchToolExecutor,
                mediaToolExecutor = mediaToolExecutor,
                cacCodingToolExecutor =
                    CacCodingToolExecutor(
                        cacSessionPort = cacSessionPort,
                        bindingStore = cacBindingStore,
                        settingsPort = cacSettingsPort,
                        lifecyclePort = FakeCacSessionLifecyclePort(cacBindingStore),
                        entitlementPort = cacEntitlementPort,
                    ),
                libraryToolExecutor =
                    LibraryToolExecutor(
                        searchLibraryItems =
                            com.browntowndev.enclave.application.usecase.library.SearchLibraryItemsUseCase(
                                com.browntowndev.enclave.core.testing.FakeLibraryItemPort(),
                            ),
                        listRecentLibraryDocuments =
                            com.browntowndev.enclave.application.usecase.library.ListRecentLibraryDocumentsUseCase(
                                com.browntowndev.enclave.core.testing.FakeLibraryItemPort(),
                            ),
                        attachLibraryDocument =
                            com.browntowndev.enclave.application.usecase.library.AttachLibraryDocumentUseCase(
                                com.browntowndev.enclave.core.testing.FakeLibraryItemPort(),
                                com.browntowndev.enclave.core.testing.FakeCloudDocumentExtractor(),
                                com.browntowndev.enclave.core.testing.TestClock(1L),
                            ),
                    ),
                eventBus = eventBus,
                telemetry = telemetry,
            )
    }

    @Test
    fun `execute emits started and finished events for successful execution`() =
        runTest {
            // Given
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    toolName = ToolDefinition.WEB_SEARCH.name,
                    argumentsJson = "{\"query\": \"test\"}",
                    provider = "tavily",
                    modelType = ModelType.DEFAULT,
                )
            val expectedResult = ToolExecutionResult(toolName = request.toolName, resultJson = "{\"status\": \"ok\"}")
            searchToolExecutor.script.nextResult = expectedResult

            // When
            val eventsDeferred = async(start = CoroutineStart.UNDISPATCHED) { eventBus.events.take(2).toList() }
            compositeToolExecutor.execute(request)
            val events = eventsDeferred.await()

            // Then: Started first, then Finished without error, in order
            val started = events[0] as ToolExecutionEvent.Started
            assertEquals(request.toolName, started.toolName)
            assertEquals(listOf(request), searchToolExecutor.script.calls)
            val finished = events[1] as ToolExecutionEvent.Finished
            assertNull(finished.error)
        }

    @Test
    fun `execute emits started and finished with error for failed execution`() =
        runTest {
            // Given
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    toolName = ToolDefinition.WEB_SEARCH.name,
                    argumentsJson = "{\"query\": \"test\"}",
                    provider = "tavily",
                    modelType = ModelType.DEFAULT,
                )
            val errorMessage = "API error"
            searchToolExecutor.script.nextFailure = IOException(errorMessage)

            // When
            val eventsDeferred = async(start = CoroutineStart.UNDISPATCHED) { eventBus.events.take(2).toList() }
            try {
                compositeToolExecutor.execute(request)
            } catch (e: Exception) {
                // Expected
            }
            val events = eventsDeferred.await()

            // Then: Started first, then Finished with the error, in order
            val started = events[0] as ToolExecutionEvent.Started
            assertEquals(request.toolName, started.toolName)
            assertEquals(listOf(request), searchToolExecutor.script.calls)
            val finished = events[1] as ToolExecutionEvent.Finished
            assertEquals(errorMessage, finished.error)
        }

    // ENC-1186 / ENC-1283: an escaping exception emits derived severity for the mapped bounded type.
    @Test
    fun `execute emits error outcome with bounded error type for a tool exception`() =
        runTest {
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    toolName = ToolDefinition.ATTACHED_IMAGE_INSPECT.name,
                    argumentsJson = "{}",
                    provider = "tavily",
                    modelType = ModelType.DEFAULT,
                )
            imageInspectToolExecutor.script.nextFailure = SocketTimeoutException("timed out")

            try {
                compositeToolExecutor.execute(request)
            } catch (e: Exception) {
                // Expected: the exception still propagates after telemetry.
            }

            val outcome = telemetry.emittedEvents.filterIsInstance<ToolOutcome>().single()
            assertFalse(outcome.success)
            assertEquals(TelemetrySeverity.WARNING, outcome.severity)
            assertEquals(OperationErrorType.NETWORK_TIMEOUT, outcome.errorType)
            assertEquals("tavily", outcome.provider?.value)
            assertEquals(ModelType.DEFAULT.name, outcome.modelId?.value)
        }

    // ENC-1186: a soft failure emits WARNING with the code's bounded type.
    @Test
    fun `execute emits warning outcome with bounded error type for a soft failure`() =
        runTest {
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    toolName = ToolDefinition.MANAGE_MEMORIES.name,
                    argumentsJson = "{}",
                    provider = "tavily",
                    modelType = ModelType.DEFAULT,
                )
            manageMemoriesToolExecutor.script.nextResult =
                ToolExecutionResult(
                    toolName = request.toolName,
                    resultJson = """{"error":"cac_unauthorized","message":"Remote coding rejected the app's session."}""",
                )

            compositeToolExecutor.execute(request)

            val outcome = telemetry.emittedEvents.filterIsInstance<ToolOutcome>().single()
            assertFalse(outcome.success)
            assertEquals(TelemetrySeverity.WARNING, outcome.severity)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, outcome.errorType)
        }

    // ENC-1230: media results emit from MediaToolExecutor itself, so the
    // composite result path stays silent to keep exactly one emit.
    @Test
    fun `execute emits no composite outcome for a media soft failure result`() =
        runTest {
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    toolName = ToolDefinition.GENERATE_IMAGE.name,
                    argumentsJson = "{}",
                    provider = "replicate",
                    modelType = ModelType.DEFAULT,
                )
            mediaToolExecutor.script.nextResult =
                ToolExecutionResult(
                    toolName = request.toolName,
                    resultJson = """{"success":false,"error":"No image generation provider assigned"}""",
                )

            compositeToolExecutor.execute(request)

            assertTrue(telemetry.emittedEvents.filterIsInstance<ToolOutcome>().isEmpty())
        }

    // ENC-1230: an exception escaping the media executor still emits once here.
    @Test
    fun `execute emits one composite outcome for a media tool exception`() =
        runTest {
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    toolName = ToolDefinition.GENERATE_VIDEO.name,
                    argumentsJson = "{}",
                    provider = "replicate",
                    modelType = ModelType.DEFAULT,
                )
            mediaToolExecutor.script.nextFailure = IllegalStateException("boom")

            try {
                compositeToolExecutor.execute(request)
            } catch (e: Exception) {
                // Expected: the exception still propagates after telemetry.
            }

            val outcome = telemetry.emittedEvents.filterIsInstance<ToolOutcome>().single()
            assertFalse(outcome.success)
            assertEquals(OperationErrorType.HTTP_5XX, outcome.errorType)
        }

    // ENC-1186: success outcomes stay unchanged (no error type).
    @Test
    fun `execute emits success outcome without error type`() =
        runTest {
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    toolName = ToolDefinition.ATTACHED_IMAGE_INSPECT.name,
                    argumentsJson = "{}",
                    provider = "tavily",
                    modelType = ModelType.DEFAULT,
                )
            imageInspectToolExecutor.script.nextResult =
                ToolExecutionResult(toolName = request.toolName, resultJson = """{"status":"ok"}""")

            compositeToolExecutor.execute(request)

            val outcome = telemetry.emittedEvents.filterIsInstance<ToolOutcome>().single()
            assertTrue(outcome.success)
            assertNull(outcome.errorType)
        }

    @Test
    fun `execute emits decoded start artifact parameters on Started event`() =
        runTest {
            // ENC-686: the banner consumes decoded params from the event, never raw JSON.
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    toolName = ToolDefinition.START_ARTIFACT.name,
                    argumentsJson = """{"title":"My Doc","author":"Ann"}""",
                    provider = "test",
                    modelType = ModelType.DEFAULT,
                )
            artifactToolExecutor.script.nextResult = ToolExecutionResult(toolName = request.toolName, resultJson = "{}")

            val eventsDeferred = async(start = CoroutineStart.UNDISPATCHED) { eventBus.events.take(2).toList() }
            compositeToolExecutor.execute(request)
            val events = eventsDeferred.await()

            val started = events[0] as ToolExecutionEvent.Started
            assertEquals(StartArtifactParams(title = "My Doc", author = "Ann"), started.decodedParameters)
            assertEquals(listOf(request), artifactToolExecutor.script.calls)
        }

    @Test
    fun `execute routes tavily_extract to extractToolExecutor`() =
        runTest {
            // Given
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-456"),
                    userMessageId = MessageId("msg-456"),
                    toolName = ToolDefinition.WEB_EXTRACT.name,
                    argumentsJson = "{\"urls\":[\"https://example.com\"]}",
                    provider = "tavily",
                    modelType = ModelType.DEFAULT,
                )
            val expectedResult = ToolExecutionResult(toolName = request.toolName, resultJson = "{\"status\": \"ok\"}")
            extractToolExecutor.script.nextResult = expectedResult

            // When
            val result = compositeToolExecutor.execute(request)

            // Then
            assertEquals(listOf(request), extractToolExecutor.script.calls)
            assertEquals(expectedResult, result)
        }

    @Test
    fun `execute emits started and finished for tavily_extract`() =
        runTest {
            // Given
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-789"),
                    userMessageId = MessageId("msg-789"),
                    toolName = ToolDefinition.WEB_EXTRACT.name,
                    argumentsJson = "{\"urls\":[\"https://example.com\"]}",
                    provider = "tavily",
                    modelType = ModelType.DEFAULT,
                )
            val expectedResult = ToolExecutionResult(toolName = request.toolName, resultJson = "{\"status\": \"ok\"}")
            extractToolExecutor.script.nextResult = expectedResult

            // When
            val eventsDeferred = async(start = CoroutineStart.UNDISPATCHED) { eventBus.events.take(2).toList() }
            compositeToolExecutor.execute(request)
            val events = eventsDeferred.await()

            // Then
            val started = events[0] as ToolExecutionEvent.Started
            assertEquals(request.toolName, started.toolName)
            assertEquals(listOf(request), extractToolExecutor.script.calls)
            val finished = events[1] as ToolExecutionEvent.Finished
            assertNull(finished.error)
        }

    @Test
    fun `execute routes search_x_recent to xSearchToolExecutor`() =
        runTest {
            // Given
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-xyz"),
                    userMessageId = MessageId("msg-xyz"),
                    toolName = ToolDefinition.X_SEARCH.name,
                    argumentsJson = "{\"query\":\"test\"}",
                    provider = "x",
                    modelType = ModelType.DEFAULT,
                )
            val expectedResult = ToolExecutionResult(toolName = request.toolName, resultJson = "{\"status\": \"success\"}")
            xSearchToolExecutor.script.nextResult = expectedResult

            // When
            val result = compositeToolExecutor.execute(request)

            // Then
            assertEquals(listOf(request), xSearchToolExecutor.script.calls)
            assertEquals(expectedResult, result)
        }

    @Test
    fun `execute routes generate_image to mediaToolExecutor`() =
        runTest {
            // Given
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-media"),
                    userMessageId = MessageId("msg-media"),
                    toolName = ToolDefinition.GENERATE_IMAGE.name,
                    argumentsJson = "{\"prompt\":\"test\"}",
                    provider = "replicate",
                    modelType = ModelType.DEFAULT,
                )
            val expectedResult = ToolExecutionResult(toolName = request.toolName, resultJson = "{\"status\": \"success\"}")
            mediaToolExecutor.script.nextResult = expectedResult

            // When
            val result = compositeToolExecutor.execute(request)

            // Then
            assertEquals(listOf(request), mediaToolExecutor.script.calls)
            assertEquals(expectedResult, result)
        }

    @Test
    fun `all tools in ToolDefinition ALL_TOOLS are supported`() =
        runTest {
            // Setup all executor fakes to handle any request
            val scripts =
                listOf(
                    searchToolExecutor.script,
                    extractToolExecutor.script,
                    imageInspectToolExecutor.script,
                    searchChatHistoryToolExecutor.script,
                    searchChatToolExecutor.script,
                    getMessageContextToolExecutor.script,
                    manageMemoriesToolExecutor.script,
                    artifactToolExecutor.script,
                    xSearchToolExecutor.script,
                    mediaToolExecutor.script,
                )
            scripts.forEach {
                it.nextResult = ToolExecutionResult("any", "{}")
            }

            val codingToolNames =
                setOf(
                    ToolDefinition.START_CODING_SESSION.name,
                    ToolDefinition.STOP_CODING_SESSION.name,
                )

            val routedCodingArgs =
                mapOf(
                    ToolDefinition.RUN_COMMAND.name to "{\"command\": \"ls\"}",
                    ToolDefinition.READ_FILE.name to "{\"path\": \"f.txt\"}",
                    ToolDefinition.WRITE_FILE.name to "{\"path\": \"f.txt\", \"content\": \"x\"}",
                    ToolDefinition.EDIT_FILE.name to "{\"path\": \"f.txt\", \"old_text\": \"a\", \"new_text\": \"b\"}",
                    ToolDefinition.LIST_PROCESSES.name to "{}",
                    ToolDefinition.READ_PROCESS_LOG.name to "{\"process_id\": \"fake-process-1\"}",
                    ToolDefinition.KILL_PROCESS.name to "{\"process_id\": \"fake-process-1\"}",
                    ToolDefinition.CODING_SESSION_STATUS.name to "{}",
                    ToolDefinition.SET_CODING_TODOS.name to "{\"todos\":[\"a\"]}",
                    ToolDefinition.LIST_CODING_ENVIRONMENTS.name to "{}",
                )

            val libraryToolArgs =
                mapOf(
                    ToolDefinition.SEARCH_LIBRARY.name to """{"query":"budget"}""",
                    ToolDefinition.ATTACH_LIBRARY_DOCUMENT.name to """{"item_id":"missing-1"}""",
                )

            val libraryToolMarkers =
                mapOf(
                    ToolDefinition.SEARCH_LIBRARY.name to "\"candidates\"",
                    ToolDefinition.LIST_LIBRARY_DOCUMENTS.name to "\"documents\"",
                    ToolDefinition.ATTACH_LIBRARY_DOCUMENT.name to "\"not_found\"",
                )

            ToolDefinition.ALL_TOOLS.forEach { tool ->
                val request =
                    ToolCallRequest(
                        toolName = tool.name,
                        argumentsJson = routedCodingArgs[tool.name] ?: libraryToolArgs[tool.name] ?: "{}",
                        provider = "test",
                        modelType = ModelType.DEFAULT,
                        chatId = ChatId("chat-1"),
                    )

                if (tool == ToolDefinition.SEARCH_TOOLS) {
                    // The one deliberate exception: tool discovery is intercepted by
                    // the inference host, and the composite executor must refuse it.
                    val thrown =
                        org.junit.jupiter.api.assertThrows<IllegalStateException> {
                            compositeToolExecutor.execute(request)
                        }
                    assertEquals(
                        "tool_discovery_tool must be handled by the inference host, not CompositeToolExecutor",
                        thrown.message,
                    )
                } else if (tool.name in routedCodingArgs) {
                    // Coding tools decode at the composite boundary and delegate to
                    // the CAC use case (ENC-393/394); here CAC is unconfigured, so the
                    // use case soft-fails cac_not_configured without reaching the daemon.
                    val result = compositeToolExecutor.execute(request)
                    assertTrue(
                        result.resultJson.contains("cac_not_configured"),
                        "Tool ${tool.name} should reach the CAC use case and soft-fail unconfigured: ${result.resultJson}",
                    )
                } else if (tool.name in libraryToolMarkers) {
                    // Library tools route to the real executor over an empty
                    // fake library (ENC-1093): each returns its result shape.
                    val result = compositeToolExecutor.execute(request)
                    assertTrue(
                        result.resultJson.contains(libraryToolMarkers.getValue(tool.name)),
                        "Tool ${tool.name} should return its library result shape: ${result.resultJson}",
                    )
                } else if (
                    tool.name in
                    setOf(
                        ToolDefinition.X_GET_THREAD.name,
                        ToolDefinition.X_TRENDING.name,
                        ToolDefinition.X_USER_TWEETS.name,
                        ToolDefinition.X_MENTION_SEARCH.name,
                    )
                ) {
                    // ENC-1165: these X lookups have no Provided function and
                    // soft-fail unsupported at the composite boundary.
                    val result = compositeToolExecutor.execute(request)
                    assertTrue(
                        result.resultJson.contains("\"unsupported\""),
                        "Tool ${tool.name} should soft-fail unsupported: ${result.resultJson}",
                    )
                } else if (tool.name in codingToolNames) {
                    // Start/stop are gate-handled by the inference host (ENC-392/395);
                    // without the gate they soft-fail here. Command/file/process/
                    // status/todos tools route to the CAC use case (ENC-393/394/395).
                    val result = compositeToolExecutor.execute(request)
                    assertTrue(
                        result.resultJson.contains("no_active_coding_session"),
                        "Tool ${tool.name} should soft-fail with no_active_coding_session: ${result.resultJson}",
                    )
                } else {
                    // Every fake returns "{}" (scripted above or by default), so a
                    // supported tool must route and return it. An "Unsupported tool"
                    // failure or any other exception now fails the test instead of
                    // being swallowed.
                    val result = compositeToolExecutor.execute(request)
                    assertEquals("{}", result.resultJson, "Tool ${tool.name} should route to a scripted executor")
                }
            }
        }

    @Test
    fun `run_command routes through codec to cac use case`() =
        runTest {
            cacEntitlementPort.setEntitlementState(
                com.browntowndev.enclave.domain.model.entitlement.EntitlementState
                    .Entitled(),
            )
            cacSettingsPort.seed(
                SettingsData(cacConfig = CacConfig(), cacPasswordPresent = true),
            )
            cacSessionPort.seedState(
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.RUNNING,
                    environment = "default",
                    project = "default",
                    provider = "local",
                ),
            )
            cacBindingStore.upsert(
                CacChatBinding(
                    chatId = "chat-1",
                    sessionId = "session-1",
                    daemonUrl = "https://daemon.example.com",
                    environment = "default",
                    project = "default",
                    status = CacSessionStatus.RUNNING,
                ),
            )
            cacSessionPort.execOutcomes.addLast(CacExecOutcome.Completed(stdout = "hi", stderr = "", exitCode = 0))
            val request =
                ToolCallRequest(
                    toolName = ToolDefinition.RUN_COMMAND.name,
                    argumentsJson = "{\"command\": \"ls\"}",
                    provider = "test",
                    modelType = ModelType.DEFAULT,
                    chatId = ChatId("chat-1"),
                )
            val result = compositeToolExecutor.execute(request)
            assertTrue(result.resultJson.contains("\"exit_code\":0"), result.resultJson)
            assertTrue(result.resultJson.contains("hi"), result.resultJson)
            assertTrue(!result.resultJson.contains("session-1"), result.resultJson)
            assertEquals(listOf("execute"), cacSessionPort.toolCalls)
        }

    @Test
    fun `list_processes routes through codec to cac use case`() =
        runTest {
            cacEntitlementPort.setEntitlementState(
                com.browntowndev.enclave.domain.model.entitlement.EntitlementState
                    .Entitled(),
            )
            cacSettingsPort.seed(
                SettingsData(cacConfig = CacConfig(), cacPasswordPresent = true),
            )
            cacSessionPort.seedState(
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.RUNNING,
                    environment = "default",
                    project = "default",
                    provider = "local",
                    processes =
                        listOf(
                            CacProcessInfo(
                                processId = "fake-process-1",
                                command = "sleep 5",
                                startedAt = "2026-01-01T00:00:00Z",
                            ),
                        ),
                ),
            )
            cacBindingStore.upsert(
                CacChatBinding(
                    chatId = "chat-1",
                    sessionId = "session-1",
                    daemonUrl = "https://daemon.example.com",
                    environment = "default",
                    project = "default",
                    status = CacSessionStatus.RUNNING,
                ),
            )
            val request =
                ToolCallRequest(
                    toolName = ToolDefinition.LIST_PROCESSES.name,
                    argumentsJson = "{}",
                    provider = "test",
                    modelType = ModelType.DEFAULT,
                    chatId = ChatId("chat-1"),
                )
            val result = compositeToolExecutor.execute(request)
            assertTrue(result.resultJson.contains("fake-process-1"), result.resultJson)
            assertTrue(result.resultJson.contains("\"running\":true"), result.resultJson)
            assertTrue(!result.resultJson.contains("session-1"), result.resultJson)
            assertEquals(listOf("listProcesses"), cacSessionPort.toolCalls)
        }

    @Test
    fun `set_coding_todos routes through codec to cac use case and emits telemetry success`() =
        runTest {
            cacEntitlementPort.setEntitlementState(
                com.browntowndev.enclave.domain.model.entitlement.EntitlementState
                    .Entitled(),
            )
            cacSettingsPort.seed(
                SettingsData(cacConfig = CacConfig(), cacPasswordPresent = true),
            )
            cacSessionPort.seedState(
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.RUNNING,
                    environment = "default",
                    project = "default",
                    provider = "local",
                ),
            )
            cacBindingStore.upsert(
                CacChatBinding(
                    chatId = "chat-1",
                    sessionId = "session-1",
                    daemonUrl = "https://daemon.example.com",
                    environment = "default",
                    project = "default",
                    status = CacSessionStatus.RUNNING,
                ),
            )
            val request =
                ToolCallRequest(
                    toolName = ToolDefinition.SET_CODING_TODOS.name,
                    argumentsJson = "{\"todos\":[\"write tests\",\"ship it\"]}",
                    provider = "test",
                    modelType = ModelType.DEFAULT,
                    chatId = ChatId("chat-1"),
                )
            val result = compositeToolExecutor.execute(request)

            assertTrue(result.resultJson.contains("\"ok\":true"), result.resultJson)
            assertTrue(result.resultJson.contains("\"count\":2"), result.resultJson)
            assertTrue(!result.resultJson.contains("session-1"), result.resultJson)
            assertEquals(listOf("setTodos"), cacSessionPort.toolCalls)
            assertEquals(
                listOf("write tests", "ship it"),
                cacSessionPort.getState("session-1").todos.map { it.text },
            )
            val outcome = telemetry.emittedEvents.filterIsInstance<ToolOutcome>().single()
            assertEquals(ToolDefinition.SET_CODING_TODOS.name, outcome.toolName.value)
            assertTrue(outcome.success)
        }

    @Test
    fun `set_coding_todos soft failure emits warning telemetry with the failure code`() =
        runTest {
            cacEntitlementPort.setEntitlementState(
                com.browntowndev.enclave.domain.model.entitlement.EntitlementState
                    .Entitled(),
            )
            cacSettingsPort.seed(
                SettingsData(cacConfig = CacConfig(), cacPasswordPresent = true),
            )
            cacSessionPort.seedState(
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.RUNNING,
                    environment = "default",
                    project = "default",
                    provider = "local",
                ),
            )
            cacBindingStore.upsert(
                CacChatBinding(
                    chatId = "chat-1",
                    sessionId = "session-1",
                    daemonUrl = "https://daemon.example.com",
                    environment = "default",
                    project = "default",
                    status = CacSessionStatus.RUNNING,
                ),
            )
            cacSessionPort.setTodosFailure = CacRemoteException.Unauthorized
            val request =
                ToolCallRequest(
                    toolName = ToolDefinition.SET_CODING_TODOS.name,
                    argumentsJson = "{\"todos\":[\"write tests\"]}",
                    provider = "test",
                    modelType = ModelType.DEFAULT,
                    chatId = ChatId("chat-1"),
                )
            val result = compositeToolExecutor.execute(request)

            assertTrue(result.resultJson.contains("cac_unauthorized"), result.resultJson)
            assertFalse(result.resultJson.contains("session-1"), result.resultJson)
            val outcome = telemetry.emittedEvents.filterIsInstance<ToolOutcome>().single()
            assertEquals(ToolDefinition.SET_CODING_TODOS.name, outcome.toolName.value)
            assertFalse(outcome.success)
            assertEquals(TelemetrySeverity.WARNING, outcome.severity)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, outcome.errorType)
        }

    @Test
    fun `list_coding_environments routes through codec to cac use case without a binding`() =
        runTest {
            cacEntitlementPort.setEntitlementState(
                com.browntowndev.enclave.domain.model.entitlement.EntitlementState
                    .Entitled(),
            )
            cacSettingsPort.seed(
                SettingsData(
                    cacConfig =
                        CacConfig(
                            defaultEnvironment = "stratum",
                            defaultProject = "enclave",
                        ),
                    cacPasswordPresent = true,
                ),
            )
            val request =
                ToolCallRequest(
                    toolName = ToolDefinition.LIST_CODING_ENVIRONMENTS.name,
                    argumentsJson = "{}",
                    provider = "test",
                    modelType = ModelType.DEFAULT,
                    chatId = ChatId("chat-1"),
                )
            val result = compositeToolExecutor.execute(request)
            assertTrue(result.resultJson.contains("\"environments\""), result.resultJson)
            assertTrue(result.resultJson.contains("\"default_environment\":\"stratum\""), result.resultJson)
            assertTrue(result.resultJson.contains("\"default_project\":\"enclave\""), result.resultJson)
            assertTrue(result.resultJson.contains("\"known_projects\":[\"enclave\"]"), result.resultJson)
            assertTrue(result.resultJson.contains("\"project_note\""), result.resultJson)
            assertEquals(listOf("listEnvironments"), cacSessionPort.toolCalls)
        }

    @Test
    fun `SCENARIO_COMPOSITE_EXECUTOR_ROUTING`() =
        runTest {
            // ENC-1165: X thread/trending/user-tweets/mention lookups have no
            // Provided function and soft-fail as unsupported (no direct calls).
            val getThreadRequest =
                ToolCallRequest(toolName = "x_get_thread", argumentsJson = "{}", provider = "x", modelType = ModelType.DEFAULT)
            val trendingRequest = ToolCallRequest(toolName = "x_trending", argumentsJson = "{}", provider = "x", modelType = ModelType.DEFAULT)
            val userTweetsRequest =
                ToolCallRequest(toolName = "x_user_tweets", argumentsJson = "{}", provider = "x", modelType = ModelType.DEFAULT)
            val mentionSearchRequest =
                ToolCallRequest(toolName = "x_mention_search", argumentsJson = "{}", provider = "x", modelType = ModelType.DEFAULT)

            assertTrue(compositeToolExecutor.execute(getThreadRequest).resultJson.contains("\"unsupported\""))
            assertTrue(compositeToolExecutor.execute(trendingRequest).resultJson.contains("\"unsupported\""))
            assertTrue(compositeToolExecutor.execute(userTweetsRequest).resultJson.contains("\"unsupported\""))
            assertTrue(compositeToolExecutor.execute(mentionSearchRequest).resultJson.contains("\"unsupported\""))
        }

    /** Scripted behavior shared by every recording executor fake below. */
    private class ExecutorScript {
        val calls = mutableListOf<ToolCallRequest>()
        var nextResult: ToolExecutionResult = ToolExecutionResult("any", "{}")
        var nextFailure: Throwable? = null

        fun run(request: ToolCallRequest): ToolExecutionResult {
            calls += request
            nextFailure?.let { throw it }
            return nextResult
        }
    }

    /** Inert real collaborators used only to satisfy the executor fakes' super constructors. */
    private class InertDeps(
        database: EnclaveDatabase,
        apiKeyManager: ApiKeyManager,
    ) {
        val settingsRepository = FakeSettingsPort()
        val messageRepository = FakeMessagePort()
        val tavilySearchRepository = TavilySearchRepository()
        val exaSearchRepository = ExaSearchRepository()
        val xSearchRepository = XSearchRepository()
        val webSearchSourceDao = database.webSearchSourceDao()
        val libraryItemDao = database.libraryItemDao()
        val artifactBlockEmbeddingDao = database.artifactBlockEmbeddingDao()
        val embeddingDao = database.embeddingDao()
        val healer = testSensitiveSelfHealer(FakeLocalDataEncryptionService())
        val toolExecutionEventBus = ToolExecutionEventBus()
        val analyzeImageUseCase =
            AnalyzeImageUseCase(
                inferenceFactoryProvider = Provider { FakeInferenceFactory() },
                ioDispatcher = Dispatchers.IO,
            )
        val generateMediaUseCase: GenerateMediaUseCase

        init {
            val defaultModelRepository = FakeDefaultModelPort()
            val mediaProviderRepository = FakeMediaProviderPort()
            val resolveMediaModelTypeUseCase = ResolveMediaModelTypeUseCase()
            val resolveAssignedImageGenerationTargetUseCase =
                ResolveAssignedImageGenerationTargetUseCase(
                    defaultModelRepository = defaultModelRepository,
                    mediaProviderRepository = mediaProviderRepository,
                    localStableDiffusionTargetResolver =
                        LocalStableDiffusionTargetResolver(
                            localModelRepository = FakeLocalModelPort(),
                            utilityModelFilePort = FakeUtilityModelFile(),
                            gpuCapabilityPort = FakeGpuCapability(),
                            capabilityPort = FakeLocalImageGenerationCapability(),
                            selectBackend = SelectLocalImageGenerationBackendUseCase(),
                            qnnModelDirectoryPort = FakeQnnModelDirectoryPort(),
                        ),
                )
            generateMediaUseCase =
                GenerateMediaUseCase(
                    generateImageUseCase =
                        GenerateImageUseCase(
                            resolveMediaModelTypeUseCase = resolveMediaModelTypeUseCase,
                            resolveAssignedImageGenerationTargetUseCase = resolveAssignedImageGenerationTargetUseCase,
                            imageGenerationPort = FakeImageGenerationPort(),
                        ),
                    generateVideoUseCase =
                        GenerateVideoUseCase(
                            resolveMediaModelTypeUseCase = resolveMediaModelTypeUseCase,
                            resolveAssignedMediaProviderUseCase =
                                ResolveAssignedMediaProviderUseCase(
                                    defaultModelRepository = defaultModelRepository,
                                    mediaProviderRepository = mediaProviderRepository,
                                ),
                            videoGenerationPort = FakeVideoGenerationPort(),
                        ),
                    generateMusicUseCase =
                        GenerateMusicUseCase(
                            defaultModelRepository = defaultModelRepository,
                            mediaProviderRepository = mediaProviderRepository,
                            musicGenerationPort = FakeMusicGenerationPort(),
                        ),
                    resolveMediaModelTypeUseCase = resolveMediaModelTypeUseCase,
                    resolveAssignedImageGenerationTargetUseCase = resolveAssignedImageGenerationTargetUseCase,
                    studioRepository = FakeStudioPort(),
                    clock = TestClock(),
                )
        }
    }

    private class PassThroughDocumentValidation : DocumentValidationPort {
        override fun validate(json: String): Result<Unit> = Result.success(Unit)

        override fun validateStartArtifactArgs(json: String): Result<Unit> = Result.success(Unit)

        override fun validateAppendBlocksArgs(json: String): Result<Unit> = Result.success(Unit)
    }

    private class FakeSearchToolExecutor(
        deps: InertDeps,
    ) : SearchToolExecutorImpl(
            settingsRepository = deps.settingsRepository,
            telemetry = null,
            authManager = FakeAuthManager(AuthState.Authenticated(UserProfile("uid", null, null, null))),
        ) {
        val script = ExecutorScript()

        override suspend fun execute(request: ToolCallRequest): ToolExecutionResult = script.run(request)
    }

    private class FakeExtractToolExecutor(
        deps: InertDeps,
    ) : ExtractToolExecutorImpl(
            settingsRepository = deps.settingsRepository,
            webSearchSourceDao = deps.webSearchSourceDao,
            eventBus = deps.toolExecutionEventBus,
            extractedUrlTracker = FakeExtractedUrlTracker(),
            authManager = FakeAuthManager(AuthState.Authenticated(UserProfile("uid", null, null, null))),
        ) {
        val script = ExecutorScript()

        override suspend fun execute(request: ToolCallRequest): ToolExecutionResult = script.run(request)
    }

    private class FakeImageInspectToolExecutor(
        deps: InertDeps,
    ) : ImageInspectToolExecutor(
            messageRepository = deps.messageRepository,
            analyzeImageUseCase = deps.analyzeImageUseCase,
        ) {
        val script = ExecutorScript()

        override suspend fun execute(request: ToolCallRequest): ToolExecutionResult = script.run(request)
    }

    private class FakeSearchChatHistoryToolExecutor(
        deps: InertDeps,
    ) : SearchChatHistoryToolExecutor(
            messageRepository = deps.messageRepository,
            chatRepository = FakeChatPort(),
            embeddingEngine = FakeEmbeddingEngine(),
        ) {
        val script = ExecutorScript()

        override suspend fun execute(request: ToolCallRequest): ToolExecutionResult = script.run(request)
    }

    private class FakeSearchChatToolExecutor(
        deps: InertDeps,
    ) : SearchChatToolExecutor(
            messageRepository = deps.messageRepository,
            embeddingEngine = FakeEmbeddingEngine(),
        ) {
        val script = ExecutorScript()

        override suspend fun execute(request: ToolCallRequest): ToolExecutionResult = script.run(request)
    }

    private class FakeGetMessageContextToolExecutor(
        deps: InertDeps,
    ) : GetMessageContextToolExecutor(
            messageRepository = deps.messageRepository,
        ) {
        val script = ExecutorScript()

        override suspend fun execute(request: ToolCallRequest): ToolExecutionResult = script.run(request)
    }

    private class FakeManageMemoriesToolExecutor(
        deps: InertDeps,
    ) : ManageMemoriesToolExecutor(
            memoriesRepository = FakeMemoriesPort(),
            embeddingEnginePort = FakeEmbeddingEngine(),
        ) {
        val script = ExecutorScript()

        override suspend fun execute(request: ToolCallRequest): ToolExecutionResult = script.run(request)
    }

    private class FakeArtifactToolExecutor(
        deps: InertDeps,
    ) : ArtifactToolExecutor(
            libraryItemDao = deps.libraryItemDao,
            artifactBlockEmbeddingDao = deps.artifactBlockEmbeddingDao,
            embeddingDao = deps.embeddingDao,
            embeddingEngine = FakeEmbeddingEngine(),
            documentValidation = PassThroughDocumentValidation(),
            healer = deps.healer,
            externalScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        ) {
        val script = ExecutorScript()

        override suspend fun execute(request: ToolCallRequest): ToolExecutionResult = script.run(request)
    }

    private class FakeSearchArtifactToolExecutor(
        deps: InertDeps,
    ) : SearchArtifactToolExecutor(
            libraryItemDao = deps.libraryItemDao,
            artifactBlockEmbeddingDao = deps.artifactBlockEmbeddingDao,
            embeddingEngine = FakeEmbeddingEngine(),
            healer = deps.healer,
        ) {
        val script = ExecutorScript()

        override suspend fun execute(request: ToolCallRequest): ToolExecutionResult = script.run(request)
    }

    private class FakeXSearchToolExecutor(
        deps: InertDeps,
    ) : XSearchToolExecutorImpl(
            settingsRepository = deps.settingsRepository,
            buildXQueryUseCase = BuildXQueryUseCase(),
            authManager = FakeAuthManager(AuthState.Authenticated(UserProfile("uid", null, null, null))),
        ) {
        val script = ExecutorScript()

        override suspend fun execute(request: ToolCallRequest): ToolExecutionResult = script.run(request)
    }

    private class FakeMediaToolExecutor(
        deps: InertDeps,
    ) : MediaToolExecutor(
            generateMediaUseCase = deps.generateMediaUseCase,
        ) {
        val script = ExecutorScript()

        override suspend fun execute(request: ToolCallRequest): ToolExecutionResult = script.run(request)
    }
}
