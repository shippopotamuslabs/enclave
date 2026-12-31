package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.application.usecase.chat.TurnSession
import com.browntowndev.enclave.application.usecase.chat.TurnSessionFactory
import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.application.usecase.chat.degradedHandoffs
import com.browntowndev.enclave.application.usecase.chat.pendingSteer
import com.browntowndev.enclave.application.usecase.chat.pendingSteers
import com.browntowndev.enclave.application.usecase.chat.retractQueuedSteer
import com.browntowndev.enclave.application.usecase.chat.sessionSteerMessages
import com.browntowndev.enclave.application.usecase.chat.submitSteer
import com.browntowndev.enclave.application.util.FakeToolEnvelopeParserPort
import com.browntowndev.enclave.application.util.FakeToolStreamGatePort
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeCommittedInferenceTranscriptPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.GenerationEvent
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val STEER_VERBATIM = "line one\nplease keep this"
private const val SECOND_STEER_VERBATIM = "second line\nplease also keep this"

class LlamaInferenceServiceImplTest {
    private val sessionManager = FakeLlamaChatSessionManager()
    private val localModelRepository = FakeLocalModelPort()
    private val activeModelProvider = FakeActiveModelProvider()

    private val engineFake: FakeLlamaEnginePort get() = sessionManager.engineFake

    @BeforeEach
    fun setup() {
        activeModelProvider.configuration =
            ActiveModelConfiguration(
                id = LocalModelConfigurationId("7"),
                isLocal = true,
                name = "Llama Fast",
                modelId = "7",
                systemPrompt = "You are a helpful assistant.",
                reasoningEffort = null,
                temperature = 0.7,
                topK = 40,
                topP = 0.9,
                maxTokens = 512,
                minP = 0.0,
                repetitionPenalty = 1.1,
                contextWindow = 4096,
                thinkingEnabled = false,
            )
        registerAsset(
            LocalModelAsset(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("99"),
                        huggingFaceModelName = "test/llama",
                        remoteFileName = "model.gguf",
                        localFileName = "model.gguf",
                        sha256 = "abc123",
                        sizeInBytes = 1024L,
                        modelFileFormat = ModelFileFormat.GGUF,
                    ),
                configurations = emptyList(),
            ),
            configId = "7",
        )
    }

    @Test
    fun `sendPrompt forwards imageUris to llama generation options`() =
        runTest {
            activeModelProvider.configurationsByType[ModelType.VISION] =
                ActiveModelConfiguration(
                    id = LocalModelConfigurationId("9"),
                    isLocal = true,
                    name = "Llama Vision",
                    modelId = "9",
                    systemPrompt = "You describe images.",
                    reasoningEffort = null,
                    temperature = 0.7,
                    topK = 40,
                    topP = 0.9,
                    maxTokens = 512,
                    minP = 0.0,
                    repetitionPenalty = 1.1,
                    contextWindow = 4096,
                    thinkingEnabled = false,
                )
            registerAsset(
                LocalModelAsset(
                    metadata =
                        LocalModelMetadata(
                            id = LocalModelId("199"),
                            huggingFaceModelName = "test/llama-vision",
                            remoteFileName = "model.gguf",
                            localFileName = "model.gguf",
                            sha256 = "abc123",
                            sizeInBytes = 1024L,
                            modelFileFormat = ModelFileFormat.GGUF,
                            isMultimodal = true,
                            mmprojLocalFileName = "mmproj.gguf",
                        ),
                    configurations = emptyList(),
                ),
                configId = "9",
            )
            engineFake.generateWithOptionsResult =
                flowOf(
                    GenerationEvent.Completed("Detailed image description"),
                )

            val service = createService(ModelType.VISION)

            service
                .sendPrompt(
                    prompt = "Describe this image in detail",
                    options =
                        GenerationOptions(
                            reasoningBudget = 0,
                            modelType = ModelType.VISION,
                            imageUris = listOf("file:///tmp/cat.jpg"),
                            modelId = "9",
                        ),
                    closeConversation = false,
                ).toList()

            val call = engineFake.generateWithOptionsCalls.single()
            assertEquals(listOf("file:///tmp/cat.jpg"), call.options.imageUris)
        }

    @Test
    fun `sendPrompt returns typed error when vision capable gguf model is missing mmproj`() =
        runTest {
            activeModelProvider.configurationsByType[ModelType.VISION] =
                ActiveModelConfiguration(
                    id = LocalModelConfigurationId("9"),
                    isLocal = true,
                    name = "Llama Vision",
                    modelId = "9",
                    systemPrompt = "You describe images.",
                    reasoningEffort = null,
                    temperature = 0.7,
                    topK = 40,
                    topP = 0.9,
                    maxTokens = 512,
                    minP = 0.0,
                    repetitionPenalty = 1.1,
                    contextWindow = 4096,
                    thinkingEnabled = false,
                )
            registerAsset(
                LocalModelAsset(
                    metadata =
                        LocalModelMetadata(
                            id = LocalModelId("199"),
                            huggingFaceModelName = "test/llama-vision",
                            remoteFileName = "model.gguf",
                            localFileName = "model.gguf",
                            sha256 = "abc123",
                            sizeInBytes = 1024L,
                            modelFileFormat = ModelFileFormat.GGUF,
                            isMultimodal = true,
                        ),
                    configurations = emptyList(),
                ),
                configId = "9",
            )

            val service = createService(ModelType.VISION)
            val events =
                service
                    .sendPrompt(
                        prompt = "Describe this image in detail",
                        options =
                            GenerationOptions(
                                reasoningBudget = 0,
                                modelType = ModelType.VISION,
                                imageUris = listOf("file:///tmp/cat.jpg"),
                                modelId = "9",
                            ),
                        closeConversation = false,
                    ).toList()

            val error = events.filterIsInstance<InferenceEvent.Error>().single()
            assertTrue(error.cause is IllegalStateException)
            assertEquals("Vision-capable GGUF model requires an mmproj companion file.", error.cause.message)
        }

    @Test
    fun `completeSingleTurn emits engine loading before processing on cold load`() =
        runTest {
            engineFake.generateWithOptionsResult =
                flowOf(
                    GenerationEvent.Completed("Assistant text"),
                )
            val lifecycleEvents = mutableListOf<InferenceEvent>()
            val service = createService(ModelType.DEFAULT)

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(id = "u1", role = Role.USER, content = "Hi!", metadataJson = "null"),
                    ),
                systemPrompt = "System",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 2048, modelType = ModelType.DEFAULT),
                onLifecycleEvent = { lifecycleEvents += it },
            )

            val loadingIndex = lifecycleEvents.indexOfFirst { it is InferenceEvent.EngineLoading }
            val processingIndex = lifecycleEvents.indexOfFirst { it is InferenceEvent.Processing }
            assertTrue(loadingIndex >= 0)
            assertTrue(processingIndex >= 0)
            assertTrue(loadingIndex < processingIndex)
        }

    @Test
    fun `completeSingleTurn streams visible response tokens incrementally`() =
        runTest {
            engineFake.generateWithOptionsResult =
                flow {
                    emit(GenerationEvent.Token("<think>reasoning</think>"))
                    emit(GenerationEvent.Token("Hello"))
                    emit(GenerationEvent.Token(" world"))
                    emit(
                        GenerationEvent.Completed(
                            fullText = "<think>reasoning</think>Hello world",
                            promptTokens = 4,
                            generatedTokens = 6,
                            prefixReusedTokens = 0,
                        ),
                    )
                }
            val thinkingTokens = mutableListOf<String>()
            val textTokens = mutableListOf<String>()
            val service = createService(ModelType.DEFAULT)

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(id = "u1", role = Role.USER, content = "Hi!", metadataJson = "null"),
                    ),
                systemPrompt = "System",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = { textTokens += it },
                onThinkingToken = { thinkingTokens += it },
                options = GenerationOptions(reasoningBudget = 2048, modelType = ModelType.DEFAULT),
            )

            assertEquals(listOf("reasoning"), thinkingTokens)
            assertEquals(listOf("Hello", " world"), textTokens)
            assertEquals("99", service.resolvedModelId)
            assertEquals("local", service.telemetryProvider)
        }

    @Test
    fun `completeSingleTurn maps agent tool budget sidecar to system role not assistant`() =
        runTest {
            engineFake.generateWithOptionsResult =
                flowOf(
                    GenerationEvent.Completed("Assistant text"),
                )
            val service = createService(ModelType.DEFAULT)
            val budgetContent =
                "<system_context>\nTool budget: 3/50 used (47 remaining). Tools enabled.\n</system_context>"

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(id = "u1", role = Role.USER, content = "Question", metadataJson = "null"),
                        AgentLoopMessage(
                            id = "budget",
                            role = Role.ASSISTANT,
                            content = budgetContent,
                            metadataJson = """{"agent_tool_budget":true}""",
                        ),
                    ),
                systemPrompt = "System",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0, modelType = ModelType.DEFAULT),
            )

            assertTrue(engineFake.setHistoryCalls.isNotEmpty())
            val history = engineFake.setHistoryCalls.last()
            assertEquals(2, history.size)
            assertEquals(Role.USER, history[0].role)
            assertEquals(Role.SYSTEM, history[1].role)
            assertEquals(budgetContent, history[1].content)
            assertEquals(false, history[1].content.contains(""""_agent""""))
        }

    @Test
    fun `completeSingleTurn rebuilds session history from Rust messages`() =
        runTest {
            engineFake.generateWithOptionsResult =
                flowOf(
                    GenerationEvent.Completed("Assistant text"),
                )
            val service = createService(ModelType.DEFAULT)

            val result =
                service.completeSingleTurn(
                    sessionMessages =
                        listOf(
                            AgentLoopMessage(id = "u1", role = Role.USER, content = "Question", metadataJson = "null"),
                            AgentLoopMessage(id = "a1", role = Role.ASSISTANT, content = "Prior answer", metadataJson = "null"),
                        ),
                    systemPrompt = "System",
                    availableTools = emptyList(),
                    allowToolCall = false,
                    onTextToken = {},
                    onThinkingToken = {},
                    options = GenerationOptions(reasoningBudget = 0, modelType = ModelType.DEFAULT),
                )

            assertTrue(engineFake.setHistoryCalls.isNotEmpty())
            assertEquals(
                listOf(
                    ChatMessage(Role.USER, "Question"),
                    ChatMessage(Role.ASSISTANT, "Prior answer"),
                ),
                engineFake.setHistoryCalls.last(),
            )
            assertEquals(AgentFinishReason.Stop, result.finishReason)
            assertEquals("Assistant text", result.assistantText)
        }

    @Test
    fun `completeSingleTurn enables continuation only for a valid append-only transcript`() =
        runTest {
            engineFake.generateWithOptionsResult = flowOf(GenerationEvent.Completed("Assistant text"))
            val service = createService(ModelType.DEFAULT)
            val baseOptions = GenerationOptions(reasoningBudget = 0, modelType = ModelType.DEFAULT, transcriptRevision = 1L)
            val transcripts =
                (1..7).map { count ->
                    (1..count).map { index ->
                        AgentLoopMessage(id = "m$index", role = Role.USER, content = "message $index")
                    }
                }

            service.completeTurnForTest(transcripts[0], "System A", baseOptions)
            service.completeTurnForTest(transcripts[1], "System A", baseOptions)
            service.completeTurnForTest(transcripts[2], "System A", baseOptions.copy(transcriptRevision = 2L))
            service.completeTurnForTest(transcripts[3], "System B", baseOptions.copy(transcriptRevision = 2L))
            service.completeTurnForTest(transcripts[4], "System B", baseOptions.copy(transcriptRevision = 2L))
            service.clearAppendOnlyOnRustCompactionBoundary()
            service.completeTurnForTest(transcripts[5], "System B", baseOptions.copy(transcriptRevision = 2L))
            service.completeTurnForTest(
                transcripts[6],
                "System B",
                baseOptions.copy(reasoningBudget = 1, transcriptRevision = 2L),
            )
            service.completeTurnForTest(
                listOf(AgentLoopMessage(id = "rewritten", role = Role.USER, content = "replacement")),
                "System B",
                baseOptions.copy(reasoningBudget = 1, transcriptRevision = 2L),
            )

            val calls = engineFake.generateWithOptionsCalls
            assertEquals(
                listOf(false, true, false, false, true, false, false, false),
                calls.map { it.continuation },
            )
            assertEquals(listOf(0, 2, 0, 0, 5, 0, 0, 0), calls.map { it.prevMessageCount })
        }

    @Test
    fun `completeSingleTurn preserves injected sidecars in the continuation prefix`() =
        runTest {
            engineFake.generateWithOptionsResult = flowOf(GenerationEvent.Completed("Assistant text"))
            val service = createService(ModelType.DEFAULT)
            val options = GenerationOptions(reasoningBudget = 0, modelType = ModelType.DEFAULT, transcriptRevision = 7L)
            val firstTurn = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "First question"))
            val secondTurn =
                firstTurn +
                    AgentLoopMessage(id = "a1", role = Role.ASSISTANT, content = "First answer") +
                    AgentLoopMessage(id = "u2", role = Role.USER, content = "Second question")

            service.completeTurnForTest(firstTurn, "Stable system", options, contextSidecars = "ledger one")
            service.completeTurnForTest(secondTurn, "Stable system", options, contextSidecars = "ledger two")

            val calls = engineFake.generateWithOptionsCalls
            assertEquals(listOf(false, true), calls.map { it.continuation })
            assertEquals(listOf(0, 2), calls.map { it.prevMessageCount })
            assertEquals(
                listOf(
                    ChatMessage(Role.USER, "[context]\nledger one\n[/context]\n\nFirst question"),
                    ChatMessage(Role.ASSISTANT, "First answer"),
                    ChatMessage(Role.USER, "[context]\nledger two\n[/context]\n\nSecond question"),
                ),
                engineFake.setHistoryCalls.last(),
            )
        }

    @Test
    fun `completeSingleTurn invalidates continuation after generation error`() =
        runTest {
            engineFake.generateWithOptionsResults.addAll(
                listOf(
                    flowOf(GenerationEvent.Completed("First answer")),
                    flowOf(GenerationEvent.Error(IllegalStateException("decode failed"))),
                    flowOf(GenerationEvent.Completed("Recovered answer")),
                ),
            )
            val service = createService(ModelType.DEFAULT)
            val options = GenerationOptions(reasoningBudget = 0, modelType = ModelType.DEFAULT, transcriptRevision = 9L)
            val firstTurn = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "First"))
            val secondTurn = firstTurn + AgentLoopMessage(id = "u2", role = Role.USER, content = "Second")
            val thirdTurn = secondTurn + AgentLoopMessage(id = "u3", role = Role.USER, content = "Third")

            service.completeTurnForTest(firstTurn, "System", options)
            val failed = runCatching { service.completeTurnForTest(secondTurn, "System", options) }
            service.completeTurnForTest(thirdTurn, "System", options)

            assertTrue(failed.isFailure)
            val calls = engineFake.generateWithOptionsCalls
            assertEquals(listOf(false, true, false), calls.map { it.continuation })
            assertEquals(listOf(0, 2, 0), calls.map { it.prevMessageCount })
        }

    @Test
    fun `completeSingleTurn maps all AgentLoopRowKind variants correctly to DomainChatMessage`() =
        runTest {
            engineFake.generateWithOptionsResult =
                flowOf(GenerationEvent.Completed("Assistant text"))
            val service = createService(ModelType.DEFAULT)

            val sessionMessages = listOf(
                // 1. SystemPrompt
                AgentLoopMessage(id = "s1", role = Role.SYSTEM, content = "System Prompt Content", metadataJson = "null"),
                // 2. UserText
                AgentLoopMessage(id = "u1", role = Role.USER, content = "User Content", metadataJson = "null"),
                // 3. CompactSummary
                AgentLoopMessage(id = "compact-summary-001", role = Role.ASSISTANT, content = "Summary Content", metadataJson = "null"),
                // 4. EngineInternal
                AgentLoopMessage(
                    id = "budget",
                    role = Role.ASSISTANT,
                    content = "<system_context>Tool budget: 1/35 used.</system_context>",
                    metadataJson = """{"agent_tool_budget":true}""",
                ),
                // 5. ToolResult (mapped via ToolEnvelopeParserPort)
                AgentLoopMessage(
                    id = "t1",
                    role = Role.USER,
                    content = """{"result":"ok"}""",
                    metadataJson = """{"call_id":"call_1"}""",
                ),
                // 6. AssistantText
                AgentLoopMessage(id = "a1", role = Role.ASSISTANT, content = "Assistant Content", metadataJson = "null"),
                // 7. Null/blank assistant -> fallback to fallback message
                AgentLoopMessage(id = "a2", role = Role.ASSISTANT, content = "  ", metadataJson = "null")
            )

            service.completeSingleTurn(
                sessionMessages = sessionMessages,
                systemPrompt = "System",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0, modelType = ModelType.DEFAULT),
            )

            assertTrue(engineFake.setHistoryCalls.isNotEmpty())
            val history = engineFake.setHistoryCalls.last()

            assertEquals(7, history.size)

            // 1. SystemPrompt -> SYSTEM
            assertEquals(Role.SYSTEM, history[0].role)
            assertEquals("System Prompt Content", history[0].content)

            // 2. UserText -> USER
            assertEquals(Role.USER, history[1].role)
            assertEquals("User Content", history[1].content)

            // 3. CompactSummary -> ASSISTANT
            assertEquals(Role.ASSISTANT, history[2].role)
            assertEquals("Summary Content", history[2].content)

            // 4. EngineInternal -> SYSTEM
            assertEquals(Role.SYSTEM, history[3].role)
            assertEquals("<system_context>Tool budget: 1/35 used.</system_context>", history[3].content)

            // 5. ToolResult -> USER (formatted with fake parser)
            assertEquals(Role.USER, history[4].role)
            assertEquals("<tool_result>{\"result\":\"ok\"}</tool_result>", history[4].content)

            // 6. AssistantText -> ASSISTANT
            assertEquals(Role.ASSISTANT, history[5].role)
            assertEquals("Assistant Content", history[5].content)

            // 7. Null/blank assistant -> fallback to original Role/Content
            assertEquals(Role.ASSISTANT, history[6].role)
            assertEquals("  ", history[6].content)
        }

    @Test
    fun `stopped llama slice resumes on the append-only kv path with one envelope`() =
        runTest {
            val steer = steerHarness()
            val earlier = AgentLoopMessage(id = "u0", role = Role.USER, content = "earlier")
            engineFake.generateWithOptionsResults.addAll(
                listOf(
                    flowOf(GenerationEvent.Completed("warm")),
                    tokensUntilStop(token = "Hi", fullText = "Hi", prefixReusedTokens = 8),
                    flowOf(GenerationEvent.Token("Go"), GenerationEvent.Completed("Go")),
                ),
            )
            steer.turn(listOf(earlier))
            steer.session.submitSteer(STEER_VERBATIM)
            val result =
                steer.turn(
                    listOf(earlier, AgentLoopMessage(id = "u1", role = Role.USER, content = "next")),
                )
            assertEquals(listOf(false, true, true), engineFake.generateWithOptionsCalls.map { it.continuation })
            assertEquals(listOf(0, 2, 3), engineFake.generateWithOptionsCalls.map { it.prevMessageCount })
            assertEquals(1, engineFake.stopGenerationCount)
            assertEquals("HiGo", result.assistantText)
            assertEquals(
                listOf(Role.ASSISTANT, Role.USER),
                result.midTurnMessages.map { it.role },
            )
            assertEquals(
                listOf("Hi", SteeringEnvelope.modelFacing(STEER_VERBATIM)),
                result.midTurnMessages.map { it.content },
            )
            assertEquals("Hi", result.foldedPartialText)
            val tail = engineFake.setHistoryCalls.last()
            assertEquals("earlier", tail.first().content)
            assertEquals("Hi", tail[tail.lastIndex - 1].content)
            assertEquals(SteeringEnvelope.modelFacing(STEER_VERBATIM), tail.last().content)
            assertConsumedOnce(steer)
            assertTrue(steer.outcomes.isEmpty())
        }

    @Test
    fun `full prefill fallback still consumes the steer once`() =
        runTest {
            val steer = steerHarness()
            val earlier = AgentLoopMessage(id = "u0", role = Role.USER, content = "earlier")
            engineFake.generateWithOptionsResults.addAll(
                listOf(
                    flowOf(GenerationEvent.Completed("warm")),
                    tokensUntilStop(token = "Hi", fullText = "Hi", prefixReusedTokens = 0),
                    flowOf(GenerationEvent.Completed("prefilled")),
                ),
            )
            steer.turn(listOf(earlier))
            steer.session.submitSteer(STEER_VERBATIM)
            steer.turn(listOf(earlier, AgentLoopMessage(id = "u1", role = Role.USER, content = "next")))
            val calls = engineFake.generateWithOptionsCalls
            assertEquals(listOf(false, true, false), calls.map { it.continuation })
            assertEquals(listOf(0, 2, 0), calls.map { it.prevMessageCount })
            assertConsumedOnce(steer)
            val outcome = steer.outcomes.single()
            assertEquals(LLAMA_STEER_PREFILL_OPERATION, outcome.operationName.value)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
            assertEquals(false, outcome.isTerminal)
        }

    @Test
    fun `retract after the peek stop cancels delivery instead of finishing the partial`() =
        runTest {
            val steer = steerHarness()
            engineFake.generateWithOptionsResults.addAll(
                listOf(
                    flow {
                        emit(GenerationEvent.Token("Hi"))
                        while (engineFake.stopGenerationCount == 0) yield()
                        // ENC-1258: retract lands after the peek stop, before consume.
                        steer.session.retractHeadSteerForTest()
                        emit(GenerationEvent.Completed(fullText = "Hi", prefixReusedTokens = 8))
                    },
                ),
            )
            steer.session.submitSteer(STEER_VERBATIM)
            val events = mutableListOf<InferenceEvent>()
            var cancelled = false
            try {
                steer.turn(
                    messages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "next")),
                    onEvent = { event -> events += event },
                )
            } catch (error: CancellationException) {
                cancelled = true
                assertTrue(error is SteerRetractedCancellationException)
            }
            assertTrue(cancelled)
            assertEquals(1, engineFake.stopGenerationCount)
            assertTrue(events.none { it is InferenceEvent.AnswerStreamBoundary })
            // The retracted row stays retracted: never consumed, never resurrected.
            assertNull(steer.session.pendingSteer())
            assertTrue(steer.session.sessionSteerMessages().isEmpty())
            assertTrue(steer.outcomes.isEmpty())
        }

    // ENC-1267 (settle-instant leg): the peek runs only after a token, so a
    // steer submitted after the last token's peek never stops the slice. The
    // slice commits as the final answer and the turn settle degrades the
    // steer plain for the next turn instead of folding it in-turn.
    @Test
    fun `steer submitted after the last token skips the peek and degrades at settle`() =
        runTest {
            val steer = steerHarness()
            engineFake.generateWithOptionsResults.addAll(
                listOf(
                    flow {
                        emit(GenerationEvent.Token("Hi"))
                        // Lands after this token's peek: no later token re-peeks.
                        steer.session.submitSteer(STEER_VERBATIM)
                        emit(GenerationEvent.Completed(fullText = "Hi", prefixReusedTokens = 8))
                    },
                ),
            )
            val events = mutableListOf<InferenceEvent>()
            val result =
                steer.turn(
                    messages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "next")),
                    onEvent = { event -> events += event },
                )
            assertEquals("Hi", result.assistantText)
            assertTrue(result.midTurnMessages.isEmpty())
            assertNull(result.foldedPartialText)
            assertEquals(1, engineFake.generateWithOptionsCalls.size)
            assertEquals(0, engineFake.stopGenerationCount)
            assertTrue(events.none { it is InferenceEvent.AnswerStreamBoundary })
            assertEquals(STEER_VERBATIM, steer.session.pendingSteer()?.verbatim)
            assertTrue(steer.session.sessionSteerMessages().isEmpty())

            steer.session.execute { }

            val handoff = steer.session.degradedHandoffs().single()
            assertEquals(STEER_VERBATIM, handoff.plainUserText)
            assertTrue(handoff.sendImmediately)
            assertNull(steer.session.pendingSteer())
            assertTrue(steer.session.sessionSteerMessages().isEmpty())
            assertTrue(steer.outcomes.isEmpty())
        }

    @Test
    fun `stopped slice telemetry and final slice telemetry are both kept`() =
        runTest {
            val steer = steerHarness(withTelemetry = true)
            val earlier = AgentLoopMessage(id = "u0", role = Role.USER, content = "earlier")
            engineFake.generateWithOptionsResults.addAll(
                listOf(
                    flowOf(GenerationEvent.Completed("warm")),
                    tokensUntilStop(token = "Hi", fullText = "Hi", prefixReusedTokens = 8),
                    flowOf(GenerationEvent.Token("Go"), GenerationEvent.Completed("Go")),
                ),
            )
            steer.turn(listOf(earlier))
            steer.session.submitSteer(STEER_VERBATIM)
            val captured = mutableListOf<InferenceEvent.TelemetryCaptured>()
            val result =
                steer.turn(
                    messages =
                        listOf(earlier, AgentLoopMessage(id = "u1", role = Role.USER, content = "next")),
                    onEvent = { event ->
                        if (event is InferenceEvent.TelemetryCaptured) captured += event
                    },
                )
            assertEquals(1, captured.size)
            assertNotNull(result.telemetry)
            assertTrue(captured.single().telemetry.id != result.telemetry?.id)
            assertConsumedOnce(steer)
        }

    @Test
    fun `full prefill follow-up restores sidecars on the original user message not the envelope`() =
        runTest {
            val steer = steerHarness()
            val earlier = AgentLoopMessage(id = "u0", role = Role.USER, content = "earlier")
            engineFake.generateWithOptionsResults.addAll(
                listOf(
                    flowOf(GenerationEvent.Completed("warm")),
                    tokensUntilStop(token = "Hi", fullText = "Hi", prefixReusedTokens = 0),
                    flowOf(GenerationEvent.Completed("prefilled")),
                ),
            )
            steer.turn(listOf(earlier))
            steer.session.submitSteer(STEER_VERBATIM)
            steer.turn(
                messages = listOf(earlier, AgentLoopMessage(id = "u1", role = Role.USER, content = "next")),
                contextSidecars = "sidecar-body",
            )
            val tail = engineFake.setHistoryCalls.last()
            val originalUser = tail.first { it.content.contains("next") }
            assertEquals("[context]\nsidecar-body\n[/context]\n\nnext", originalUser.content)
            val envelope = tail.last()
            assertEquals(SteeringEnvelope.modelFacing(STEER_VERBATIM), envelope.content)
            assertFalse(envelope.content.contains("sidecar-body"))
            assertConsumedOnce(steer)
        }

    @Test
    fun `steer during an open thought resumes after an answer-stream boundary`() =
        runTest {
            val steer = steerHarness()
            engineFake.generateWithOptionsResults.addAll(
                listOf(
                    tokensUntilStop(token = "<think>because", fullText = "<think>because"),
                    flowOf(GenerationEvent.Token("answer"), GenerationEvent.Completed("answer")),
                ),
            )
            steer.session.submitSteer(STEER_VERBATIM)
            val seen = mutableListOf<String>()
            steer.turn(
                messages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "question")),
                onThink = { seen += "think:$it" },
                onText = { seen += "text:$it" },
                onEvent = { event ->
                    if (event is InferenceEvent.AnswerStreamBoundary) seen += "boundary"
                },
            )
            assertEquals(listOf("think:because", "boundary", "text:answer"), seen)
            assertEquals(listOf(false, true), engineFake.generateWithOptionsCalls.map { it.continuation })
            assertConsumedOnce(steer)
        }

    @Test
    fun `second steer during the follow-up slice lands in-turn exactly once`() =
        runTest {
            val steer = steerHarness()
            val secondSlice = flow {
                steer.session.submitSteer(SECOND_STEER_VERBATIM)
                val stopsAtEntry = engineFake.stopGenerationCount
                emit(GenerationEvent.Token("Mid"))
                var spins = 0
                while (engineFake.stopGenerationCount == stopsAtEntry && spins < 1_000) {
                    yield()
                    spins++
                }
                emit(GenerationEvent.Completed(fullText = "Mid"))
            }
            engineFake.generateWithOptionsResults.addAll(
                listOf(
                    tokensUntilStop(token = "Hi", fullText = "Hi"),
                    secondSlice,
                    flowOf(GenerationEvent.Token("End"), GenerationEvent.Completed("End")),
                ),
            )
            steer.session.submitSteer(STEER_VERBATIM)
            var boundaries = 0
            val result =
                steer.turn(
                    messages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "question")),
                    onEvent = { event ->
                        if (event is InferenceEvent.AnswerStreamBoundary) boundaries++
                    },
                )
            assertEquals("HiMidEnd", result.assistantText)
            assertEquals(2, engineFake.stopGenerationCount)
            assertEquals(listOf(false, true, true), engineFake.generateWithOptionsCalls.map { it.continuation })
            assertEquals(2, boundaries)
            assertEquals(
                listOf(Role.ASSISTANT, Role.USER, Role.ASSISTANT, Role.USER),
                result.midTurnMessages.map { it.role },
            )
            assertEquals(
                listOf(
                    "Hi",
                    SteeringEnvelope.modelFacing(STEER_VERBATIM),
                    "Mid",
                    SteeringEnvelope.modelFacing(SECOND_STEER_VERBATIM),
                ),
                result.midTurnMessages.map { it.content },
            )
            assertEquals("HiMid", result.foldedPartialText)
            assertNull(steer.session.pendingSteer())
            assertEquals(
                listOf(
                    SteeringEnvelope.modelFacing(STEER_VERBATIM),
                    SteeringEnvelope.modelFacing(SECOND_STEER_VERBATIM),
                ),
                steer.session.sessionSteerMessages().map { it.content },
            )
            val tail = engineFake.setHistoryCalls.last()
            assertEquals(1, tail.count { it.content == SteeringEnvelope.modelFacing(STEER_VERBATIM) })
            assertEquals(1, tail.count { it.content == SteeringEnvelope.modelFacing(SECOND_STEER_VERBATIM) })
        }

    @Test
    fun `whitespace-only first slice keeps the folded prefix exact in the transcript`() =
        runTest {
            val steer = steerHarness()
            val secondSlice = flow {
                steer.session.submitSteer(SECOND_STEER_VERBATIM)
                val stopsAtEntry = engineFake.stopGenerationCount
                emit(GenerationEvent.Token("Mid"))
                var spins = 0
                while (engineFake.stopGenerationCount == stopsAtEntry && spins < 1_000) {
                    yield()
                    spins++
                }
                emit(GenerationEvent.Completed(fullText = "Mid"))
            }
            engineFake.generateWithOptionsResults.addAll(
                listOf(
                    tokensUntilStop(token = "  ", fullText = "  "),
                    secondSlice,
                    flowOf(GenerationEvent.Token("End"), GenerationEvent.Completed("End")),
                ),
            )
            steer.session.submitSteer(STEER_VERBATIM)
            val sessionMessages =
                listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "question"))
            val result = steer.turn(messages = sessionMessages)
            assertEquals("  MidEnd", result.assistantText)
            assertEquals("  Mid", result.foldedPartialText)
            val transcript =
                RustLoopTranscriptBuilder(FakeCommittedInferenceTranscriptPort())
                    .buildProviderTranscript(sessionMessages, result)
            assertEquals(
                listOf(
                    "question",
                    SteeringEnvelope.modelFacing(STEER_VERBATIM),
                    "Mid",
                    SteeringEnvelope.modelFacing(SECOND_STEER_VERBATIM),
                    "End",
                ),
                transcript.map { it.content },
            )
        }

    @Test
    fun `second steer full-prefill follow-up restores sidecars and keeps folded telemetry`() =
        runTest {
            val steer = steerHarness(withTelemetry = true)
            val earlier = AgentLoopMessage(id = "u0", role = Role.USER, content = "earlier")
            val secondSlice = flow {
                steer.session.submitSteer(SECOND_STEER_VERBATIM)
                val stopsAtEntry = engineFake.stopGenerationCount
                emit(GenerationEvent.Token("Mid"))
                var spins = 0
                while (engineFake.stopGenerationCount == stopsAtEntry && spins < 1_000) {
                    yield()
                    spins++
                }
                emit(GenerationEvent.Completed(fullText = "Mid", prefixReusedTokens = 0))
            }
            engineFake.generateWithOptionsResults.addAll(
                listOf(
                    flowOf(GenerationEvent.Completed("warm")),
                    tokensUntilStop(token = "Hi", fullText = "Hi", prefixReusedTokens = 8),
                    secondSlice,
                    flowOf(GenerationEvent.Token("End"), GenerationEvent.Completed("End")),
                ),
            )
            steer.turn(listOf(earlier))
            steer.session.submitSteer(STEER_VERBATIM)
            val captured = mutableListOf<InferenceEvent.TelemetryCaptured>()
            val result =
                steer.turn(
                    messages =
                        listOf(earlier, AgentLoopMessage(id = "u1", role = Role.USER, content = "next")),
                    contextSidecars = "sidecar-body",
                    onEvent = { event ->
                        if (event is InferenceEvent.TelemetryCaptured) captured += event
                    },
                )
            val calls = engineFake.generateWithOptionsCalls
            assertEquals(listOf(false, true, true, false), calls.map { it.continuation })
            assertEquals(listOf(0, 2, 3, 0), calls.map { it.prevMessageCount })
            assertEquals("HiMidEnd", result.assistantText)
            assertEquals(2, captured.size)
            assertNotNull(result.telemetry)
            assertTrue(captured.none { it.telemetry.id == result.telemetry?.id })
            val tail = engineFake.setHistoryCalls.last()
            val originalUser = tail.first { it.content.contains("next") }
            assertEquals("[context]\nsidecar-body\n[/context]\n\nnext", originalUser.content)
            assertEquals(1, tail.count { it.content == SteeringEnvelope.modelFacing(STEER_VERBATIM) })
            assertEquals(1, tail.count { it.content == SteeringEnvelope.modelFacing(SECOND_STEER_VERBATIM) })
            assertFalse(
                tail
                    .filter { it.content.startsWith(SteeringEnvelope.MARKER) }
                    .any { it.content.contains("sidecar-body") },
            )
            assertNull(steer.session.pendingSteer())
        }

    private suspend fun LlamaInferenceServiceImpl.completeTurnForTest(
        messages: List<AgentLoopMessage>,
        systemPrompt: String,
        options: GenerationOptions,
        contextSidecars: String? = null,
    ) {
        completeSingleTurn(
            sessionMessages = messages,
            systemPrompt = systemPrompt,
            contextSidecars = contextSidecars,
            availableTools = emptyList(),
            allowToolCall = false,
            onTextToken = {},
            onThinkingToken = {},
            options = options,
        )
    }

    private fun registerAsset(
        asset: LocalModelAsset,
        configId: String,
    ) {
        runBlocking {
            localModelRepository.upsertLocalAsset(asset)
            localModelRepository.upsertLocalConfiguration(
                LocalModelConfiguration(
                    id = LocalModelConfigurationId(configId),
                    localModelId = asset.metadata.id,
                    displayName = "Test Model",
                    maxTokens = 512,
                    contextWindow = 4096,
                    temperature = 0.7,
                    topP = 0.9,
                    topK = 40,
                    repetitionPenalty = 1.1,
                    systemPrompt = "System",
                ),
            )
        }
    }

    private fun createService(
        modelType: ModelType = ModelType.DEFAULT,
        turnSteerFeed: CloudTurnSteerFeed? = null,
        telemetry: com.browntowndev.enclave.application.telemetry.Telemetry? = null,
        telemetrySupport: com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport? = null,
    ): LlamaInferenceServiceImpl =
        LlamaInferenceServiceImpl(
            sessionManager = sessionManager,
            processThinkingTokens = ProcessThinkingTokensUseCase(),
            localModelRepository = localModelRepository,
            activeModelProvider = activeModelProvider,
            files = FakeLlamaInferenceFiles(),
            modelType = modelType,
            toolEnvelopeParserPort = FakeToolEnvelopeParserPort(),
            toolStreamGatePort = FakeToolStreamGatePort(),
            telemetrySupport = telemetrySupport,
            modelIntegrityVerifier = com.browntowndev.enclave.core.testing.FakeModelFileIntegrityVerifier(),
            turnSteerFeed = turnSteerFeed,
            telemetry = telemetry,
        )

    // ENC-1355: retracts the queue head by id (legacy head retract deleted).
    private suspend fun TurnSession.retractHeadSteerForTest() {
        pendingSteers().firstOrNull()?.let { retractQueuedSteer(it.id) }
    }

    private suspend fun steerHarness(withTelemetry: Boolean = false): SteerBox {
        val chatId = ChatId("chat")
        val assistantId = MessageId("assistant")
        val chatPort = FakeChatPort()
        chatPort.seedMessages(
            listOf(
                Message(
                    id = assistantId,
                    chatId = chatId,
                    content = Content("partial"),
                    role = Role.ASSISTANT,
                    messageState = MessageState.PROCESSING,
                ),
            ),
        )
        val registry = TurnSessionRegistry()
        val session =
            TurnSessionFactory(
                chatPort = chatPort,
                snapshotPort = FakeActiveChatTurnSnapshotPort(),
                clock = TestClock(),
                embeddingEngine = FakeEmbeddingEngine(),
                messagePort = FakeMessagePort(),
                extractedUrlTracker = FakeExtractedUrlTracker(),
            ).start(
                mode = Mode.DEFAULT,
                key = ActiveChatTurnKey(chatId = chatId, assistantMessageId = assistantId),
                userMessageId = MessageId("user"),
                primaryModelType = ModelType.DEFAULT,
            )
        registry.register(session)
        session.start()
        val telemetry = FakeTelemetry()
        return SteerBox(
            session = session,
            service =
                createService(
                    turnSteerFeed = CloudTurnSteerFeed(registry),
                    telemetry = telemetry,
                    telemetrySupport = if (withTelemetry) testInferenceTelemetrySupport() else null,
                ),
            options =
                GenerationOptions(
                    reasoningBudget = 0,
                    modelType = ModelType.DEFAULT,
                    transcriptRevision = 1L,
                    chatId = chatId,
                    assistantMessageId = assistantId,
                ),
            telemetry = telemetry,
        )
    }

    private suspend fun SteerBox.turn(
        messages: List<AgentLoopMessage>,
        onText: suspend (String) -> Unit = {},
        onThink: suspend (String) -> Unit = {},
        onEvent: suspend (InferenceEvent) -> Unit = {},
        contextSidecars: String? = null,
    ) = service.completeSingleTurn(
        sessionMessages = messages,
        systemPrompt = "System",
        contextSidecars = contextSidecars,
        availableTools = emptyList(),
        allowToolCall = false,
        onTextToken = onText,
        onThinkingToken = onThink,
        options = options,
        onLifecycleEvent = onEvent,
    )

    private fun tokensUntilStop(
        token: String,
        fullText: String,
        prefixReusedTokens: Int? = null,
    ) = flow {
        emit(GenerationEvent.Token(token))
        while (engineFake.stopGenerationCount == 0) yield()
        emit(GenerationEvent.Completed(fullText = fullText, prefixReusedTokens = prefixReusedTokens))
    }

    private suspend fun assertConsumedOnce(steer: SteerBox) {
        assertNull(steer.session.pendingSteer())
        val facing = steer.session.sessionSteerMessages().single()
        assertEquals(SteeringEnvelope.modelFacing(STEER_VERBATIM), facing.content)
        assertEquals(1, facing.content.split(SteeringEnvelope.MARKER).size - 1)
    }

    private class SteerBox(
        val session: TurnSession,
        val service: LlamaInferenceServiceImpl,
        val options: GenerationOptions,
        private val telemetry: FakeTelemetry,
    ) {
        val outcomes: List<OperationOutcome>
            get() = telemetry.emittedEvents.filterIsInstance<OperationOutcome>()
    }
}
