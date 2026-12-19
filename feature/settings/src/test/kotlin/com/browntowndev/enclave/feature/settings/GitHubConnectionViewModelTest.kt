package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.cac.DisconnectGitHubUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.core.testing.FakeGitHubConnectionPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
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
    private lateinit var viewModel: GitHubConnectionViewModel

    @BeforeEach
    fun setup() {
        port = FakeGitHubConnectionPort()
    }

    private fun createViewModel(): GitHubConnectionViewModel =
        GitHubConnectionViewModel(
            getGitHubConnection = GetGitHubConnectionUseCase(port),
            getGitHubConnectUrl = GetGitHubConnectUrlUseCase(port),
            disconnectGitHub = DisconnectGitHubUseCase(port),
        )

    private fun seedConnected() {
        port.seededState =
            GitHubConnectionResult.Success(
                GitHubConnectionState.Connected("octocat", listOf("alpha", "beta", "gamma")),
            )
    }

    @Test
    fun disconnectedState_showsConnectAffordance() =
        runTest {
            viewModel = createViewModel()
            advanceUntilIdle()
            assertEquals(GitHubSectionUiState.Disconnected(), viewModel.uiState.value)
        }

    @Test
    fun connectedState_showsLoginAndRepositoryCount() =
        runTest {
            seedConnected()
            viewModel = createViewModel()
            advanceUntilIdle()
            assertEquals(
                GitHubSectionUiState.Connected(accountLogin = "octocat", repositoryCount = 3),
                viewModel.uiState.value,
            )
        }

    @Test
    fun connectClick_fetchesFreshUrlEveryTapAndOpensIt() =
        runTest {
            port.seededConnectUrl = GitHubConnectionResult.Success("https://github.com/login/device")
            viewModel = createViewModel()
            advanceUntilIdle()
            val opened = mutableListOf<String>()
            viewModel.onConnectClick { opened.add(it) }
            advanceUntilIdle()
            viewModel.onConnectClick { opened.add(it) }
            advanceUntilIdle()
            assertEquals(listOf("https://github.com/login/device", "https://github.com/login/device"), opened)
            assertEquals(2, port.connectUrlCalls)
        }

    @Test
    fun connectUrlFailure_surfacesErrorStateAndDoesNotOpenBrowser() =
        runTest {
            port.seededConnectUrl = GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            viewModel = createViewModel()
            advanceUntilIdle()
            var opened = false
            viewModel.onConnectClick { opened = true }
            advanceUntilIdle()
            assertFalse(opened)
            assertEquals(
                GitHubSectionUiState.Disconnected(GITHUB_CONNECT_FAILED_COPY),
                viewModel.uiState.value,
            )
        }

    @Test
    fun disconnectSuccess_flipsStateToDisconnected() =
        runTest {
            seedConnected()
            viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.onDisconnectClick()
            advanceUntilIdle()
            assertEquals(1, port.disconnectCalls)
            assertEquals(GitHubSectionUiState.Disconnected(), viewModel.uiState.value)
        }

    @Test
    fun disconnectFailure_keepsConnectedAndSurfacesError() =
        runTest {
            seedConnected()
            port.seededDisconnect = GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.onDisconnectClick()
            advanceUntilIdle()
            assertEquals(
                GitHubSectionUiState.Connected(
                    accountLogin = "octocat",
                    repositoryCount = 3,
                    message = GITHUB_DISCONNECT_FAILED_COPY,
                ),
                viewModel.uiState.value,
            )
        }

    @Test
    fun loadFailure_showsFailedStateThenRefreshRecovers() =
        runTest {
            port.failWith = CacConnectionDiagnostic.TRANSPORT_IO
            viewModel = createViewModel()
            advanceUntilIdle()
            assertEquals(GitHubSectionUiState.Failed(GITHUB_LOAD_FAILED_COPY), viewModel.uiState.value)

            port.failWith = null
            seedConnected()
            viewModel.refresh()
            advanceUntilIdle()
            assertEquals(
                GitHubSectionUiState.Connected(accountLogin = "octocat", repositoryCount = 3),
                viewModel.uiState.value,
            )
        }

    @Test
    fun sectionVisible_onlyWhenAuthenticated() {
        assertTrue(gitHubSectionVisible(AuthStateUi.Authenticated(UserProfileUi("1", null, null, null))))
        assertFalse(gitHubSectionVisible(AuthStateUi.Unauthenticated))
        assertFalse(gitHubSectionVisible(AuthStateUi.Loading))
        assertFalse(gitHubSectionVisible(AuthStateUi.Error("boom")))
    }
}
