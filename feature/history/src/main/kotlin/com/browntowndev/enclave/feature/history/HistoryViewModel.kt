package com.browntowndev.enclave.feature.history
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.chat.DeleteChatUseCase
import com.browntowndev.enclave.application.usecase.chat.GetAllChatsUseCase
import com.browntowndev.enclave.application.usecase.chat.RenameChatUseCase
import com.browntowndev.enclave.application.usecase.chat.SearchChatsUseCase
import com.browntowndev.enclave.application.usecase.chat.TogglePinChatUseCase
import com.browntowndev.enclave.application.usecase.library.ObserveAllLibraryItemsUseCase
import com.browntowndev.enclave.application.usecase.library.SetLibraryItemPinnedToHistoryUseCase
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.ChatId
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * ViewModel for the History screen.
 * Wires the UI to the repository via use cases.
 */
/** Collaborators for [HistoryViewModel], bundled to keep its contract small. */
data class HistoryViewModelDeps
    @Inject
    constructor(
    val getAllChatsUseCase: GetAllChatsUseCase,
    val searchChatsUseCase: SearchChatsUseCase,
    val deleteChatUseCase: DeleteChatUseCase,
    val renameChatUseCase: RenameChatUseCase,
    val togglePinChatUseCase: TogglePinChatUseCase,
    val observeAllLibraryItemsUseCase: ObserveAllLibraryItemsUseCase,
    val setPinnedToHistoryUseCase: SetLibraryItemPinnedToHistoryUseCase,
    val errorHandler: ViewModelErrorHandler,
)

@HiltViewModel
class HistoryViewModel
    @Inject
    constructor(
        private val deps: HistoryViewModelDeps,
    ) : ViewModel() {
        private val getAllChatsUseCase = deps.getAllChatsUseCase
        private val searchChatsUseCase = deps.searchChatsUseCase
        private val deleteChatUseCase = deps.deleteChatUseCase
        private val renameChatUseCase = deps.renameChatUseCase
        private val togglePinChatUseCase = deps.togglePinChatUseCase
        private val setPinnedToHistoryUseCase = deps.setPinnedToHistoryUseCase
        private val errorHandler = deps.errorHandler
        private val _searchQuery = MutableStateFlow("")

        fun onSearchQueryChange(query: String) {
            _searchQuery.update { query }
        }

        private data class CategorizedChats(
            val pinned: List<HistoryChat>,
            val other: List<HistoryChat>,
        )

        // Pinned-to-History documents (ENC-1095): History is a consumer of
        // the LibraryItem flag; documents only show outside chat search.
        private val pinnedDocumentsFlow =
            deps.observeAllLibraryItemsUseCase()
                .map { items ->
                    val nowMillis = System.currentTimeMillis()
                    items
                        .filter { it.pinnedToHistory && it.segment == LibrarySegment.DOCUMENTS }
                        .sortedByDescending { it.modifiedAt }
                        .map { it.toHistoryDocument(nowMillis) }
                }.catch { emit(emptyList()) }

        @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
        val uiState: StateFlow<HistoryUiState> =
            combine(
                _searchQuery,
                _searchQuery
                    .debounce(300L)
                    .flatMapLatest { query ->
                        if (query.isBlank()) {
                            getAllChatsUseCase().catch { emit(emptyList()) }
                        } else {
                            searchChatsUseCase(query).catch { emit(emptyList()) }
                        }
                    }.map { chats -> categorizeChats(chats) },
                pinnedDocumentsFlow,
            ) { query, categorized, pinnedDocuments ->
                HistoryUiState(
                    pinnedChats = categorized.pinned,
                    pinnedDocuments = if (query.isBlank()) pinnedDocuments else emptyList(),
                    otherChats = categorized.other,
                    isLoading = false,
                    searchQuery = query,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = HistoryUiState(isLoading = true),
            )

        private fun categorizeChats(chats: List<Chat>): CategorizedChats {
            val sorted =
                chats.sortedWith(
                    compareByDescending<Chat> { it.pinned }
                        .thenByDescending { it.lastModified },
                )
            val partitioned = sorted.partition { it.pinned }
            return CategorizedChats(
                pinned = partitioned.first.map { it.toHistoryChat() },
                other = partitioned.second.map { it.toHistoryChat() },
            )
        }

        fun deleteChat(id: ChatId) {
            runHistoryAction(
                operationName = "chat.history.delete",
                userMessage = "Failed to delete chat",
                devMessage = "Failed to delete chat",
            ) {
                deleteChatUseCase(id)
            }
        }

        fun renameChat(
            id: ChatId,
            newName: String,
        ) {
            runHistoryAction(
                operationName = "chat.history.rename",
                userMessage = "Failed to rename chat",
                devMessage = "Failed to rename chat",
            ) {
                renameChatUseCase(id, newName)
            }
        }

        fun pinChat(id: ChatId) = togglePin(id)

        fun unpinChat(id: ChatId) = togglePin(id)

        fun unpinDocument(itemId: String) {
            runHistoryAction(
                operationName = "library.history.unpin",
                userMessage = "Failed to unpin document",
                devMessage = "Failed to unpin document",
            ) {
                setPinnedToHistoryUseCase(itemId, false)
            }
        }

        private fun togglePin(id: ChatId) {
            runHistoryAction(
                operationName = "chat.history.pin",
                userMessage = "Failed to update pin status",
                devMessage = "Failed to update pin status",
            ) {
                togglePinChatUseCase(id)
            }
        }

        private fun runHistoryAction(
            operationName: String,
            userMessage: String,
            devMessage: String,
            block: suspend () -> Unit,
        ) {
            viewModelScope.launch {
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errorHandler.handleHistoryFailure(
                        operationName = operationName,
                        userMessage = userMessage,
                        cause = e,
                        devMessage = devMessage,
                    )
                }
            }
        }
    }
