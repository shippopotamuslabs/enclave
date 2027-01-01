package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class GetChatCacEnvironmentUseCaseTest {
    private val bindingStore = FakeCacChatBindingStorePort()
    private val useCase = GetChatCacEnvironmentUseCase(bindingStore)

    private fun binding(environment: String) =
        CacChatBinding(
            chatId = "chat-1",
            sessionId = "session-1",
            daemonUrl = "https://daemon.example.com/mcp",
            environment = environment,
            project = "enclave",
            status = CacSessionStatus.RUNNING,
        )

    @Test
    fun `emits null while unbound and the environment once bound`() =
        runTest {
            assertNull(useCase("chat-1").first())
            bindingStore.seed(binding("cac-live-test"))
            assertEquals("cac-live-test", useCase("chat-1").first())
        }

    @Test
    fun `follows binding updates for the chat`() =
        runTest {
            bindingStore.seed(binding("first-env"))
            assertEquals("first-env", useCase("chat-1").first())
            bindingStore.seed(binding("second-env"))
            assertEquals("second-env", useCase("chat-1").first())
            assertNull(useCase("other-chat").first())
        }
}
