package com.browntowndev.enclave.core.infrastructure.inference.liveVoice

import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

class LiveVoicePortImplTest {
    private val port = LiveVoicePortImpl()

    private fun asset(provider: ApiProvider) =
        LiveVoiceProviderAsset(
            id = LiveVoiceProviderId("lv-1"),
            displayName = "Test Provider",
            provider = provider,
            voiceName = "alloy",
            credentialAlias = "alias",
        )

    @ParameterizedTest
    @EnumSource(value = ApiProvider::class)
    @DisplayName("ENC-1168: every provider fails closed — direct realtime sessions deleted")
    fun everyProviderFailsClosed(provider: ApiProvider) =
        runTest {
            val result = port.openSession(asset(provider), "key")

            assertTrue(result.isFailure)
            assertEquals(
                LiveVoicePortImpl.UNAVAILABLE_MESSAGE,
                result.exceptionOrNull()?.message,
            )
        }

    @Test
    @DisplayName("ENC-1168: failure is a typed IllegalStateException with no fallback session")
    fun failureIsTyped() =
        runTest {
            val result = port.openSession(asset(ApiProvider.OPENAI), "key")

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
        }
}
