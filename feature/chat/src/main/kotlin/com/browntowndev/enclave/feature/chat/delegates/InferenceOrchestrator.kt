package com.browntowndev.enclave.feature.chat.delegates

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.feature.chat.chatCoroutineExceptionHandler
import com.browntowndev.enclave.feature.chat.handleChatFailure
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatNavArgs
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.FileAttachment
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.domain.util.ChatTurnTiming
import com.browntowndev.enclave.application.usecase.chat.ChatUseCases
import com.browntowndev.enclave.application.usecase.chat.DegradedFollowUpPrep
import com.browntowndev.enclave.domain.model.chat.SubmitPromptRequest
import com.browntowndev.enclave.domain.model.chat.UserPromptResult
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import com.browntowndev.enclave.application.usecase.chat.ReconcileDeadTurnsUseCase
import com.browntowndev.enclave.application.usecase.chat.RequestTurnCancelUseCase
import com.browntowndev.enclave.application.usecase.chat.SteerComposerUseCase
import com.browntowndev.enclave.application.usecase.chat.SteerDuringTurn
import com.browntowndev.enclave.application.usecase.inference.ActiveChatTurnSnapshotUseCase
import com.browntowndev.enclave.application.usecase.inference.CancelInferenceUseCase
import com.browntowndev.enclave.application.usecase.inference.StopPipelineUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsUseCases
import com.browntowndev.enclave.feature.chat.mapping.ChatInferenceErrorCopyMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import dagger.hilt.android.scopes.ViewModelScoped
import java.util.UUID
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

private data class StartGenerationArgs(
    val input: String,
    val responseMode: ChatResponseMode,
    val backgroundInferenceEnabled: Boolean,
    val userResult: UserPromptResult,
    val assistantMessageId: MessageId,
    val turnKey: ActiveChatTurnKey,
)

private data class SendMessageNowArgs(
    val input: String,
    val responseMode: ChatResponseMode,
    val selectedImageUris: List<String>,
    val fileAttachments: List<FileAttachment>,
    val initialChatId: ChatId?,
    val onInputCleared: () -> Unit,
)

/** Send-pipeline controller (ENC-525 classification): chat-session read-model composition moved to ChatSessionInteractor; snapshot/chat/pipeline access now runs behind use cases (ENC-651). */
// ENC-943 (LargeClass, 344 lines): Large cohesive implementation/facade over delegated logic.; grouping rejected: splitting would scatter one lifecycle across classes.
// ENC-943 (TooManyFunctions, 22 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("LargeClass", "TooManyFunctions")
@ViewModelScoped
open class InferenceOrchestrator
    // ENC-943 (LongParameterList, 9 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val chatUseCases: ChatUseCases,
        private val settingsUseCases: SettingsUseCases,
        private val cancelInferenceUseCase: CancelInferenceUseCase,
        private val activeChatTurnSnapshotUseCase: ActiveChatTurnSnapshotUseCase,
        private val requestTurnCancelUseCase: RequestTurnCancelUseCase,
        private val reconcileDeadTurnsUseCase: ReconcileDeadTurnsUseCase,
        private val errorHandler: ViewModelErrorHandler,
        private val savedStateHandle: SavedStateHandle,
        private val loggingPort: LoggingPort,
        private val stopPipelineUseCase: StopPipelineUseCase,
        @param:ApplicationScope private val applicationScope: CoroutineScope,
        private val steerComposer: SteerComposerUseCase = SteerComposerUseCase.inactive(),
    ) : ActiveChatIdOwner {
        private val _currentChatId = MutableStateFlow<ChatId?>(null)
        val currentChatId: StateFlow<ChatId?> = _currentChatId.asStateFlow()

        fun observePendingSteer(chatId: ChatId): Flow<String?> = steerComposer.observePending(chatId)

        suspend fun retractPendingSteer(chatId: ChatId): String? = steerComposer.retractPending(chatId)

        private var inferenceJob: Job? = null
        private var sendJob: Job? = null
        private val liveSends = mutableListOf<Job>()

        private val _optimisticUserMessage = MutableStateFlow<Message?>(null)
        val optimisticUserMessage: StateFlow<Message?> = _optimisticUserMessage.asStateFlow()

        private val _promptTooLargeFailures = Channel<PromptTooLargeFailure>(Channel.BUFFERED)
        val promptTooLargeFailures: Flow<PromptTooLargeFailure> = _promptTooLargeFailures.receiveAsFlow()

        private val _messageNotSavedFailures = Channel<MessageNotSavedFailure>(Channel.BUFFERED)
        val messageNotSavedFailures: Flow<MessageNotSavedFailure> = _messageNotSavedFailures.receiveAsFlow()

        open fun clearOptimisticUser() {
            _optimisticUserMessage.value = null
        }

        // ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        fun sendMessage(
            scope: CoroutineScope,
            input: String,
            responseMode: ChatResponseMode,
            selectedImageUris: List<String>,
            fileAttachments: List<FileAttachment>,
            initialChatId: ChatId?,
            onInputCleared: () -> Unit,
        ) {
            val previousSend = sendJob
            sendJob =
                scope.launch(
                errorHandler.chatCoroutineExceptionHandler(
                    "chat.message.send",
                    "Failed to send message",
                    "Could not send message. Please try again.",
                ),
            ) {
                val steered = submitLiveSteer(
                    input = input,
                    selectedImageUris = selectedImageUris,
                    fileAttachments = fileAttachments,
                    initialChatId = initialChatId,
                    onInputCleared = onInputCleared,
                )
                if (steered) return@launch
                if (previousSend?.isActive == true) {
                    previousSend.join()
                    val steeredAfterStartup = submitLiveSteer(
                        input = input,
                        selectedImageUris = selectedImageUris,
                        fileAttachments = fileAttachments,
                        initialChatId = initialChatId,
                        onInputCleared = onInputCleared,
                    )
                    if (steeredAfterStartup) return@launch
                }
                if (inferenceJob?.isActive == true) return@launch
                sendMessageNow(
                    sendMessageNowArgs = SendMessageNowArgs(
                        input = input,
                        responseMode = responseMode,
                        selectedImageUris = selectedImageUris,
                        fileAttachments = fileAttachments,
                        initialChatId = initialChatId,
                        onInputCleared = onInputCleared,
                    ),
                )
            }.rememberSend()
        }

        private fun Job.rememberSend() = also { job -> liveSends += job; job.invokeOnCompletion { liveSends.remove(job) } }

        private fun cancelLiveSends() { liveSends.toList().forEach { it.cancel() }; liveSends.clear(); sendJob = null }

        private suspend fun submitLiveSteer(
            input: String,
            selectedImageUris: List<String>,
            fileAttachments: List<FileAttachment>,
            initialChatId: ChatId?,
            onInputCleared: () -> Unit,
        ): Boolean {
            val chatId = _currentChatId.value ?: initialChatId ?: return false
            val outcome = steerComposer.dispatchDuringLiveTurn(
                chatId = chatId,
                text = input,
                hasAttachments = selectedImageUris.isNotEmpty() || fileAttachments.isNotEmpty(),
            )
            return when (outcome) {
                null -> false
                SteerDuringTurn.Submitted -> {
                    onInputCleared()
                    true
                }
                SteerDuringTurn.KeptDraft -> true
            }
        }

        private suspend fun sendMessageNow(
            sendMessageNowArgs: SendMessageNowArgs,
        ) {
            val settings = settingsUseCases.getSettings().first()
            if (!hasSendInput(sendMessageNowArgs.input, sendMessageNowArgs.selectedImageUris, sendMessageNowArgs.fileAttachments)) return
            val domainMessage =
                buildUserMessage(sendMessageNowArgs.input, sendMessageNowArgs.selectedImageUris, sendMessageNowArgs
                    .fileAttachments, _currentChatId.value ?: sendMessageNowArgs.initialChatId)
            val assistantMessageId = MessageId(UUID.randomUUID().toString())
            _optimisticUserMessage.value = domainMessage
            sendMessageNowArgs.onInputCleared()
            val userResult = submitPromptOrNull(domainMessage, assistantMessageId) ?: return
            adoptSubmittedChat(domainMessage, userResult)
            delay(ChatTurnTiming.ASSISTANT_PLACEHOLDER_DELAY_MS.milliseconds)
            val turnKey =
                ActiveChatTurnKey(
                    chatId = userResult.chatId,
                    assistantMessageId = assistantMessageId,
                )
            startGeneration(
                startGenerationArgs = StartGenerationArgs(
                    input = sendMessageNowArgs.input,
                    responseMode = sendMessageNowArgs.responseMode,
                    backgroundInferenceEnabled = settings.backgroundInferenceEnabled,
                    userResult = userResult,
                    assistantMessageId = assistantMessageId,
                    turnKey = turnKey,
                ),
            )
        }

        private suspend fun submitPromptOrNull(
            domainMessage: Message,
            assistantMessageId: MessageId,
        ): UserPromptResult? =
            try {
                chatUseCases.submitPrompt(
                    SubmitPromptRequest(
                        message = domainMessage,
                        assistantMessageId = assistantMessageId,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _optimisticUserMessage.value = null
                errorHandler.handleChatFailure(
                    operationName = "chat.message.send",
                    userMessage = "Could not send message. Please try again.",
                    cause = e,
                    devMessage = "Failed to send message",
                )
                null
            }

        private fun adoptSubmittedChat(
            domainMessage: Message,
            userResult: UserPromptResult,
        ) {
            _currentChatId.value = userResult.chatId
            savedStateHandle[ChatNavArgs.CHAT_ID] = userResult.chatId.value
            val persistedUserMessage =
                domainMessage.copy(
                    id = userResult.userMessageId,
                    chatId = userResult.chatId,
                    createdAt = userResult.userMessageCreatedAtMillis,
                )
            _optimisticUserMessage.value = persistedUserMessage
        }

        private fun startGeneration(
            startGenerationArgs: StartGenerationArgs,
        ) {
            inferenceJob =
                applicationScope.launch(
                    errorHandler.chatCoroutineExceptionHandler(
                        "chat.inference.generate",
                        "Inference failed",
                        "Failed to generate response. Please try again.",
                    ),
                ) {
                    val hasCompletedResponse =
                        collectGeneration(startGenerationArgs.input, startGenerationArgs.responseMode, startGenerationArgs
                            .backgroundInferenceEnabled, startGenerationArgs.userResult, startGenerationArgs.assistantMessageId)
                    awaitBackgroundTerminal(hasCompletedResponse, startGenerationArgs.backgroundInferenceEnabled, startGenerationArgs
                        .userResult, startGenerationArgs.turnKey)
                    startDegradedFollowUp(startGenerationArgs)
                }
        }

        /**
         * Starts the next turn for a settled degraded steer whose plain user
         * message is already persisted. The application layer picks and
         * freshness-checks it ([DegradedFollowUpPrep]); this delegate only
         * creates the placeholder, starts generation, and acknowledges.
         * Acknowledges only after the start is accepted; a failed start
         * leaves the handoff pending and never loops. One follow-up per
         * terminal settle: the follow-up turn's own terminal handles the next.
         */
        private suspend fun startDegradedFollowUp(args: StartGenerationArgs) {
            val chatId = args.userResult.chatId
            if (_currentChatId.value != chatId) return
            try {
                currentCoroutineContext().ensureActive()
                steerComposer.awaitSessionRemoved(args.turnKey)
                if (_currentChatId.value != chatId) return
                when (val prep = steerComposer.prepareDegradedFollowUp(chatId)) {
                    DegradedFollowUpPrep.None -> return
                    is DegradedFollowUpPrep.Stale ->
                        steerComposer.acknowledgeDegradedHandoff(chatId, prep.handoff.id)
                    is DegradedFollowUpPrep.Ready -> startReadyFollowUp(args, prep)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggingPort.warning(
                    "InferenceOrchestrator",
                    "Degraded steer follow-up failed for chat=${chatId.value}; " +
                        "handoff stays pending: ${e.message}",
                    e,
                )
            }
        }

        private suspend fun startReadyFollowUp(
            args: StartGenerationArgs,
            prep: DegradedFollowUpPrep.Ready,
        ) {
            val chatId = args.userResult.chatId
            if (_currentChatId.value != chatId) return
            val nextAssistantMessageId = MessageId(UUID.randomUUID().toString())
            chatUseCases.createAssistantPlaceholder(
                chatId = chatId,
                userMessageCreatedAtMillis = prep.userMessageCreatedAtMillis,
                assistantMessageId = nextAssistantMessageId,
            )
            if (_currentChatId.value != chatId) return
            startGeneration(
                startGenerationArgs =
                    StartGenerationArgs(
                        input = prep.handoff.plainUserText,
                        responseMode = args.responseMode,
                        backgroundInferenceEnabled = args.backgroundInferenceEnabled,
                        userResult =
                            UserPromptResult(
                                userMessageId = prep.handoff.userMessageId,
                                chatId = chatId,
                                userMessageCreatedAtMillis = prep.userMessageCreatedAtMillis,
                            ),
                        assistantMessageId = nextAssistantMessageId,
                        turnKey = ActiveChatTurnKey(chatId = chatId, assistantMessageId = nextAssistantMessageId),
                    ),
            )
            steerComposer.acknowledgeDegradedHandoff(chatId, prep.handoff.id)
        }

        private suspend fun collectGeneration(
            input: String,
            responseMode: ChatResponseMode,
            backgroundInferenceEnabled: Boolean,
            userResult: UserPromptResult,
            assistantMessageId: MessageId,
        ): Boolean {
            var compactionFailureReported = false
            var notSavedFailureReported = false
            var hasCompletedResponse = false
            chatUseCases
                .generateChatResponse(
                    prompt = input,
                    userMessageId = userResult.userMessageId,
                    assistantMessageId = assistantMessageId,
                    chatId = userResult.chatId,
                    responseMode = responseMode,
                    backgroundInferenceEnabled = backgroundInferenceEnabled,
                ).catch { cause ->
                    reportGenerationFailure(cause)
                }.collect { accumulatedMessages ->
                    if (!compactionFailureReported && accumulatedMessages.hasCompactionFailure()) {
                        compactionFailureReported = true
                        _promptTooLargeFailures.send(PromptTooLargeFailure(prompt = input))
                    }
                    if (!notSavedFailureReported && accumulatedMessages.hasNotSavedMessage()) {
                        notSavedFailureReported = true
                        _messageNotSavedFailures.send(MessageNotSavedFailure(chatId = userResult.chatId))
                    }
                    hasCompletedResponse =
                        accumulatedMessages.messages.values.any { it.isComplete }
                }
            return hasCompletedResponse
        }

        private fun reportGenerationFailure(cause: Throwable) {
            val userMessage =
                if (cause is ActiveModelConfigurationDecryptException) {
                    ChatInferenceErrorCopyMapper.MODEL_SETTINGS_DECRYPT_MESSAGE
                } else {
                    "Failed to generate response. Please try again."
                }
            errorHandler.handleChatFailure(
                operationName = "chat.inference.generate",
                userMessage = userMessage,
                cause = cause,
                devMessage = "Inference failed",
            )
        }

        private suspend fun awaitBackgroundTerminal(
            hasCompletedResponse: Boolean,
            backgroundInferenceEnabled: Boolean,
            userResult: UserPromptResult,
            turnKey: ActiveChatTurnKey,
        ) {
            // When background inference is enabled, the flow returns immediately
            // after starting the service. The actual response is published via
            // the snapshot port — observe it for the completed message.
            if (hasCompletedResponse || !backgroundInferenceEnabled) return
            val terminalSnapshot =
                activeChatTurnSnapshotUseCase.observe(turnKey)
                    .firstOrNull { snapshot ->
                        snapshot?.messages?.values
                            ?.any { it.isComplete } == true
                    }
            if (terminalSnapshot?.hasNotSavedMessage() == true) {
                _messageNotSavedFailures.send(MessageNotSavedFailure(chatId = userResult.chatId))
            }
        }

        fun stopInference(
            scope: CoroutineScope,
            activeTurnKey: ActiveChatTurnKey? = null,
        ) {
            cancelActiveInferenceJob()
            cancelInferenceUseCase()
            val key = activeTurnKey
            key?.let {
                scope.launch(
                    errorHandler.chatCoroutineExceptionHandler(
                        "chat.inference.stop",
                        "Failed to stop inference",
                        "Could not stop the response. Please try again.",
                    ),
                ) {
                    // Signal only (ENC-1194 slice E): the owning session
                    // performs the terminal transition, persist, and
                    // publish. No live session means no DB write here;
                    // the reconciler owns dead rows.
                    requestTurnCancelUseCase(it)
                }
            }
        }

        private val ensureChatMutex = Mutex()

        /**
         * Returns the active chat ID, or creates and adopts a new persisted chat
         * on demand (e.g. when confirming a remote coding session from a fresh chat).
         * Revalidates [_currentChatId] after creation so concurrent navigation or
         * first-message sends are never overwritten.
         */
        override suspend fun ensurePersistedChatId(): ChatId =
            ensureChatMutex.withLock {
                _currentChatId.value?.let { return@withLock it }
                val existing = savedStateHandle.get<String>(ChatNavArgs.CHAT_ID)?.let(::ChatId)
                if (existing != null) {
                    _currentChatId.value = existing
                    return@withLock existing
                }
                val created = chatUseCases.createChatUseCase()
                val concurrent = _currentChatId.value
                if (concurrent != null) {
                    return@withLock concurrent
                }
                adoptChatId(created)
                created
            }

        /**
         * Align orchestrator session with navigation when user opens an existing chat.
         * Does not write [SavedStateHandle] — Navigation owns `chatId` there; [createNewChat] clears it.
         * Intentional no-op for null so [ChatRoute] cannot wipe nav args before they are applied.
         */
        override fun adoptChatId(chatId: ChatId) {
            _currentChatId.value = chatId
            savedStateHandle[ChatNavArgs.CHAT_ID] = chatId.value
        }

        fun syncActiveChatFromNavigation(navChatId: ChatId?) {
            if (navChatId == null) return
            if (_currentChatId.value == navChatId) return
            _currentChatId.value = navChatId
            // Chat open (ENC-1194 slice E): persist terminal state for
            // dead turns in this chat. Live sessions are never touched.
            // A failure is a background repair the user did not trigger:
            // log a warning and continue like the startup path, instead
            // of surfacing a user-facing notice on every navigation.
            applicationScope.launch {
                try {
                    val result = reconcileDeadTurnsUseCase(navChatId)
                    result.steerHandoffFailures.forEach { failure ->
                        loggingPort.warning(
                            "InferenceOrchestrator",
                            "Dead-turn reconciliation could not degrade steer " +
                                "${failure.steerId?.value} for chat=${navChatId.value}; " +
                                "will retry on next chat open: ${failure.cause.message}",
                            failure.cause,
                        )
                    }
                } catch (e: CancellationException) {
                    // ENC-1255: drainOutcome is non-suspending, so it still
                    // runs here in the cancelled coroutine. Log the rows
                    // degraded before the throw, then rethrow unchanged.
                    logDrainedSteerFailures(navChatId)
                    throw e
                } catch (e: Exception) {
                    logDrainedSteerFailures(navChatId)
                    loggingPort.warning(
                        "InferenceOrchestrator",
                        "Dead-turn reconciliation failed for chat=${navChatId.value}; " +
                            "will retry on next chat open: ${e.message}",
                        e,
                    )
                }
            }
        }

        /** Drains the partial outcome a thrown invoke published and logs each failure like the success path. */
        private fun logDrainedSteerFailures(chatId: ChatId) {
            reconcileDeadTurnsUseCase.drainOutcome().steerHandoffFailures.forEach { failure ->
                loggingPort.warning(
                    "InferenceOrchestrator",
                    "Dead-turn reconciliation could not degrade steer " +
                        "${failure.steerId?.value} for chat=${chatId.value}; " +
                        "will retry on next chat open: ${failure.cause.message}",
                    failure.cause,
                )
            }
        }

        fun createNewChat() {
            cancelActiveInferenceJob()
            cancelInferenceUseCase()
            _currentChatId.value = null
            savedStateHandle[ChatNavArgs.CHAT_ID] = null
        }

        fun cancelInference(scope: CoroutineScope) {
            cancelActiveInferenceJob()
            cancelInferenceUseCase()
            _currentChatId.value?.let { chatId ->
                scope.launch {
                    stopPipelineUseCase.stopPipeline(chatId.value)
                }
            }
        }

        /**
         * Detach UI/session wiring when the chat view model is cleared (e.g. navigation away).
         * In-flight generation continues on [applicationScope]; [ActiveChatTurnSnapshotPort]
         * holds live state for reattachment when the user returns.
         */
        fun detachOnViewModelCleared() {
            cancelLiveSends()
        }

        private fun cancelActiveInferenceJob() {
            cancelLiveSends()
            inferenceJob?.cancel()
            inferenceJob = null
        }


    }

data class PromptTooLargeFailure(
    val prompt: String,
)

data class MessageNotSavedFailure(
    val chatId: ChatId,
)

private fun AccumulatedMessages.hasNotSavedMessage(): Boolean =
    messages.values.any { snapshot -> snapshot.completedButNotSaved }

private fun AccumulatedMessages.hasCompactionFailure(): Boolean =
    messages.values.any { snapshot ->
        snapshot.isComplete &&
            (
                snapshot.failureKind == ChatInferenceFailureKind.PROMPT_TOO_LARGE ||
                    snapshot.failureErrorCategory == ChatInferenceErrorCategory.PROMPT_TOO_LARGE
            )
    }
