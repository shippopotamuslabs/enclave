package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.application.usecase.share.ShareFailureKind

/**
 * Presentation copy for typed share failures (ENC-275). Every string is
 * relocated verbatim from the former application-layer `ShareFailureMapper`.
 */
object ShareErrorCopyMapper {
    fun userMessageFor(kind: ShareFailureKind): String =
        when (kind) {
            ShareFailureKind.GENERIC -> "Couldn't share this conversation. Please try again."
            ShareFailureKind.SIGN_IN_REQUIRED -> "Sign in to share conversations."
            ShareFailureKind.NETWORK -> "Check your internet connection and try again."
            ShareFailureKind.MESSAGE_NOT_FOUND ->
                "That message couldn't be found. Try again from the latest reply."
            ShareFailureKind.SUBSCRIPTION_REQUIRED -> "Sharing needs an Enclave subscription."
        }
}
