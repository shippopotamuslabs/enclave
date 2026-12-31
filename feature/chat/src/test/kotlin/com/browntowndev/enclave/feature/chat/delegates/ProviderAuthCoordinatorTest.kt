package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.inference.AuthProvider
import com.browntowndev.enclave.application.port.inference.ProviderAuthPromptRequest
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.application.usecase.inference.ObserveProviderAuthPromptUseCase
import com.browntowndev.enclave.application.usecase.inference.ResolveProviderAuthPromptUseCase
import com.browntowndev.enclave.core.testing.FakeGitHubConnectionPort
import com.browntowndev.enclave.core.testing.FakeProviderAuthPromptPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.ui.cac.GITHUB_CONNECT_FAILED_COPY
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCardUiState
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProviderAuthCoordinatorTest {
    private data class Fixture(
        val coordinator: ProviderAuthCoordinator,
        val gitHubPort: FakeGitHubConnectionPort,
        val authPort: FakeProviderAuthPromptPort,
        val errorHandler: FakeViewModelErrorHandler,
    )

    private fun createCoordinator(): Fixture {
        val gitHubPort = FakeGitHubConnectionPort()
        val authPort = FakeProviderAuthPromptPort()
        val errorHandler = FakeViewModelErrorHandler()
        val coordinator =
            ProviderAuthCoordinator(
                getGitHubConnectionUseCase = GetGitHubConnectionUseCase(gitHubPort),
                getGitHubConnectUrlUseCase = GetGitHubConnectUrlUseCase(gitHubPort),
                observeProviderAuthPromptUseCase = ObserveProviderAuthPromptUseCase(authPort),
                resolveProviderAuthPromptUseCase = ResolveProviderAuthPromptUseCase(authPort),
                errorHandler = errorHandler,
            )
        return Fixture(coordinator, gitHubPort, authPort, errorHandler)
    }

    @Test
    fun `connected state waits for explicit continue before resolving true`() =
        runTest {
            val (coordinator, gitHubPort, authPort) = createCoordinator()
            gitHubPort.seededState =
                GitHubConnectionResult.Success(
                    GitHubConnectionState.Connected(
                        accountLogin = "octocat",
                        repositories = listOf("org/repo"),
                    ),
                )
            coordinator.start(backgroundScope)
            runCurrent()

            authPort.seedPendingRequest(ProviderAuthPromptRequest("req-1", ChatId("c1"), AuthProvider.GITHUB))
            runCurrent()

            val card = coordinator.cardState.value
            assertTrue(
                card is ProviderAuthCardUiState.Connected,
                "Expected Connected card, got $card (stateCalls=${gitHubPort.stateCalls})",
            )
            assertTrue(authPort.resolvedOutcomes.isEmpty())

            coordinator.onContinue()
            runCurrent()
            assertNull(coordinator.cardState.value)
            assertEquals(listOf("req-1" to true), authPort.resolvedOutcomes)
        }

    @Test
    fun `dismiss while connected resolves true and while waiting resolves false`() =
        runTest {
            val (coordinator, gitHubPort, authPort) = createCoordinator()
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Disconnected)
            coordinator.start(backgroundScope)
            runCurrent()

            authPort.seedPendingRequest(ProviderAuthPromptRequest("req-w", ChatId("c1"), AuthProvider.GITHUB))
            runCurrent()
            coordinator.onDismiss()
            runCurrent()
            assertEquals(
                listOf("req-w" to false),
                authPort.resolvedOutcomes,
                "Expected req-w=false (card=${coordinator.cardState.value}, stateCalls=${gitHubPort.stateCalls})",
            )

            gitHubPort.seededState =
                GitHubConnectionResult.Success(
                    GitHubConnectionState.Connected(accountLogin = "octocat", repositories = emptyList()),
                )
            authPort.seedPendingRequest(ProviderAuthPromptRequest("req-c", ChatId("c1"), AuthProvider.GITHUB))
            runCurrent()
            coordinator.onDismiss()
            runCurrent()
            assertEquals(
                listOf("req-w" to false, "req-c" to true),
                authPort.resolvedOutcomes,
                "Expected req-c=true (card=${coordinator.cardState.value}, stateCalls=${gitHubPort.stateCalls})",
            )
        }

    @Test
    fun `local-only NOT_CONFIGURED resolves false immediately without showing card`() =
        runTest {
            val (coordinator, gitHubPort, authPort) = createCoordinator()
            gitHubPort.seededState = GitHubConnectionResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
            coordinator.start(backgroundScope)
            runCurrent()

            authPort.seedPendingRequest(ProviderAuthPromptRequest("req-local", ChatId("c1"), AuthProvider.GITHUB))
            runCurrent()

            assertNull(coordinator.cardState.value)
            assertEquals(
                listOf("req-local" to false),
                authPort.resolvedOutcomes,
                "Expected req-local=false (stateCalls=${gitHubPort.stateCalls})",
            )
        }

    @Test
    fun `browser open failure records one expected outcome and sets Failed`() =
        runTest {
            val (coordinator, gitHubPort, authPort, errorHandler) = createCoordinator()
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Disconnected)
            coordinator.start(backgroundScope)
            runCurrent()
            authPort.seedPendingRequest(ProviderAuthPromptRequest("req-1", ChatId("c1"), AuthProvider.GITHUB))
            runCurrent()

            coordinator.onBrowserOpenFailed(IllegalStateException("no browser"))

            assertEquals(ProviderAuthCardUiState.Failed("req-1"), coordinator.cardState.value)
            val request = errorHandler.handledRequests.single()
            assertEquals("chat.providerauth.browser.open", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals(GITHUB_CONNECT_FAILED_COPY, request.userMessage)
            assertEquals("Provider auth browser open failed (IllegalStateException)", request.devMessage)
        }

    @Test
    fun `invalid connect url on connect click records one expected outcome`() =
        runTest {
            val (coordinator, gitHubPort, authPort, errorHandler) = createCoordinator()
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Disconnected)
            coordinator.start(backgroundScope)
            runCurrent()
            authPort.seedPendingRequest(ProviderAuthPromptRequest("req-1", ChatId("c1"), AuthProvider.GITHUB))
            runCurrent()

            coordinator.onConnectClick(backgroundScope) { }
            runCurrent()

            assertEquals(ProviderAuthCardUiState.Failed("req-1"), coordinator.cardState.value)
            val request = errorHandler.handledRequests.single()
            assertEquals("chat.providerauth.browser.open", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.VALIDATION_FAILED, request.errorType)
            assertEquals("Provider auth browser open failed (IllegalArgumentException)", request.devMessage)
        }
}
