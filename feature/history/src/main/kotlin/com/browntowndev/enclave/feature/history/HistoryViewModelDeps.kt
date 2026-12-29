package com.browntowndev.enclave.feature.history

import com.browntowndev.enclave.application.usecase.chat.DeleteChatUseCase
import com.browntowndev.enclave.application.usecase.chat.GetAllChatsUseCase
import com.browntowndev.enclave.application.usecase.chat.RenameChatUseCase
import com.browntowndev.enclave.application.usecase.chat.SearchChatsUseCase
import com.browntowndev.enclave.application.usecase.chat.TogglePinChatUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.application.usecase.library.ObserveLibraryItemsUseCase
import com.browntowndev.enclave.application.usecase.library.SetLibraryItemPinnedToHistoryUseCase
import javax.inject.Inject

/**
 * Collaborators for [HistoryViewModel], bundled so the ViewModel constructor
 * stays under the parameter limit without a suppression (ENC-897).
 */
data class HistoryViewModelDeps
    @Inject
    constructor(
        val getAllChatsUseCase: GetAllChatsUseCase,
        val searchChatsUseCase: SearchChatsUseCase,
        val deleteChatUseCase: DeleteChatUseCase,
        val renameChatUseCase: RenameChatUseCase,
        val togglePinChatUseCase: TogglePinChatUseCase,
        val observeLibraryItemsUseCase: ObserveLibraryItemsUseCase,
        val setPinnedToHistoryUseCase: SetLibraryItemPinnedToHistoryUseCase,
        val errorHandler: ViewModelErrorHandler,
    )
