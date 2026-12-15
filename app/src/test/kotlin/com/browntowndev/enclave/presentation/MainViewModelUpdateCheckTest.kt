package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.update.LatestRelease
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncResult
import com.browntowndev.enclave.testing.MainViewModelTestFixture
import com.browntowndev.enclave.testing.emptyModelsResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension

/**
 * ENC-250: update-check wiring in [MainViewModel] uses the real update use
 * cases over `:core:support:testing` fakes. No `verify` — assertions read `UiState`.
 */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelUpdateCheckTest {
    private val testDispatcher = StandardTestDispatcher()

    @JvmField
    @RegisterExtension
    val mainDispatcherRule = MainDispatcherRule(testDispatcher)

    private val fixture = MainViewModelTestFixture().apply { clock = TestClock(1_000_000_000L) }

    private val initializeModelsUseCase get() = fixture.fakeInitializeModelsUseCase
    private val cryptoManager get() = fixture.cryptoManager
    private val vaultMetadataPort get() = fixture.vaultMetadataPort
    private val syncOrchestrator get() = fixture.syncOrchestrator
    private val startCloudSyncListeningUseCase get() = fixture.startCloudSyncListeningUseCase

    private val updateMetadata get() = fixture.updateMetadataPort
    private val installedVersion get() = fixture.installedAppVersionPort
    private val updatePrefs get() = fixture.updateCheckPreferencesPort

    private val settingsRepository get() = fixture.settingsPort

    private lateinit var viewModel: MainViewModel

    private fun createViewModel(): MainViewModel = fixture.createViewModel()

    @BeforeEach
    fun setUp() {
        initializeModelsUseCase.result = emptyModelsResult()
        vaultMetadataPort.salt = "c2FsdA=="

        syncOrchestrator.startHandler = { uploadLocalFirst ->
            val result =
                runBlocking {
                    startCloudSyncListeningUseCase(uploadLocalFirst, null)
                }
            when (result) {
                is StartCloudSyncResult.Started,
                is StartCloudSyncResult.SubscriptionRequired,
                -> Result.success(Unit)
                is StartCloudSyncResult.Failed -> Result.failure(result.cause)
            }
        }

        runBlocking {
            settingsRepository.updateOnboardingCompleted(true)
        }
    }

    private fun release(versionCode: Int): LatestRelease =
        LatestRelease(
            versionCode = versionCode,
            versionName = "1.1.0",
            apkFileName = "enclave-v1.1.0.apk",
            downloadUrl =
                "https://github.com/shippopotamuslabs/enclave/releases/latest/download/enclave-v1.1.0.apk",
        )

    private fun readyState(): AppStartupState.Ready {
        val state = viewModel.startupState.value
        assertTrue(state is AppStartupState.Ready, "State should be Ready")
        return state as AppStartupState.Ready
    }

    @Test
    fun `update available sets presentation state`() =
        runTest(testDispatcher) {
            installedVersion.installedVersionCode = 1
            updateMetadata.release = release(2)

            viewModel = createViewModel()
            advanceUntilIdle()

            val ready = readyState()
            assertEquals("1.1.0", ready.availableVersionName)
            assertEquals(
                "https://github.com/shippopotamuslabs/enclave/releases/latest/download/enclave-v1.1.0.apk",
                ready.updateDownloadUrl,
            )
        }

    @Test
    fun `dismiss clears state and persists dismissed version`() =
        runTest(testDispatcher) {
            installedVersion.installedVersionCode = 1
            updateMetadata.release = release(2)

            viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.dismissAppUpdate()
            advanceUntilIdle()

            val ready = readyState()
            assertNull(ready.availableVersionName)
            assertNull(ready.updateDownloadUrl)
            assertEquals(2, updatePrefs.dismissedVersionCode())
        }

    @Test
    fun `update resolving before startup completes is not lost`() =
        runTest(testDispatcher) {
            installedVersion.installedVersionCode = 1
            updateMetadata.release = release(2)
            // Gate startup on the slow models fetch so the update check
            // (immediate fake) resolves while startup is still Loading.
            // Unlocked vault is required: a locked vault skips the models
            // fetch and reaches Ready without hitting the delay.
            cryptoManager.hasCachedKeyValue = true
            initializeModelsUseCase.delayMs = 5_000

            viewModel = createViewModel()
            advanceTimeBy(1_000)
            runCurrent()

            assertTrue(
                viewModel.startupState.value is AppStartupState.Loading,
                "Startup should still be Loading while models fetch is gated",
            )
            assertEquals(1, updateMetadata.fetchCount, "Update check should have resolved already")

            advanceTimeBy(5_000)
            advanceUntilIdle()

            val ready = readyState()
            assertEquals("1.1.0", ready.availableVersionName)
            assertEquals(
                "https://github.com/shippopotamuslabs/enclave/releases/latest/download/enclave-v1.1.0.apk",
                ready.updateDownloadUrl,
            )
        }

    @Test
    fun `no update leaves state empty`() =
        runTest(testDispatcher) {
            installedVersion.installedVersionCode = 2
            updateMetadata.release = null

            viewModel = createViewModel()
            advanceUntilIdle()

            val ready = readyState()
            assertNull(ready.availableVersionName)
            assertNull(ready.updateDownloadUrl)
        }
}
