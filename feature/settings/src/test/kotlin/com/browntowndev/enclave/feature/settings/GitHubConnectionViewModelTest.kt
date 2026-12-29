package com.browntowndev.enclave.feature.settings

import app.cash.turbine.test
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.usecase.auth.GetAuthStateUseCase
import com.browntowndev.enclave.application.usecase.cac.DisconnectGitHubUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeGitHubConnectionPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.cac.GITHUB_CONNECT_FAILED_COPY
import com.browntowndev.enclave.core.ui.cac.isValidGitHubConnectUrl
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class GitHubConnectionViewModelTest {
    private lateinit var port: FakeGitHubConnectionPort
    private val authManager = FakeAuthManager(AuthState.Authenticated(UserProfile("1", null, null, null)))
    private val errorHandler = FakeViewModelErrorHandler()
    private lateinit var viewModel: GitHubConnectionViewModel

    @BeforeEach
    fun setup() {
        port = FakeGitHubConnectionPort()
        errorHandler.handledRequests.clear()
        viewModel =
            GitHubConnectionViewModel(
                GetGitHubConnectionUseCase(port),
                GetGitHubConnectUrlUseCase(port),
                DisconnectGitHubUseCase(port),
                GetAuthStateUseCase(authManager),
                errorHandler,
            )
    }

    private fun seedConnected() {
        port.seededState =
            GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", listOf("a", "b", "c")))
    }

    private val connectedUi = GitHubSectionUiState.Connected(accountLogin = "octocat", repositories = listOf("a", "b", "c"))

    @Test
    fun refresh_disconnectedThenConnected_showsAffordanceThenLoginAndCount() =
        runTest {
            viewModel.uiState.test {
                assertEquals(GitHubSectionUiState.Loading, awaitItem())
                viewModel.refresh()
                assertEquals(GitHubSectionUiState.Disconnected(), awaitItem())
                seedConnected()
                viewModel.refresh()
                assertEquals(connectedUi, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun connectClick_fetchesFreshUrlPerTap() =
        runTest {
            port.seededConnectUrl = GitHubConnectionResult.Success("https://github.com/login/oauth/authorize?x=1")
            val opened = mutableListOf<String>()
            viewModel.uiState.test {
                assertEquals(GitHubSectionUiState.Loading, awaitItem())
                viewModel.refresh()
                assertEquals(GitHubSectionUiState.Disconnected(), awaitItem())
                viewModel.onConnectClick { opened.add(it) }
                advanceUntilIdle()
                assertEquals(1, opened.size)
                viewModel.onConnectClick { opened.add(it) }
                advanceUntilIdle()
                assertEquals(2, opened.size)
                cancelAndIgnoreRemainingEvents()
            }
        }

    // ENC-1338: the Connected state's primary action fetches a fresh
    // daemon-issued connect URL through the port and opens it, exactly
    // like the Disconnected state's Connect.
    @Test
    fun connectClick_fromConnected_fetchesFreshUrlThroughPortAndOpens() =
        runTest {
            seedConnected()
            port.seededConnectUrl =
                GitHubConnectionResult.Success("https://github.com/apps/enclave-test-app/installations/new?state=x")
            val opened = mutableListOf<String>()
            viewModel.uiState.test {
                assertEquals(GitHubSectionUiState.Loading, awaitItem())
                viewModel.refresh()
                assertEquals(connectedUi, awaitItem())
                viewModel.onConnectClick { opened.add(it) }
                advanceUntilIdle()
                assertEquals(listOf("https://github.com/apps/enclave-test-app/installations/new?state=x"), opened)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun connectUrlFailureAndUntrustedHost_surfaceErrorAndDoNotOpenBrowser() =
        runTest {
            val opened = mutableListOf<String>()
            viewModel.uiState.test {
                assertEquals(GitHubSectionUiState.Loading, awaitItem())
                viewModel.refresh()
                assertEquals(GitHubSectionUiState.Disconnected(), awaitItem())
                port.seededConnectUrl = GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
                viewModel.onConnectClick { opened.add(it) }
                assertEquals(GitHubSectionUiState.Disconnected(GITHUB_CONNECT_FAILED_COPY), awaitItem())
                viewModel.refresh()
                assertEquals(GitHubSectionUiState.Disconnected(), awaitItem())
                port.seededConnectUrl = GitHubConnectionResult.Success("https://evil.example.com/phish")
                viewModel.onConnectClick { opened.add(it) }
                assertEquals(GitHubSectionUiState.Disconnected(GITHUB_CONNECT_FAILED_COPY), awaitItem())
                assertTrue(opened.isEmpty())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun disconnectFailureKeepsConnected_thenSuccessFlipsToDisconnected() =
        runTest {
            seedConnected()
            port.seededDisconnect = GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            viewModel.uiState.test {
                assertEquals(GitHubSectionUiState.Loading, awaitItem())
                viewModel.refresh()
                assertEquals(connectedUi, awaitItem())
                viewModel.onDisconnectClick()
                assertEquals(connectedUi.copy(isBusy = true), awaitItem())
                assertEquals(connectedUi.copy(message = GITHUB_DISCONNECT_FAILED_COPY), awaitItem())
                port.seededDisconnect = GitHubConnectionResult.Success(Unit)
                viewModel.onDisconnectClick()
                assertEquals(connectedUi.copy(isBusy = true), awaitItem())
                assertEquals(GitHubSectionUiState.Disconnected(), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun loadFailure_showsFailedStateThenRefreshRecovers() =
        runTest {
            port.failure = GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            viewModel.uiState.test {
                assertEquals(GitHubSectionUiState.Loading, awaitItem())
                viewModel.refresh()
                assertEquals(GitHubSectionUiState.Failed(GITHUB_LOAD_FAILED_COPY), awaitItem())
                port.failure = null
                seedConnected()
                viewModel.refresh()
                assertEquals(connectedUi, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun loadFailure_non401DaemonError_reportsExceptionalWithDiagnosticAndErrorType_uiStateUnchanged() =
        runTest {
            port.failure = GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, OperationErrorType.HTTP_5XX)
            viewModel.uiState.test {
                assertEquals(GitHubSectionUiState.Loading, awaitItem())
                viewModel.refresh()
                assertEquals(GitHubSectionUiState.Failed(GITHUB_LOAD_FAILED_COPY), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            val request = errorHandler.handledRequests.single()
            assertEquals("settings.github.connection.load", request.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            val devMessage = request.devMessage.orEmpty()
            assertTrue(devMessage.contains(CacConnectionDiagnostic.TRANSPORT_IO.name), "devMessage: $devMessage")
            assertTrue(devMessage.contains(OperationErrorType.HTTP_5XX.name), "devMessage: $devMessage")
            assertFalse(devMessage.contains("500"), "devMessage: $devMessage")
            val causeMessage = request.cause?.message.orEmpty()
            assertTrue(causeMessage.contains(CacConnectionDiagnostic.TRANSPORT_IO.name), "cause: $causeMessage")
            assertTrue(causeMessage.contains(OperationErrorType.HTTP_5XX.name), "cause: $causeMessage")
            assertFalse(causeMessage.contains("500"), "cause: $causeMessage")
        }

    @Test
    fun loadFailure_notConfigured_hidesSectionAndDoesNotReport() =
        runTest {
            port.failure = GitHubConnectionResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
            viewModel.uiState.test {
                assertEquals(GitHubSectionUiState.Loading, awaitItem())
                viewModel.refresh()
                assertEquals(GitHubSectionUiState.Hidden, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    fun refresh_localOnly_hidesPickerWithoutCallingPort() =
        runTest {
            authManager.setAuthState(AuthState.Unauthenticated)
            viewModel.uiState.test {
                assertEquals(GitHubSectionUiState.Loading, awaitItem())
                viewModel.refresh()
                assertEquals(GitHubSectionUiState.Hidden, awaitItem())
                assertEquals(0, port.stateCalls)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun pickerAllowsSave_blocksUntilSelectionInRepositoryList() {
        val connected = GitHubSectionUiState.Connected("octocat", listOf("a/b"))
        assertTrue(cacRepoPickerAllowsSave(null, ""))
        assertTrue(cacRepoPickerAllowsSave(GitHubSectionUiState.Hidden, ""))
        assertFalse(cacRepoPickerAllowsSave(connected, ""))
        assertFalse(cacRepoPickerAllowsSave(connected, "x/y"))
        assertTrue(cacRepoPickerAllowsSave(connected, "a/b"))
    }

    @Test
    fun gatingAndUrlValidation() {
        assertTrue(gitHubSectionVisible(AuthStateUi.Authenticated(UserProfileUi("1", null, null, null))))
        assertFalse(gitHubSectionVisible(AuthStateUi.Unauthenticated))
        assertFalse(gitHubSectionVisible(AuthStateUi.Loading))
        assertFalse(gitHubSectionVisible(AuthStateUi.Error("boom")))
        assertTrue(isValidGitHubConnectUrl("https://github.com/login/oauth/authorize?x=1"))
        assertFalse(isValidGitHubConnectUrl("https://evil.example.com/phish"))
        assertFalse(isValidGitHubConnectUrl("http://github.com/login"))
        assertFalse(isValidGitHubConnectUrl("intent://github.com/login#Intent;scheme=https;end"))
        assertFalse(isValidGitHubConnectUrl("not a url"))
    }

    @Test
    fun connectInvalidUrl_recordsOneExpectedValidationOutcome() =
        runTest {
            port.seededConnectUrl = GitHubConnectionResult.Success("https://evil.example.com/phish")
            val opened = mutableListOf<String>()
            viewModel.uiState.test {
                assertEquals(GitHubSectionUiState.Loading, awaitItem())
                viewModel.refresh()
                assertEquals(GitHubSectionUiState.Disconnected(), awaitItem())
                viewModel.onConnectClick { opened.add(it) }
                assertEquals(GitHubSectionUiState.Disconnected(GITHUB_CONNECT_FAILED_COPY), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(opened.isEmpty())
            val request = errorHandler.handledRequests.single()
            assertEquals("settings.github.connection.connect", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.VALIDATION_FAILED, request.errorType)
            assertEquals("GitHub connect browser open failed", request.devMessage)
        }

    @Test
    fun connectUrlUnavailable_recordsOneExpectedOutcomeWithDiagnosticAndErrorType() =
        runTest {
            port.seededConnectUrl =
                GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, OperationErrorType.HTTP_5XX)
            val opened = mutableListOf<String>()
            viewModel.uiState.test {
                assertEquals(GitHubSectionUiState.Loading, awaitItem())
                viewModel.refresh()
                assertEquals(GitHubSectionUiState.Disconnected(), awaitItem())
                viewModel.onConnectClick { opened.add(it) }
                assertEquals(GitHubSectionUiState.Disconnected(GITHUB_CONNECT_FAILED_COPY), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(opened.isEmpty())
            val request = errorHandler.handledRequests.single()
            assertEquals("settings.github.connection.connect", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("GitHub connect failed: diagnostic=TRANSPORT_IO errorType=HTTP_5XX", request.devMessage)
        }

    @Test
    fun browserOpenFailure_recordsOneExpectedOutcome() =
        runTest {
            viewModel.uiState.test {
                assertEquals(GitHubSectionUiState.Loading, awaitItem())
                viewModel.onBrowserOpenFailed(IllegalStateException("no browser"))
                assertEquals(GitHubSectionUiState.Disconnected(GITHUB_CONNECT_FAILED_COPY), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            val request = errorHandler.handledRequests.single()
            assertEquals("settings.github.connection.connect", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("GitHub connect browser open failed", request.devMessage)
        }

    @Test
    fun disconnectFailure_recordsOneExpectedOutcomeWithDiagnosticAndErrorType() =
        runTest {
            seedConnected()
            port.seededDisconnect =
                GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, OperationErrorType.HTTP_5XX)
            viewModel.uiState.test {
                assertEquals(GitHubSectionUiState.Loading, awaitItem())
                viewModel.refresh()
                assertEquals(connectedUi, awaitItem())
                viewModel.onDisconnectClick()
                assertEquals(connectedUi.copy(isBusy = true), awaitItem())
                assertEquals(connectedUi.copy(message = GITHUB_DISCONNECT_FAILED_COPY), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            val request = errorHandler.handledRequests.single()
            assertEquals("settings.github.connection.disconnect", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("GitHub disconnect failed: diagnostic=TRANSPORT_IO errorType=HTTP_5XX", request.devMessage)
        }
}
