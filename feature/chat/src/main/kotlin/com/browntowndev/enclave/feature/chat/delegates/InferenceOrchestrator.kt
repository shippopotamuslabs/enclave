package com.browntowndev.enclave.feature.chat.delegates

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.core.support.debuglog.DebugLog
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
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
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
import com.browntowndev.enclave.application.usecase.chat.ChatSendRoute
import com.browntowndev.enclave.application.usecase.chat.RouteChatSendUseCase
import com.browntowndev.enclave.application.usecase.chat.QueuedSteer
import com.browntowndev.enclave.application.usecase.chat.SteerComposerUseCase
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.application.usecase.inference.ActiveChatTurnSnapshotUseCase
import com.browntowndev.enclave.application.usecase.inference.CancelInferenceUseCase
import com.browntowndev.enclave.application.usecase.inference.StopPipelineUseCase
import com.browntowndev.enclave.application.usecase.cac.PullCacArtifactsAfterTurnUseCase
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

data class SendMessageRequest(
    val input: String,
    val responseMode: ChatResponseMode,
    val selectedImageUris: List<String>,
    val fileAttachments: List<FileAttachment>,
    val initialChatId: ChatId?,
)

/** Send-pipeline controller (ENC-525 classification): chat-session read-model composition moved to ChatSessionInteractor; snapshot/chat/pipeline access now runs behind use cases (ENC-651). */
// ENC-943 (LargeClass, 344 lines): Large cohesive implementation/facade over delegated logic.; grouping rejected: splitting would scatter one lifecycle across classes.
// ENC-1437 (TooManyFunctions, kept): send-pipeline lifecycle surface (send/cancel/steer/settle); splitting it would scatter one turn lifecycle across classes.
@Suppress("LargeClass", "TooManyFunctions")
@ViewModelScoped
open class InferenceOrchestrator
    // ENC-1437 (LongParameterList, kept): Hilt DI constructor; each parameter is a distinct port/use case and a holder would hide the injected graph from its provision site.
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
        private val stopPipelineUseCase: StopPipelineUseCase,
        @param:ApplicationScope private val applicationScope: CoroutineScope,
        private val steerComposer: SteerComposerUseCase = SteerComposerUseCase.inactive(),
        private val pullCacArtifactsAfterTurnUseCase: PullCacArtifactsAfterTurnUseCase =
            PullCacArtifactsAfterTurnUseCase.inactive(),
    ) : ActiveChatIdOwner {
        // Built from the one injected composer (ENC-1251 review F1): a ctor
        // parameter would let Hilt construct a second, split SteerComposerUseCase
        // for the router while this class kept its own for observe/retract.
        private val routeChatSendUseCase = RouteChatSendUseCase(steerComposer)

        private val _currentChatId = MutableStateFlow<ChatId?>(null)
        val currentChatId: StateFlow<ChatId?> = _currentChatId.asStateFlow()

        fun observeQueuedSteers(chatId: ChatId): Flow<List<QueuedSteer>> = steerComposer.observeQueue(chatId)

        suspend fun retractSteer(
            chatId: ChatId,
            steerId: SteerId,
        ): String? = steerComposer.retractSteer(chatId, steerId)

        suspend fun updateSteerText(
            chatId: ChatId,
            steerId: SteerId,
            text: String,
        ): Boolean = steerComposer.updateSteerText(chatId, steerId, text)

        suspend fun updateSteerTextAndRelease(
            chatId: ChatId,
            steerId: SteerId,
            text: String,
        ): Boolean = steerComposer.updateSteerTextAndRelease(chatId, steerId, text)

        suspend fun setSteerHeld(
            chatId: ChatId,
            steerId: SteerId,
            held: Boolean,
        ): Boolean = steerComposer.setSteerHeld(chatId, steerId, held)

        private var inferenceJob: Job? = null
        private var activeTurnChatId: ChatId? = null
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

        fun sendMessage(
            scope: CoroutineScope,
            request: SendMessageRequest,
            onInputCleared: () -> Unit,
        ) {
            val input = request.input
            val responseMode = request.responseMode
            val selectedImageUris = request.selectedImageUris
            val fileAttachments = request.fileAttachments
            val initialChatId = request.initialChatId
            val previousSend = sendJob
            sendJob =
                scope.launch(
                errorHandler.chatCoroutineExceptionHandler(
                    "chat.message.send",
                    "Failed to send message",
                    "Could not send message. Please try again.",
                ),
            ) {
                // Send routing lives in RouteChatSendUseCase (ENC-1251): this
                // delegate only clears the draft on a landed steer and starts
                // the new turn when the router says so.
                when (
                    routeChatSendUseCase.route(
                        chatIdProvider = { _currentChatId.value ?: initialChatId },
                        text = input,
                        hasAttachments = selectedImageUris.isNotEmpty() || fileAttachments.isNotEmpty(),
                        previousSend = previousSend,
                        isInferenceActive = { inferenceJob?.isActive == true },
                    )
                ) {
                    ChatSendRoute.Steered -> onInputCleared()
                    ChatSendRoute.KeptDraft,
                    ChatSendRoute.DroppedWhileGenerating,
                    -> Unit
                    ChatSendRoute.StartNewTurn ->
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
                }
            }.rememberSend()
        }

        private fun Job.rememberSend() = also { job -> liveSends += job; job.invokeOnCompletion { liveSends.remove(job) } }

        private fun cancelLiveSends() { liveSends.toList().forEach { it.cancel() }; liveSends.clear(); sendJob = null }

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
            val job =
                applicationScope.launch(
                    errorHandler.chatCoroutineExceptionHandler(
                        "chat.inference.generate",
                        "Inference failed",
                        "Failed to generate response. Please try again.",
                    ),
                ) {
                    val collected =
                        collectGeneration(startGenerationArgs.input, startGenerationArgs.responseMode, startGenerationArgs
                            .backgroundInferenceEnabled, startGenerationArgs.userResult, startGenerationArgs.assistantMessageId)
                    val terminal =
                        if (collected.completed) {
                            collected
                        } else {
                            awaitBackgroundTerminal(
                                startGenerationArgs.backgroundInferenceEnabled,
                                startGenerationArgs.userResult,
                                startGenerationArgs.turnKey,
                                startGenerationArgs.assistantMessageId,
                            )
                        }
                    // Turn-end CAC artifact pull (ENC-1357): exactly once per
                    // completed turn, on either the foreground-collect or
                    // the background-snapshot terminal path. The use case
                    // gates on successful completion (failed/blocked turns
                    // never pull) and reads the terminal snapshot when the
                    // persisted row cannot carry the coding-tool evidence
                    // (a finished-but-not-saved turn). A missing snapshot
                    // falls back to the persisted-message gate.
                    if (terminal.completed) {
                        pullArtifactsAfterTurn(
                            chatId = startGenerationArgs.userResult.chatId,
                            assistantMessageId = startGenerationArgs.assistantMessageId,
                            terminalSnapshot = terminal.assistantSnapshot,
                        )
                    }
                    startDegradedFollowUp(startGenerationArgs)
                }
            inferenceJob = job
            activeTurnChatId = startGenerationArgs.userResult.chatId
            job.invokeOnCompletion {
                if (inferenceJob === job) activeTurnChatId = null
            }
        }

        /** True while [inferenceJob] is the running turn for [chatId]. */
        private fun hasActiveTurnFor(chatId: ChatId): Boolean =
            activeTurnChatId == chatId && inferenceJob?.isActive == true

        /**
         * True when another coroutine's turn for [chatId] is active. The
         * chat-open drain must defer to that turn's settle; the settle
         * drain itself runs inside [inferenceJob] and never defers to self.
         */
        private suspend fun isOtherTurnActiveFor(chatId: ChatId): Boolean =
            hasActiveTurnFor(chatId) && inferenceJob !== currentCoroutineContext()[Job]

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
            withDegradedFollowUpHandling(chatId) {
                steerComposer.awaitSessionRemoved(args.turnKey)
                if (_currentChatId.value != chatId) return@withDegradedFollowUpHandling
                drainDegradedFollowUp(
                    chatId = chatId,
                    responseMode = args.responseMode,
                    backgroundInferenceEnabled = args.backgroundInferenceEnabled,
                )
            }
        }

        /** Shared failure handling for both degraded-follow-up drain entry points (ENC-1265). */
        private suspend fun withDegradedFollowUpHandling(
            chatId: ChatId,
            block: suspend () -> Unit,
        ) {
            try {
                currentCoroutineContext().ensureActive()
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w(
                    "InferenceOrchestrator",
                    "Degraded steer follow-up failed for chat=${chatId.value}; " +
                        "handoff stays pending: ${e.message}",
                    e,
                )
            }
        }

        /**
         * Drains the pending degraded queue for [chatId] (ENC-1265): stale
         * entries are acknowledged without starting, the first ready entry
         * starts exactly one follow-up turn, and nothing pending returns.
         * Shared by the live settle path and the chat-open reconciled path
         * so both obey the same freshness rules and current-chat guard.
         */
        private suspend fun drainDegradedFollowUp(
            chatId: ChatId,
            responseMode: ChatResponseMode,
            backgroundInferenceEnabled: Boolean,
        ) {
            // Serialized (ENC-1265): a live settle drain and a chat-open
            // drain must never prepare the same handoff concurrently.
            degradedFollowUpMutex.withLock {
                while (true) {
                    if (_currentChatId.value != chatId) return
                    when (val prep = steerComposer.prepareDegradedFollowUp(chatId)) {
                        DegradedFollowUpPrep.None -> return
                        is DegradedFollowUpPrep.Stale -> {
                            if (!steerComposer.acknowledgeDegradedHandoff(chatId, prep.handoff.id)) return
                        }
                        is DegradedFollowUpPrep.Ready -> {
                            startFollowUpTurn(
                                chatId = chatId,
                                prep = prep,
                                responseMode = responseMode,
                                backgroundInferenceEnabled = backgroundInferenceEnabled,
                            )
                            return
                        }
                    }
                }
            }
        }

        /**
         * Starts the follow-up turn for a reconciled degraded steer on chat
         * open (ENC-1265). App-start reconcile only degrades and stashes;
         * starting needs a current chat, settings, and this orchestrator,
         * so the start waits for the chat to open. A running turn for this
         * chat keeps ownership: its settle drains the queue instead. A
         * turn for another chat does not defer this chat. Failures leave
         * the handoff pending for the next chat open.
         */
        private suspend fun startReconciledFollowUp(chatId: ChatId) {
            if (_currentChatId.value != chatId) return
            if (hasActiveTurnFor(chatId)) return
            withDegradedFollowUpHandling(chatId) {
                val settings = settingsUseCases.getSettings().first()
                drainDegradedFollowUp(
                    chatId = chatId,
                    responseMode = ChatResponseMode.Default,
                    backgroundInferenceEnabled = settings.backgroundInferenceEnabled,
                )
            }
        }

        private suspend fun startFollowUpTurn(
            chatId: ChatId,
            prep: DegradedFollowUpPrep.Ready,
            responseMode: ChatResponseMode,
            backgroundInferenceEnabled: Boolean,
        ) {
            if (_currentChatId.value != chatId) return
            // A user send may have started a turn for this chat during the
            // drain suspensions. Defer without acknowledging; that turn's
            // settle drain picks the handoff up.
            if (isOtherTurnActiveFor(chatId)) return
            val nextAssistantMessageId = MessageId(UUID.randomUUID().toString())
            chatUseCases.createAssistantPlaceholder(
                chatId = chatId,
                userMessageCreatedAtMillis = prep.userMessageCreatedAtMillis,
                assistantMessageId = nextAssistantMessageId,
            )
            // No current-chat guard past this point: the placeholder exists,
            // so generation must follow even if the user navigated away
            // during the write. Returning here would orphan the placeholder
            // and read Stale on the next open, losing the steer. Generation
            // runs on applicationScope independent of the current chat.
            if (isOtherTurnActiveFor(chatId)) return
            startGeneration(
                startGenerationArgs =
                    StartGenerationArgs(
                        input = prep.handoff.plainUserText,
                        responseMode = responseMode,
                        backgroundInferenceEnabled = backgroundInferenceEnabled,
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
        ): TurnTerminal {
            var compactionFailureReported = false
            var notSavedFailureReported = false
            var hasCompletedResponse = false
            var assistantSnapshot: MessageSnapshot? = null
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
                    accumulatedMessages.messages[assistantMessageId]
                        ?.takeIf { it.isComplete }
                        ?.let { assistantSnapshot = it }
                }
            return TurnTerminal(completed = hasCompletedResponse, assistantSnapshot = assistantSnapshot)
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

        /**
         * Completed terminal observed on the background snapshot wait
         * (ENC-1357): the published snapshots are the same projected
         * terminal states the foreground collect emits, so the
         * assistant snapshot carries the transcript evidence (including
         * a finished-but-not-saved turn) on this path too.
         */
        private suspend fun awaitBackgroundTerminal(
            backgroundInferenceEnabled: Boolean,
            userResult: UserPromptResult,
            turnKey: ActiveChatTurnKey,
            assistantMessageId: MessageId,
        ): TurnTerminal {
            // When background inference is enabled, the flow returns immediately
            // after starting the service. The actual response is published via
            // the snapshot port — observe it for the completed message.
            if (!backgroundInferenceEnabled) return TurnTerminal(completed = false, assistantSnapshot = null)
            val terminalSnapshot =
                activeChatTurnSnapshotUseCase.observe(turnKey)
                    .firstOrNull { snapshot ->
                        snapshot?.messages?.values
                            ?.any { it.isComplete } == true
                    }
            if (terminalSnapshot?.hasNotSavedMessage() == true) {
                _messageNotSavedFailures.send(MessageNotSavedFailure(chatId = userResult.chatId))
            }
            return TurnTerminal(
                completed = terminalSnapshot != null,
                assistantSnapshot =
                    terminalSnapshot?.messages?.get(assistantMessageId)?.takeIf { it.isComplete },
            )
        }

        /**
         * Best-effort turn-end CAC pull (ENC-1357): a pull failure must
         * never fail the completed turn — the lifecycle backstop
         * WorkManager job retries the pull (ENC-1091 contract).
         */
        private suspend fun pullArtifactsAfterTurn(
            chatId: ChatId,
            assistantMessageId: MessageId,
            terminalSnapshot: MessageSnapshot?,
        ) {
            try {
                pullCacArtifactsAfterTurnUseCase(chatId, assistantMessageId, terminalSnapshot)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w(
                    "InferenceOrchestrator",
                    "Turn-end CAC artifact pull failed for chat=${chatId.value}; " +
                        "backstop will retry: ${e.message}",
                    e,
                )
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

        private val degradedFollowUpMutex = Mutex()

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
                        DebugLog.w(
                            "InferenceOrchestrator",
                            "Dead-turn reconciliation could not degrade steer " +
                                "${failure.steerId?.value} for chat=${navChatId.value}; " +
                                "will retry on next chat open: ${failure.cause.message}",
                            failure.cause,
                        )
                    }
                    // ENC-1265: a reconciled degraded steer auto-starts its
                    // follow-up turn on chat open, through the same
                    // freshness-checked drain as a live settle. The
                    // current-chat guard inside applies; a chat that is no
                    // longer open keeps its handoff pending.
                    startReconciledFollowUp(navChatId)
                } catch (e: CancellationException) {
                    // ENC-1255: drainOutcome is non-suspending, so it still
                    // runs here in the cancelled coroutine. Log the rows
                    // degraded before the throw, then rethrow unchanged.
                    logDrainedSteerFailures(navChatId)
                    throw e
                } catch (e: Exception) {
                    logDrainedSteerFailures(navChatId)
                    DebugLog.w(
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
                DebugLog.w(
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
            activeTurnChatId = null
        }


    }

/**
 * Terminal outcome of one generation collect (ENC-1357): [completed] is
 * the any-message-complete predicate the pull trigger has always used;
 * [assistantSnapshot] is the producing message's own terminal snapshot
 * when it completed, threaded into the pull as coding-tool evidence.
 */
private data class TurnTerminal(
    val completed: Boolean,
    val assistantSnapshot: MessageSnapshot?,
)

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
