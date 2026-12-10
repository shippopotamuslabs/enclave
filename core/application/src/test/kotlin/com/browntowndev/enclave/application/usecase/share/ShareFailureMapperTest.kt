package com.browntowndev.enclave.application.usecase.share

import com.browntowndev.enclave.domain.exception.SubscriptionRequiredException
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ShareFailureMapperTest {
    @Test
    fun `maps technical server validation errors to a generic share message`() {
        val message =
            ShareFailureMapper.userMessageFor(
                Exception("encryptedPayload and iv must be provided."),
            )

        assertEquals(ShareFailureMapper.DEFAULT_SHARE_MESSAGE, message)
    }

    @Test
    fun `maps unauthenticated errors to sign in message`() {
        val message =
            ShareFailureMapper.userMessageFor(
                Exception("User must be logged in to share chats."),
            )

        assertEquals(ShareFailureMapper.SIGN_IN_REQUIRED_MESSAGE, message)
    }

    @Test
    fun `maps network failures to network message`() {
        val message = ShareFailureMapper.userMessageFor(UpstreamProviderException("offline"))

        assertEquals(ShareFailureMapper.NETWORK_MESSAGE, message)
    }

    @Test
    fun `maps missing assistant message to friendly message`() {
        val message =
            ShareFailureMapper.userMessageFor(
                IllegalArgumentException("Assistant message not found"),
            )

        assertEquals(ShareFailureMapper.MESSAGE_NOT_FOUND_MESSAGE, message)
    }

    @Test
    fun `maps wrapped upstream failures to network message`() {
        val message =
            ShareFailureMapper.userMessageFor(
                RuntimeException("Callable failed", UpstreamProviderException("timeout")),
            )

        assertEquals(ShareFailureMapper.NETWORK_MESSAGE, message)
    }

    @Test
    fun `maps subscription required to subscription message`() {
        val message = ShareFailureMapper.userMessageFor(SubscriptionRequiredException())

        assertEquals(ShareFailureMapper.SUBSCRIPTION_REQUIRED_MESSAGE, message)
    }

    @Test
    fun `maps wrapped subscription required to subscription message`() {
        val message =
            ShareFailureMapper.userMessageFor(
                RuntimeException("Share failed", SubscriptionRequiredException()),
            )

        assertEquals(ShareFailureMapper.SUBSCRIPTION_REQUIRED_MESSAGE, message)
    }
}
