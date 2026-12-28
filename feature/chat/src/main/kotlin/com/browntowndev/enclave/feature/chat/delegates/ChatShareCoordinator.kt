package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.usecase.share.ImportSharedChatUseCase
import com.browntowndev.enclave.application.usecase.share.ShareChatUseCase
import com.browntowndev.enclave.application.usecase.share.ShareFailureException
import com.browntowndev.enclave.application.usecase.share.ShareFailureKind
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.share.ShareOption
import com.browntowndev.enclave.domain.model.share.SharedChat
import com.browntowndev.enclave.feature.chat.chatFailureErrorType
import com.browntowndev.enclave.feature.chat.ShareState
import com.browntowndev.enclave.feature.chat.ShareUiEvent
import com.browntowndev.enclave.feature.chat.mapping.ShareErrorCopyMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Pure presentation controller (ENC-525 classification): share/import flows run entirely behind ShareChatUseCase/ImportSharedChatUseCase. */
// ENC-943 (TooManyFunctions, 11 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
class ChatShareCoordinator
    @Inject
    constructor(
        private val shareChatUseCase: ShareChatUseCase,
        private val importSharedChatUseCase: ImportSharedChatUseCase,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        private companion object {
            const val SHARED_CHAT_UNAVAILABLE_MESSAGE = "This shared chat is unavailable. Check the link and try again."
        }

        private val _shareState = MutableStateFlow<ShareState>(ShareState.Idle)
        val shareState: StateFlow<ShareState> = _shareState.asStateFlow()

        private val _shareUiEvents = Channel<ShareUiEvent>(Channel.BUFFERED)
        val shareUiEvents: Flow<ShareUiEvent> = _shareUiEvents.receiveAsFlow()

        private val _isReadOnly = MutableStateFlow(false)
        val isReadOnly: StateFlow<Boolean> = _isReadOnly.asStateFlow()

        private val _sharedMessages = MutableStateFlow<List<Message>>(emptyList())
        val sharedMessages: StateFlow<List<Message>> = _sharedMessages.asStateFlow()

        private val shareUrlCache = mutableMapOf<ShareOption, String>()
        private var cachedChatId: ChatId? = null
        private var pendingShareMessageId: MessageId? = null
        private var pendingImport: SharedChat? = null
        private var importJob: Job? = null
        private var importToken: Any? = null

        // Generation of the most recent load. Confirm, cancel, import settle,
        // and chat changes bump it, so a load launched earlier whose result
        // arrives late is dropped instead of resurrecting a settled import.
        private var loadGeneration = 0

        fun onActiveChatChanged(chatId: ChatId?) {
            if (cachedChatId == chatId) return
            cachedChatId = chatId
            shareUrlCache.clear()
            pendingShareMessageId = null
            pendingImport = null
            importJob?.cancel()
            importJob = null
            importToken = null
            loadGeneration++
            if (_shareState.value !is ShareState.Idle) {
                _shareState.value = ShareState.Idle
            }
        }

        fun onShareClick(
            messageId: MessageId,
            chatId: ChatId?,
        ) {
            pendingShareMessageId = messageId
            val resolvedChatId = chatId ?: return
            val option = ShareOption.SingleTurn(resolvedChatId, messageId)
            val cachedUrl = shareUrlCache[option]
            if (cachedUrl != null) {
                _shareState.value = ShareState.Success(cachedUrl)
            } else {
                _shareState.value = ShareState.ShowingSheet
            }
        }

        fun onShareTurn(
            scope: CoroutineScope,
            chatId: ChatId?,
        ) {
            val resolvedChatId = chatId ?: return
            val messageId = pendingShareMessageId ?: return
            val option = ShareOption.SingleTurn(resolvedChatId, messageId)
            scope.launch {
                _shareState.value = ShareState.Loading
                shareChatUseCase(option)
                    .onSuccess { sharedChat ->
                        shareUrlCache[option] = sharedChat.shareUrl
                        _shareState.value = ShareState.Success(sharedChat.shareUrl)
                        _shareUiEvents.trySend(ShareUiEvent.OpenShareSheet(sharedChat.shareUrl))
                    }.onFailure { error ->
                        reportShareFailure(error, operationName = "chat.share.create")
                    }
            }
        }

        fun onShareFullChat(
            scope: CoroutineScope,
            chatId: ChatId?,
        ) {
            val resolvedChatId = chatId ?: return
            val option = ShareOption.FullConversation(resolvedChatId)
            scope.launch {
                val cachedUrl = shareUrlCache[option]
                if (cachedUrl != null) {
                    _shareState.value = ShareState.Success(cachedUrl)
                    _shareUiEvents.trySend(ShareUiEvent.OpenShareSheet(cachedUrl))
                    return@launch
                }
                _shareState.value = ShareState.Loading
                shareChatUseCase(option)
                    .onSuccess { sharedChat ->
                        shareUrlCache[option] = sharedChat.shareUrl
                        _shareState.value = ShareState.Success(sharedChat.shareUrl)
                        _shareUiEvents.trySend(ShareUiEvent.OpenShareSheet(sharedChat.shareUrl))
                    }.onFailure { error ->
                        reportShareFailure(error, operationName = "chat.share.create")
                    }
            }
        }

        fun onDismissShareSheet() {
            pendingShareMessageId = null
            _shareState.value = ShareState.Idle
        }

        fun onLoadSharedChat(
            scope: CoroutineScope,
            shareId: String,
            decryptionKey: String? = null,
        ) {
            // While an import is in flight, a new load must not clobber the
            // tracked job or the pending-import state it is consuming.
            if (importJob?.isActive == true) return
            val generation = ++loadGeneration
            scope.launch {
                shareChatUseCase
                    .getSharedChat(shareId, decryptionKey)
                    .onSuccess { sharedChat ->
                        if (!isStaleLoad(generation)) applyLoadedSharedChat(sharedChat)
                    }.onFailure { error ->
                        if (!isStaleLoad(generation)) {
                            reportShareFailure(error, operationName = "chat.share.load")
                        }
                    }
            }
        }

        // The load may have been launched before a confirm started an
        // import; ignore its result then too. The generation check also
        // covers a result arriving after that import already settled
        // (finished, cancelled, or failed), when importJob is inactive
        // again and the guards above no longer apply.
        private fun isStaleLoad(generation: Int): Boolean =
            generation != loadGeneration || importJob?.isActive == true

        private fun applyLoadedSharedChat(sharedChat: SharedChat?) {
            if (sharedChat != null) {
                pendingImport = sharedChat
                _shareState.value =
                    ShareState.PendingImportConfirmation(messageCount = sharedChat.messages.size)
            } else {
                _shareState.value = ShareState.Error(SHARED_CHAT_UNAVAILABLE_MESSAGE)
            }
        }

        fun onConfirmSharedChatImport(scope: CoroutineScope) {
            // Consume the pending import synchronously so a second confirm
            // (double-tap) is a no-op and cannot duplicate the chat.
            val sharedChat = pendingImport ?: return
            pendingImport = null
            // Invalidate loads launched before this confirm: their late
            // results must not resurrect the confirmation after the import
            // this confirm starts has settled.
            loadGeneration++
            _shareState.value =
                ShareState.PendingImportConfirmation(
                    messageCount = sharedChat.messages.size,
                    isImporting = true,
                )
            // Token is assigned before launch so eager dispatchers that run
            // the body inline still pass the currency guard below.
            val token = Any()
            importToken = token
            importJob =
                scope.launch {
                    try {
                        val chatId = importSharedChatUseCase(sharedChat)
                        // Cancel/supersede may have landed while the import
                        // was in flight; suppress the navigation event then.
                        if (importToken !== token || coroutineContext[Job]?.isCancelled == true) return@launch
                        importJob = null
                        importToken = null
                        loadGeneration++
                        _shareState.value = ShareState.Idle
                        _shareUiEvents.trySend(ShareUiEvent.ImportedChat(chatId.value))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (importToken !== token) return@launch
                        importJob = null
                        importToken = null
                        loadGeneration++
                        // The pending import was already consumed at confirm.
                        // Leave it cleared so Error state and pendingImport
                        // stay consistent: no stranded pending import with no
                        // dialog to confirm it. The user re-opens the share
                        // link to retry the import.
                        _shareState.value =
                            ShareState.Error(
                                e.message ?: ShareErrorCopyMapper.userMessageFor(ShareFailureKind.GENERIC),
                            )
                    }
                }
        }

        fun onCancelSharedChatImport() {
            importJob?.cancel()
            importJob = null
            importToken = null
            loadGeneration++
            pendingImport = null
            _shareState.value = ShareState.Idle
        }

        /**
         * Maps the typed share failure to presentation copy (ENC-275), records
         * it once as an expected failure at the shell handler, and shows the
         * same copy in the share sheet error state.
         */
        private fun reportShareFailure(
            error: Throwable,
            operationName: String,
        ) {
            val kind =
                (error as? ShareFailureException)?.kind ?: ShareFailureKind.GENERIC
            val copy = ShareErrorCopyMapper.userMessageFor(kind)
            errorHandler.handleError(
                ViewModelErrorRequest(
                    operationName = operationName,
                    classification = FailureClassification.EXPECTED,
                    userMessage = copy,
                    cause = error.cause ?: error,
                    errorType = chatFailureErrorType(error),
                ),
            )
            _shareState.value = ShareState.Error(copy)
        }
    }
