package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.domain.model.cac.CacToolErrorCode
import com.browntowndev.enclave.domain.model.cac.CacToolOutcome
import com.browntowndev.enclave.domain.model.cac.CacToolSoftFailure
import com.browntowndev.enclave.domain.model.cac.cacWorkspacePathRejectionReason
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolParameters

internal fun decodedParamsAndChatId(request: ToolCallRequest): Pair<ToolParameters, ChatId> {
    val params =
        request.parameters
            ?: throw IllegalStateException(
                "${request.toolName} parameters must be decoded by the adapter before delegation",
            )
    val chatId =
        request.chatId
            ?: throw IllegalStateException("${request.toolName} requires a chat id")
    return params to chatId
}

internal fun invalidArgumentOutcome(message: String): CacToolOutcome.SoftFailure =
    CacToolOutcome.SoftFailure(CacToolSoftFailure(CacToolErrorCode.INVALID_ARGUMENT, message))

internal fun invalidPathOutcome(path: String): CacToolOutcome.SoftFailure? {
    val reason = cacWorkspacePathRejectionReason(path)
    val outcome =
        reason?.let {
            CacToolOutcome.SoftFailure(
                CacToolSoftFailure(
                    CacToolErrorCode.INVALID_PATH,
                    "Invalid path '$path': $it. Paths must be relative to the coding session workspace.",
                ),
            )
        }
    return outcome
}

internal const val MAX_STREAM_CHARS = 6_000
internal const val MAX_READ_CHARS = 12_000
internal const val DEFAULT_MAX_LINES = 200
internal const val MAX_MAX_LINES = 2_000
