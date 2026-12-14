package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.application.usecase.share.ShareFailureKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Verbatim strings relocated from the former application `ShareFailureMapper` (ENC-275). */
class ShareErrorCopyMapperTest {
    @Test
    fun `maps each kind to its former verbatim copy`() {
        assertEquals(
            "Couldn't share this conversation. Please try again.",
            ShareErrorCopyMapper.userMessageFor(ShareFailureKind.GENERIC),
        )
        assertEquals(
            "Sign in to share conversations.",
            ShareErrorCopyMapper.userMessageFor(ShareFailureKind.SIGN_IN_REQUIRED),
        )
        assertEquals(
            "Check your internet connection and try again.",
            ShareErrorCopyMapper.userMessageFor(ShareFailureKind.NETWORK),
        )
        assertEquals(
            "That message couldn't be found. Try again from the latest reply.",
            ShareErrorCopyMapper.userMessageFor(ShareFailureKind.MESSAGE_NOT_FOUND),
        )
        assertEquals(
            "Sharing needs an Enclave subscription.",
            ShareErrorCopyMapper.userMessageFor(ShareFailureKind.SUBSCRIPTION_REQUIRED),
        )
    }
}
