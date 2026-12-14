package com.browntowndev.enclave.feature.history
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.chat.DeleteChatUseCase
import com.browntowndev.enclave.application.usecase.chat.GetAllChatsUseCase
import com.browntowndev.enclave.application.usecase.chat.RenameChatUseCase
import com.browntowndev.enclave.application.usecase.chat.SearchChatsUseCase
import com.browntowndev.enclave.application.usecase.chat.TogglePinChatUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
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
@HiltViewModel
class HistoryViewModel
    @Inject
    constructor(
        private val getAllChatsUseCase: GetAllChatsUseCase,
        private val searchChatsUseCase: SearchChatsUseCase,
        private val deleteChatUseCase: DeleteChatUseCase,
        private val renameChatUseCase: RenameChatUseCase,
        private val togglePinChatUseCase: TogglePinChatUseCase,
        private val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        private val _searchQuery = MutableStateFlow("")

        fun onSearchQueryChange(query: String) {
            _searchQuery.update { query }
        }

        private data class CategorizedChats(
            val pinned: List<HistoryChat>,
            val other: List<HistoryChat>,
        )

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
            ) { query, categorized ->
                HistoryUiState(
                    pinnedChats = categorized.pinned,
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
            viewModelScope.launch {
                try {
                    deleteChatUseCase(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errorHandler.handleError(
                        ViewModelErrorRequest(
                            operationName = "chat.history.delete",
                            classification = FailureClassification.EXPECTED,
                            userMessage = "Failed to delete chat",
                            cause = e,
                            devMessage = "Failed to delete chat",
                        ),
                    )
                }
            }
        }

        fun renameChat(
            id: ChatId,
            newName: String,
        ) {
            viewModelScope.launch {
                try {
                    renameChatUseCase(id, newName)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errorHandler.handleError(
                        ViewModelErrorRequest(
                            operationName = "chat.history.rename",
                            classification = FailureClassification.EXPECTED,
                            userMessage = "Failed to rename chat",
                            cause = e,
                            devMessage = "Failed to rename chat",
                        ),
                    )
                }
            }
        }

        fun pinChat(id: ChatId) = togglePin(id)

        fun unpinChat(id: ChatId) = togglePin(id)

        private fun togglePin(id: ChatId) {
            viewModelScope.launch {
                try {
                    togglePinChatUseCase(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errorHandler.handleError(
                        ViewModelErrorRequest(
                            operationName = "chat.history.pin",
                            classification = FailureClassification.EXPECTED,
                            userMessage = "Failed to update pin status",
                            cause = e,
                            devMessage = "Failed to update pin status",
                        ),
                    )
                }
            }
        }
    }
