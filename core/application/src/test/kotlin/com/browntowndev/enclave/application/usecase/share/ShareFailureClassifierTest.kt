package com.browntowndev.enclave.application.usecase.share

import com.browntowndev.enclave.domain.exception.SubscriptionRequiredException
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Classification branches ported from the former copy-producing mapper test
 * (ENC-275). The kind→copy mapping itself is asserted in feature/chat.
 */
class ShareFailureClassifierTest {
    @Test
    fun `maps technical server validation errors to generic kind`() {
        val kind =
            ShareFailureClassifier.kindFor(
                Exception("encryptedPayload and iv must be provided."),
            )

        assertEquals(ShareFailureKind.GENERIC, kind)
    }

    @Test
    fun `maps unauthenticated errors to sign in kind`() {
        val kind =
            ShareFailureClassifier.kindFor(
                Exception("User must be logged in to share chats."),
            )

        assertEquals(ShareFailureKind.SIGN_IN_REQUIRED, kind)
    }

    @Test
    fun `maps network failures to network kind`() {
        val kind = ShareFailureClassifier.kindFor(UpstreamProviderException("offline"))

        assertEquals(ShareFailureKind.NETWORK, kind)
    }

    @Test
    fun `maps missing assistant message to message not found kind`() {
        val kind =
            ShareFailureClassifier.kindFor(
                IllegalArgumentException("Assistant message not found"),
            )

        assertEquals(ShareFailureKind.MESSAGE_NOT_FOUND, kind)
    }

    @Test
    fun `maps wrapped upstream failures to network kind`() {
        val kind =
            ShareFailureClassifier.kindFor(
                RuntimeException("Callable failed", UpstreamProviderException("timeout")),
            )

        assertEquals(ShareFailureKind.NETWORK, kind)
    }

    @Test
    fun `maps subscription required to subscription kind`() {
        val kind = ShareFailureClassifier.kindFor(SubscriptionRequiredException())

        assertEquals(ShareFailureKind.SUBSCRIPTION_REQUIRED, kind)
    }

    @Test
    fun `maps wrapped subscription required to subscription kind`() {
        val kind =
            ShareFailureClassifier.kindFor(
                RuntimeException("Share failed", SubscriptionRequiredException()),
            )

        assertEquals(ShareFailureKind.SUBSCRIPTION_REQUIRED, kind)
    }

    @Test
    fun `typed failure message is the kind identifier, never user copy`() {
        val cause = UpstreamProviderException("offline")
        val failure = ShareFailureException(ShareFailureClassifier.kindFor(cause), cause)

        assertEquals(ShareFailureKind.NETWORK, failure.kind)
        assertEquals("NETWORK", failure.message)
        assertEquals(cause, failure.cause)
    }
}
