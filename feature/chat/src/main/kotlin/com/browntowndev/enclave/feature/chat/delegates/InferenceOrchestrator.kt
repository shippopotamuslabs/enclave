package com.browntowndev.enclave.feature.chat.delegates

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.application.usecase.chat.ChatInferenceErrorClassifier
import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatNavArgs
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.FileAttachment
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.domain.util.ChatTurnTiming
import com.browntowndev.enclave.application.usecase.chat.ChatUseCases
import com.browntowndev.enclave.domain.model.chat.SubmitPromptRequest
import com.browntowndev.enclave.domain.model.chat.UserPromptResult
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import com.browntowndev.enclave.application.usecase.chat.UpdateChatMessageUseCase
import com.browntowndev.enclave.application.usecase.inference.ActiveChatTurnSnapshotUseCase
import com.browntowndev.enclave.application.usecase.inference.CancelInferenceUseCase
import com.browntowndev.enclave.application.usecase.inference.StopPipelineUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsUseCases
import com.browntowndev.enclave.feature.chat.BuildConfig
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.mapping.ChatInferenceErrorCopyMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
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
@ViewModelScoped
open class InferenceOrchestrator
    @Inject
    constructor(
        private val chatUseCases: ChatUseCases,
        private val settingsUseCases: SettingsUseCases,
        private val cancelInferenceUseCase: CancelInferenceUseCase,
        private val activeChatTurnSnapshotUseCase: ActiveChatTurnSnapshotUseCase,
        private val updateChatMessageUseCase: UpdateChatMessageUseCase,
        private val errorHandler: ViewModelErrorHandler,
        private val savedStateHandle: SavedStateHandle,
        private val stopPipelineUseCase: StopPipelineUseCase,
        @param:ApplicationScope private val applicationScope: CoroutineScope,
        private val loggingPort: LoggingPort,
    ) : ActiveChatIdOwner {
        private val _currentChatId = MutableStateFlow<ChatId?>(null)
        val currentChatId: StateFlow<ChatId?> = _currentChatId.asStateFlow()

        private val _requestedTurnKey = MutableStateFlow<ActiveChatTurnKey?>(null)
        val requestedTurnKey: StateFlow<ActiveChatTurnKey?> = _requestedTurnKey.asStateFlow()

        private val _acknowledgedTurnKeys = MutableStateFlow<Set<ActiveChatTurnKey>>(emptySet())
        val acknowledgedTurnKeys: StateFlow<Set<ActiveChatTurnKey>> = _acknowledgedTurnKeys.asStateFlow()

        private var inferenceJob: Job? = null
        private var sendJob: Job? = null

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
            input: String,
            responseMode: ChatResponseMode,
            selectedImageUris: List<String>,
            fileAttachments: List<FileAttachment>,
            initialChatId: ChatId?,
            onInputCleared: () -> Unit,
        ) {
            cancelActiveInferenceJob()
            cancelInferenceUseCase()

            sendJob?.cancel()
            sendJob =
                scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "chat.message.send",
                    "Failed to send message",
                    "Could not send message. Please try again.",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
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
            _acknowledgedTurnKeys.updateAcknowledgedTurnKeys("sendMessage-unack") { keys ->
                keys - turnKey
            }
            _requestedTurnKey.value = turnKey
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

        private fun hasSendInput(
            input: String,
            selectedImageUris: List<String>,
            fileAttachments: List<FileAttachment>,
        ): Boolean =
            input.isNotBlank() || selectedImageUris.isNotEmpty() || fileAttachments.isNotEmpty()

        private fun buildUserMessage(
            input: String,
            selectedImageUris: List<String>,
            fileAttachments: List<FileAttachment>,
            chatIdForMessage: ChatId?,
        ): Message =
            Message(
                id = MessageId(UUID.randomUUID().toString()),
                chatId = chatIdForMessage,
                content =
                    Content(
                        text = input,
                        imageUris = selectedImageUris,
                        fileAttachments = fileAttachments,
                    ),
                role = Role.USER,
                messageState = MessageState.COMPLETE,
                createdAt = System.currentTimeMillis(),
            )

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
                errorHandler.handleError(
                    ViewModelErrorRequest(
                        operationName = "chat.message.send",
                        classification = FailureClassification.EXPECTED,
                        userMessage = "Could not send message. Please try again.",
                        cause = e,
                        devMessage = "Failed to send message",
                    ),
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
                    errorHandler.coroutineExceptionHandler(
                        "chat.inference.generate",
                        "Inference failed",
                        "Failed to generate response. Please try again.",
                        classification = FailureClassification.EXPECTED,
                    ),
                ) {
                    val hasCompletedResponse =
                        collectGeneration(startGenerationArgs.input, startGenerationArgs.responseMode, startGenerationArgs
                            .backgroundInferenceEnabled, startGenerationArgs.userResult, startGenerationArgs.assistantMessageId)
                    awaitBackgroundTerminal(hasCompletedResponse, startGenerationArgs.backgroundInferenceEnabled, startGenerationArgs
                        .userResult, startGenerationArgs.turnKey)
                }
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
            errorHandler.handleError(
                ViewModelErrorRequest(
                    operationName = "chat.inference.generate",
                    classification = FailureClassification.EXPECTED,
                    userMessage = userMessage,
                    cause = cause,
                    devMessage = "Inference failed",
                ),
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
            finalContent: String? = null,
        ) {
            cancelActiveInferenceJob()
            cancelInferenceUseCase()
            val key = _requestedTurnKey.value ?: activeTurnKey
            key?.let {
                scope.launch(
                    errorHandler.coroutineExceptionHandler(
                        "chat.inference.stop",
                        "Failed to stop inference",
                        "Could not stop the response. Please try again.",
                        classification = FailureClassification.EXPECTED,
                    ),
                ) {
                    if (!finalContent.isNullOrBlank()) {
                        updateChatMessageUseCase.updateMessageContent(it.assistantMessageId, finalContent)
                    }
                    updateChatMessageUseCase.updateMessageState(it.assistantMessageId, MessageState.COMPLETE)
                    activeChatTurnSnapshotUseCase.clear(it)
                    _requestedTurnKey.update { current -> if (current == it) null else current }
                    _acknowledgedTurnKeys.updateAcknowledgedTurnKeys("stopInference") { keys -> keys + it }
                }
            }
        }

        fun acknowledgeTurn(key: ActiveChatTurnKey) {
            _acknowledgedTurnKeys.updateAcknowledgedTurnKeys("acknowledgeTurn") { keys -> keys + key }
            if (_requestedTurnKey.value == key) {
                _requestedTurnKey.update { null }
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
            pruneAcknowledgedTurnKeysToActiveChat(navChatId)
            val requestedKey = _requestedTurnKey.value
            if (requestedKey != null && requestedKey.chatId != navChatId) {
                _requestedTurnKey.value = null
            }
        }

        private fun pruneAcknowledgedTurnKeysToActiveChat(activeChatId: ChatId?) {
            _acknowledgedTurnKeys.updateAcknowledgedTurnKeys("syncActiveChatFromNavigation") { keys ->
                when (activeChatId) {
                    null -> emptySet()
                    else -> keys.filter { key -> key.chatId == activeChatId }.toSet()
                }
            }
        }

        fun createNewChat() {
            cancelActiveInferenceJob()
            cancelInferenceUseCase()
            _requestedTurnKey.value?.let { key ->
                _acknowledgedTurnKeys.updateAcknowledgedTurnKeys("createNewChat") { keys -> keys + key }
            }
            _currentChatId.value = null
            _requestedTurnKey.value = null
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
            sendJob?.cancel()
            sendJob = null
        }

        private fun cancelActiveInferenceJob() {
            sendJob?.cancel()
            sendJob = null
            inferenceJob?.cancel()
            inferenceJob = null
        }

        private inline fun MutableStateFlow<Set<ActiveChatTurnKey>>.updateAcknowledgedTurnKeys(
            via: String,
            crossinline transform: (Set<ActiveChatTurnKey>) -> Set<ActiveChatTurnKey>,
        ) {
            update { keys ->
                val newKeys = transform(keys)
                if (BuildConfig.DEBUG) {
                    loggingPort.debug(
                        "InfOrch",
                        "ackUpdate from=${keys.map { it.assistantMessageId.value.take(4) }} " +
                            "to=${newKeys.map { it.assistantMessageId.value.take(4) }} via=$via",
                    )
                }
                newKeys
            }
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
                snapshot.failureErrorCategory == ChatInferenceErrorCategory.PROMPT_TOO_LARGE ||
                    snapshot.content.contains(ChatInferenceErrorCopyMapper.PROMPT_TOO_LARGE_TITLE) ||
                    ChatInferenceErrorClassifier.classifyMessage(snapshot.content).category ==
                    ChatInferenceErrorCategory.PROMPT_TOO_LARGE
            )
    }
