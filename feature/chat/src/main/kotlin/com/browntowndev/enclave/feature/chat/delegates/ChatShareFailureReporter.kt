package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.usecase.share.ShareFailureException
import com.browntowndev.enclave.application.usecase.share.ShareFailureKind
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.feature.chat.chatFailureErrorType
import com.browntowndev.enclave.feature.chat.handleChatFailure
import com.browntowndev.enclave.feature.chat.mapping.ShareErrorCopyMapper

/**
 * Share-failure reporting (ENC-1437 extraction from [ChatShareCoordinator]):
 * maps the typed share failure to presentation copy, records it once as an
 * expected failure at the shell handler, and shows the same copy in the
 * share sheet error state through [onErrorState].
 */
internal class ChatShareFailureReporter(
    private val errorHandler: ViewModelErrorHandler,
    private val onErrorState: (String) -> Unit,
) {
    fun report(
        error: Throwable,
        operationName: String,
    ) {
        val kind =
            (error as? ShareFailureException)?.kind ?: ShareFailureKind.GENERIC
        val copy = ShareErrorCopyMapper.userMessageFor(kind)
        errorHandler.handleChatFailure(
            operationName = operationName,
            userMessage = copy,
            cause = error.cause ?: error,
            devMessage = null,
            errorType = chatFailureErrorType(error),
        )
        onErrorState(copy)
    }
}
