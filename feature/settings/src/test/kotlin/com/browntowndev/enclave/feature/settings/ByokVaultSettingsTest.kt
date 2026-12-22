package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.EnrollByokVaultCredentialUseCaseImpl
import com.browntowndev.enclave.application.usecase.settings.ApiProviderDraftSaveResult
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeByokVaultPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.byokVaultCredentialId
import com.browntowndev.enclave.domain.model.config.isByokVaulted
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/** ENC-1159 settings vault wiring: enroll-only key path, no local fallback. */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainDispatcherRule::class)
class ByokVaultSettingsTest {
    private fun coordinator(
        apiProviderUseCases: FakeSettingsApiProviderUseCases,
        vaultPort: FakeByokVaultPort,
        repository: FakeApiModelPort,
    ) = ByokProvidersCoordinator(
        apiProviderUseCases = apiProviderUseCases,
        deletionHelper =
            SettingsDeletionHelper(FakeSettingsDeletionUseCases(), ReassignmentOptionUiMapper(), FakeViewModelErrorHandler()),
        apiModelAssetUiMapper = ApiModelAssetUiMapper(),
        errorHandler = FakeViewModelErrorHandler(),
        loggingPort = FakeLoggingPort(),
        emitOperationOutcomeUseCase = EmitOperationOutcomeUseCase(FakeTelemetryEventPort()),
        clock = SystemClock(),
        enrollByokVaultCredentialUseCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository),
        deleteByokVaultCredentialUseCase = DeleteByokVaultCredentialUseCaseImpl(vaultPort, repository),
    )

    private fun domainAsset(
        id: String,
        alias: String,
        provider: ApiProvider = ApiProvider.OPENAI,
    ) = ApiModelAsset(
        credentials =
            ApiCredentials(
                id = ApiCredentialsId(id),
                displayName = "Main",
                provider = provider,
                credentialAlias = alias,
                encryptedApiKey = null,
            ),
        configurations = emptyList(),
    )

    private fun draftUi(
        credentialsId: String = "",
        provider: ApiProvider = ApiProvider.OPENAI,
        vaultId: String? = null,
    ) = ApiModelAssetUi(
        credentialsId = credentialsId,
        displayName = "Main",
        provider = provider.toAssignmentUi(),
        baseUrl = null,
        credentialAlias = vaultId?.let(ByokVaultCredentialMarker::aliasFor) ?: "",
        configurations = emptyList(),
        byokVaultCredentialId = vaultId,
    )

    @Test
    fun `toggle visibility requires sign-in, proxy provider, and a new or vaulted asset`() {
        assertTrue(byokVaultToggleVisible(true, ApiProvider.OPENAI, "", null))
        assertTrue(byokVaultToggleVisible(true, ApiProvider.OPENAI, "local-1", "cred-1"))
        assertFalse(byokVaultToggleVisible(false, ApiProvider.OPENAI, "", null))
        assertFalse(byokVaultToggleVisible(true, ApiProvider.ANTHROPIC, "", null))
        assertFalse(byokVaultToggleVisible(true, ApiProvider.GOOGLE, "", null))
        assertFalse(byokVaultToggleVisible(true, ApiProvider.FAL, "", null))
        assertFalse(byokVaultToggleVisible(true, ApiProvider.OPENAI, "local-1", null))
    }

    @Test
    fun `signed-in toggle-on save enrolls and the local row carries no key material`() =
        runTest {
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val vaultPort = FakeByokVaultPort()
            val repository = FakeApiModelPort()
            apiProviderUseCases.getApiModelAssets.flow =
                MutableStateFlow(listOf(domainAsset("local-1", ByokVaultCredentialMarker.aliasFor("cred-1"))))
            val coordinator = coordinator(apiProviderUseCases, vaultPort, repository)
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(assetDraft = draftUi(), storeInVault = true),
                )
            val currentApiKey = MutableStateFlow("sk-secret")
            var successVaultId: String? = null
            var succeeded = false

            coordinator.onSaveApiCredentials(
                scope = this,
                apiState = apiState,
                currentApiKey = currentApiKey,
                onSuccess = { asset, _ ->
                    succeeded = true
                    successVaultId = asset.byokVaultCredentialId
                },
                onShowSnackbar = {},
                isSignedIn = true,
            )
            advanceUntilIdle()

            assertEquals(listOf(Triple(ApiProvider.OPENAI, "Main", "sk-secret")), vaultPort.enrollCalls)
            val saved = repository.saveCredentialsCalls.single()
            assertEquals("", saved.apiKey)
            assertNull(saved.credentials.encryptedApiKey)
            assertEquals(ByokVaultCredentialMarker.aliasFor("cred-1"), saved.credentials.credentialAlias)
            assertEquals("cred-1", saved.credentials.byokVaultCredentialId)
            assertTrue(saved.credentials.isByokVaulted)
            assertTrue(apiProviderUseCases.saveApiProviderDraft.calls.isEmpty())
            assertEquals(1, apiProviderUseCases.saveApiPreset.calls.size)
            assertEquals(
                ApiCredentialsId("local-1"),
                apiProviderUseCases.saveApiPreset.calls
                    .single()
                    .parentCredentialsId,
            )
            assertTrue(succeeded)
            assertEquals("cred-1", successVaultId)
            assertEquals("", currentApiKey.value)
            assertFalse(apiState.value.storeInVault)
            assertNull(apiState.value.vaultSaveError)
        }

    @Test
    fun `enroll failure surfaces a distinct error and saves nothing locally`() =
        runTest {
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val vaultPort = FakeByokVaultPort()
            vaultPort.enrollFailure = ProvidedInferenceException.Unauthenticated()
            val repository = FakeApiModelPort()
            val coordinator = coordinator(apiProviderUseCases, vaultPort, repository)
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(assetDraft = draftUi(), storeInVault = true),
                )
            val currentApiKey = MutableStateFlow("sk-secret")
            var succeeded = false

            coordinator.onSaveApiCredentials(
                scope = this,
                apiState = apiState,
                currentApiKey = currentApiKey,
                onSuccess = { _, _ -> succeeded = true },
                onShowSnackbar = {},
                isSignedIn = true,
            )
            advanceUntilIdle()

            assertFalse(succeeded)
            assertNotNull(apiState.value.vaultSaveError)
            assertTrue(apiState.value.vaultSaveError!!.contains("session", ignoreCase = true))
            assertTrue(repository.saveCredentialsCalls.isEmpty())
            assertTrue(apiProviderUseCases.saveApiProviderDraft.calls.isEmpty())
            assertTrue(apiProviderUseCases.saveApiPreset.calls.isEmpty())
            assertEquals("sk-secret", currentApiKey.value)
        }

    @Test
    fun `toggle off uses the legacy local save path unchanged`() =
        runTest {
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            apiProviderUseCases.saveApiProviderDraft.result =
                Result.success(
                    ApiProviderDraftSaveResult(
                        persistedAsset =
                            domainAsset("local-2", "openai-alias").copy(
                                credentials =
                                    domainAsset("local-2", "openai-alias").credentials.copy(encryptedApiKey = byteArrayOf(1)),
                            ),
                    ),
                )
            val vaultPort = FakeByokVaultPort()
            val repository = FakeApiModelPort()
            val coordinator = coordinator(apiProviderUseCases, vaultPort, repository)
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(assetDraft = draftUi(), storeInVault = false),
                )

            coordinator.onSaveApiCredentials(
                scope = this,
                apiState = apiState,
                currentApiKey = MutableStateFlow("sk-secret"),
                onSuccess = { _, _ -> },
                onShowSnackbar = {},
                isSignedIn = true,
            )
            advanceUntilIdle()

            assertTrue(vaultPort.enrollCalls.isEmpty())
            assertEquals(
                "sk-secret",
                apiProviderUseCases.saveApiProviderDraft.calls
                    .single()
                    .apiKey,
            )
        }

    @Test
    fun `signed-out toggle-on state still takes the legacy path with no enroll call`() =
        runTest {
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            apiProviderUseCases.saveApiProviderDraft.result =
                Result.success(ApiProviderDraftSaveResult(persistedAsset = domainAsset("local-3", "openai-alias")))
            val vaultPort = FakeByokVaultPort()
            val repository = FakeApiModelPort()
            val coordinator = coordinator(apiProviderUseCases, vaultPort, repository)
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(assetDraft = draftUi(), storeInVault = true),
                )

            coordinator.onSaveApiCredentials(
                scope = this,
                apiState = apiState,
                currentApiKey = MutableStateFlow("sk-secret"),
                onSuccess = { _, _ -> },
                onShowSnackbar = {},
                isSignedIn = false,
            )
            advanceUntilIdle()

            assertTrue(vaultPort.enrollCalls.isEmpty())
            assertEquals(1, apiProviderUseCases.saveApiProviderDraft.calls.size)
        }

    @Test
    fun `re-enrolling a vaulted asset updates its row in place and removes the old server credential`() =
        runTest {
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val vaultPort = FakeByokVaultPort()
            vaultPort.enrolled = vaultPort.enrolled.copy(id = "cred-2")
            val repository = FakeApiModelPort()
            apiProviderUseCases.getApiModelAssets.flow =
                MutableStateFlow(listOf(domainAsset("local-9", ByokVaultCredentialMarker.aliasFor("cred-2"))))
            val coordinator = coordinator(apiProviderUseCases, vaultPort, repository)
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft = draftUi(credentialsId = "local-9", vaultId = "cred-1"),
                        storeInVault = true,
                    ),
                )
            var successAsset: ApiModelAssetUi? = null

            coordinator.onSaveApiCredentials(
                scope = this,
                apiState = apiState,
                currentApiKey = MutableStateFlow("sk-new"),
                onSuccess = { asset, _ -> successAsset = asset },
                onShowSnackbar = {},
                isSignedIn = true,
            )
            advanceUntilIdle()

            val saved = repository.saveCredentialsCalls.single()
            assertEquals(ApiCredentialsId("local-9"), saved.credentials.id)
            assertEquals("", saved.apiKey)
            assertNull(saved.credentials.encryptedApiKey)
            assertEquals(ByokVaultCredentialMarker.aliasFor("cred-2"), saved.credentials.credentialAlias)
            assertEquals(listOf("cred-1"), vaultPort.deleteCalls)
            assertTrue(apiProviderUseCases.saveApiPreset.calls.isEmpty())
            assertTrue(apiProviderUseCases.saveApiProviderDraft.calls.isEmpty())
            assertEquals("local-9", successAsset?.credentialsId)
            assertEquals("cred-2", successAsset?.byokVaultCredentialId)
        }

    @Test
    fun `vault delete success removes the server credential and the local row`() =
        runTest {
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val vaultPort = FakeByokVaultPort()
            val repository = FakeApiModelPort()
            repository.seedCredentials(
                listOf(
                    ApiCredentials(
                        id = ApiCredentialsId("local-9"),
                        displayName = "Main",
                        provider = ApiProvider.OPENAI,
                        credentialAlias = ByokVaultCredentialMarker.aliasFor("cred-1"),
                        encryptedApiKey = null,
                    ),
                ),
            )
            val coordinator = coordinator(apiProviderUseCases, vaultPort, repository)
            var succeeded = false
            var snackbar: String? = null

            coordinator.onDeleteVaultCredential(
                scope = this,
                vaultCredentialId = "cred-1",
                onShowSnackbar = { snackbar = it },
                onSuccess = { succeeded = true },
            )
            advanceUntilIdle()

            assertTrue(succeeded)
            assertNull(snackbar)
            assertEquals(listOf("cred-1"), vaultPort.deleteCalls)
            assertTrue(repository.getAllCredentials().isEmpty())
        }

    @Test
    fun `vault delete failure surfaces distinctly and leaves the row visible`() =
        runTest {
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val vaultPort = FakeByokVaultPort()
            vaultPort.deleteFailure = ProvidedInferenceException.Upstream(500, "boom")
            val repository = FakeApiModelPort()
            repository.seedCredentials(
                listOf(
                    ApiCredentials(
                        id = ApiCredentialsId("local-9"),
                        displayName = "Main",
                        provider = ApiProvider.OPENAI,
                        credentialAlias = ByokVaultCredentialMarker.aliasFor("cred-1"),
                        encryptedApiKey = null,
                    ),
                ),
            )
            val coordinator = coordinator(apiProviderUseCases, vaultPort, repository)
            var succeeded = false
            var snackbar: String? = null

            coordinator.onDeleteVaultCredential(
                scope = this,
                vaultCredentialId = "cred-1",
                onShowSnackbar = { snackbar = it },
                onSuccess = { succeeded = true },
            )
            advanceUntilIdle()

            assertFalse(succeeded)
            assertNotNull(snackbar)
            assertTrue(snackbar!!.contains("delete", ignoreCase = true))
            assertEquals(1, repository.getAllCredentials().size)
        }
}
