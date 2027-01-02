package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ApiProviderDraftSaveResult
import com.browntowndev.enclave.application.usecase.settings.ModelDeletionTarget
import com.browntowndev.enclave.application.usecase.settings.PreparedModelDeletion
import com.browntowndev.enclave.core.testing.FakeApiKeyProvider
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeByokVaultPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.OpenAiApiModeUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.OpenAiApiMode
import com.browntowndev.enclave.domain.model.config.byokVaultCredentialId
import com.browntowndev.enclave.domain.model.config.isByokVaulted
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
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
class ByokVaultSettingsTest : ByokVaultTestSupport {
    @Test
    fun `vault enrollment applies requires sign-in and a proxy provider`() {
        assertTrue(byokVaultEnrollmentApplies(true, ApiProvider.OPENAI))
        assertFalse(byokVaultEnrollmentApplies(false, ApiProvider.OPENAI))
        assertTrue(byokVaultEnrollmentApplies(true, ApiProvider.ANTHROPIC))
        assertTrue(byokVaultEnrollmentApplies(true, ApiProvider.GOOGLE))
        assertFalse(byokVaultEnrollmentApplies(true, ApiProvider.FAL))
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
                    ApiProvidersTransientState(assetDraft = draftUi()),
                )
            val currentApiKey = MutableStateFlow("sk-secret")
            var successVaultId: String? = null
            var succeeded = false

            coordinator.onSaveApiCredentials(
                scope = this,
                apiState = apiState,
                currentApiKey = currentApiKey,
                callbacks =
                    VaultSaveCallbacks(
                        onSuccess = { asset, _ ->
                            succeeded = true
                            successVaultId = asset.byokVaultCredentialId
                        },
                        onShowSnackbar = {},
                    ),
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
                    ApiProvidersTransientState(assetDraft = draftUi()),
                )
            val currentApiKey = MutableStateFlow("sk-secret")
            var succeeded = false

            coordinator.onSaveApiCredentials(
                scope = this,
                apiState = apiState,
                currentApiKey = currentApiKey,
                callbacks =
                    VaultSaveCallbacks(
                        onSuccess = { _, _ -> succeeded = true },
                        onShowSnackbar = {},
                    ),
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
    fun `signed-out typed-key save is blocked with no enroll and no local save`() =
        runTest {
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val vaultPort = FakeByokVaultPort()
            val repository = FakeApiModelPort()
            val coordinator = coordinator(apiProviderUseCases, vaultPort, repository)
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(assetDraft = draftUi()),
                )
            var succeeded = false
            var snackbar: String? = null

            coordinator.onSaveApiCredentials(
                scope = this,
                apiState = apiState,
                currentApiKey = MutableStateFlow("sk-secret"),
                callbacks =
                    VaultSaveCallbacks(
                        onSuccess = { _, _ -> succeeded = true },
                        onShowSnackbar = { snackbar = it },
                    ),
                isSignedIn = false,
            )
            advanceUntilIdle()

            assertFalse(succeeded)
            assertEquals("Sign in to store your provider key in your vault.", snackbar)
            assertTrue(vaultPort.enrollCalls.isEmpty())
            assertTrue(apiProviderUseCases.saveApiProviderDraft.calls.isEmpty())
            assertTrue(repository.saveCredentialsCalls.isEmpty())
        }

    @Test
    fun `typed-key save on an existing device-key row migrates the row into the vault`() =
        runTest {
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val vaultPort = FakeByokVaultPort()
            val repository = FakeApiModelPort()
            repository.seedCredentials(
                listOf(
                    ApiCredentials(
                        id = ApiCredentialsId("local-3"),
                        displayName = "Main",
                        provider = ApiProvider.OPENAI,
                        credentialAlias = "api-local-3",
                        encryptedApiKey = byteArrayOf(1, 2, 3),
                    ),
                ),
            )
            val keyProvider =
                FakeApiKeyProvider().apply { saveApiKey("api-local-3", "sk-device-old") }
            apiProviderUseCases.getApiModelAssets.flow =
                MutableStateFlow(listOf(domainAsset("local-3", ByokVaultCredentialMarker.aliasFor("cred-1"))))
            val coordinator =
                coordinator(apiProviderUseCases, vaultPort, repository, keyProvider = keyProvider)
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(assetDraft = draftUi(credentialsId = "local-3")),
                )
            var succeeded = false
            var snackbar: String? = null

            coordinator.onSaveApiCredentials(
                scope = this,
                apiState = apiState,
                currentApiKey = MutableStateFlow("sk-secret"),
                callbacks =
                    VaultSaveCallbacks(
                        onSuccess = { _, _ -> succeeded = true },
                        onShowSnackbar = { snackbar = it },
                    ),
                isSignedIn = true,
            )
            advanceUntilIdle()

            assertTrue(succeeded)
            assertEquals("Credentials saved", snackbar)
            assertEquals(1, vaultPort.enrollCalls.size)
            assertTrue(apiProviderUseCases.saveApiProviderDraft.calls.isEmpty())
            val persisted = repository.getCredentialsById(ApiCredentialsId("local-3"))
            assertEquals(ByokVaultCredentialMarker.aliasFor("cred-1"), persisted?.credentialAlias)
            assertNull(persisted?.encryptedApiKey)
            assertNull(keyProvider.getApiKey("api-local-3"))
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
                    ),
                )
            var successAsset: ApiModelAssetUi? = null

            coordinator.onSaveApiCredentials(
                scope = this,
                apiState = apiState,
                currentApiKey = MutableStateFlow("sk-new"),
                callbacks =
                    VaultSaveCallbacks(
                        onSuccess = { asset, _ -> successAsset = asset },
                        onShowSnackbar = {},
                    ),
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
    fun `vaulted delete routes through prepare and execute before the server delete`() =
        runTest {
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val vaultPort = FakeByokVaultPort()
            val repository = seededVaultRepository()
            val deletionUseCases = FakeSettingsDeletionUseCases()
            deletionUseCases.prepareModelDeletion.result =
                PreparedModelDeletion.Ready(ModelDeletionTarget.ApiProvider(ApiCredentialsId("local-9")))
            val coordinator = coordinator(apiProviderUseCases, vaultPort, repository, deletionUseCases)
            val deletionState = MutableStateFlow(DeletionTransientState())
            var succeeded = false
            var snackbar: String? = null

            coordinator.onDeleteVaultedApiModelAsset(
                scope = this,
                deletionState = deletionState,
                request =
                    vaultDeleteRequest(),
                onShowSnackbar = { snackbar = it },
                onSuccess = { succeeded = true },
            )
            advanceUntilIdle()

            assertEquals(
                listOf(ModelDeletionTarget.ApiProvider(ApiCredentialsId("local-9"))),
                deletionUseCases.prepareModelDeletion.calls,
            )
            assertEquals(1, deletionUseCases.executeModelDeletionWithReassignment.calls.size)
            assertEquals(listOf("cred-1"), vaultPort.deleteCalls)
            assertTrue(succeeded)
            assertNull(snackbar)
            // F12: local row deletion is owned by the execute step above
            // (the fake execute only records the call; production deletes
            // the row there before this server delete runs).
            assertEquals(1, repository.getAllCredentials().size)
        }

    @Test
    fun `vaulted delete of the last model is blocked without touching the server`() =
        runTest {
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val vaultPort = FakeByokVaultPort()
            val repository = seededVaultRepository()
            val deletionUseCases = FakeSettingsDeletionUseCases()
            deletionUseCases.prepareModelDeletion.result = PreparedModelDeletion.BlockedLastModel
            val coordinator = coordinator(apiProviderUseCases, vaultPort, repository, deletionUseCases)
            val deletionState = MutableStateFlow(DeletionTransientState())
            var succeeded = false

            coordinator.onDeleteVaultedApiModelAsset(
                scope = this,
                deletionState = deletionState,
                request =
                    vaultDeleteRequest(),
                onShowSnackbar = {},
                onSuccess = { succeeded = true },
            )
            advanceUntilIdle()

            assertTrue(deletionState.value.showLastModelAlert)
            assertTrue(deletionUseCases.executeModelDeletionWithReassignment.calls.isEmpty())
            assertTrue(vaultPort.deleteCalls.isEmpty())
            assertFalse(succeeded)
            assertEquals(1, repository.getAllCredentials().size)
        }

    @Test
    fun `vaulted delete needing reassignment defers the server delete until confirm`() =
        runTest {
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val vaultPort = FakeByokVaultPort()
            val repository = seededVaultRepository()
            val deletionUseCases = FakeSettingsDeletionUseCases()
            deletionUseCases.prepareModelDeletion.result =
                PreparedModelDeletion.Ready(
                    target = ModelDeletionTarget.ApiProvider(ApiCredentialsId("local-9")),
                    modelTypesNeedingReassignment = listOf(ModelType.MAIN),
                )
            val deletionHelper =
                SettingsDeletionHelper(deletionUseCases, ReassignmentOptionUiMapper(), FakeViewModelErrorHandler())
            val coordinator =
                coordinator(apiProviderUseCases, vaultPort, repository, deletionUseCases, deletionHelper)
            val deletionState = MutableStateFlow(DeletionTransientState())

            coordinator.onDeleteVaultedApiModelAsset(
                scope = this,
                deletionState = deletionState,
                request =
                    vaultDeleteRequest(),
                onShowSnackbar = {},
                onSuccess = {},
            )
            advanceUntilIdle()

            assertNotNull(deletionState.value.pendingTarget)
            assertTrue(deletionUseCases.executeModelDeletionWithReassignment.calls.isEmpty())
            assertTrue(vaultPort.deleteCalls.isEmpty())

            deletionHelper.onConfirmDeletionWithReassignment(
                scope = this,
                deletionState = deletionState,
                replacementLocalConfigId = null,
                replacementApiConfigId = ApiModelConfigurationId("cfg-2"),
            )
            advanceUntilIdle()

            assertEquals(1, deletionUseCases.executeModelDeletionWithReassignment.calls.size)
            assertEquals(listOf("cred-1"), vaultPort.deleteCalls)
        }

    @Test
    fun `vault delete failure surfaces distinctly and does not report success`() =
        runTest {
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val vaultPort = FakeByokVaultPort()
            vaultPort.deleteFailure = ProvidedInferenceException.Upstream(500, "boom")
            val repository = seededVaultRepository()
            val deletionUseCases = FakeSettingsDeletionUseCases()
            deletionUseCases.prepareModelDeletion.result =
                PreparedModelDeletion.Ready(ModelDeletionTarget.ApiProvider(ApiCredentialsId("local-9")))
            val coordinator = coordinator(apiProviderUseCases, vaultPort, repository, deletionUseCases)
            var succeeded = false
            var snackbar: String? = null

            coordinator.onDeleteVaultedApiModelAsset(
                scope = this,
                deletionState = MutableStateFlow(DeletionTransientState()),
                request =
                    vaultDeleteRequest(),
                onShowSnackbar = { snackbar = it },
                onSuccess = { succeeded = true },
            )
            advanceUntilIdle()

            assertFalse(succeeded)
            assertNotNull(snackbar)
            assertTrue(snackbar!!.contains("delete", ignoreCase = true))
            assertEquals(1, repository.getAllCredentials().size)
        }

    @Test
    fun `typed-key save on a vaulted draft while signed out is blocked without touching the vault`() =
        runTest {
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val vaultPort = FakeByokVaultPort()
            val repository = seededVaultRepository()
            val coordinator = coordinator(apiProviderUseCases, vaultPort, repository)
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft = draftUi(credentialsId = "local-9", vaultId = "cred-1"),
                    ),
                )
            var succeeded = false
            var snackbar: String? = null

            coordinator.onSaveApiCredentials(
                scope = this,
                apiState = apiState,
                currentApiKey = MutableStateFlow("sk-device"),
                callbacks =
                    VaultSaveCallbacks(
                        onSuccess = { _, _ -> succeeded = true },
                        onShowSnackbar = { snackbar = it },
                    ),
                isSignedIn = false,
            )
            advanceUntilIdle()

            assertFalse(succeeded)
            assertEquals("Sign in to store your provider key in your vault.", snackbar)
            assertTrue(vaultPort.enrollCalls.isEmpty())
            assertTrue(vaultPort.deleteCalls.isEmpty())
            assertTrue(apiProviderUseCases.saveApiProviderDraft.calls.isEmpty())
            assertEquals(
                ByokVaultCredentialMarker.aliasFor("cred-1"),
                repository.getAllCredentials().single().credentialAlias,
            )
        }

    @Test
    fun `typed-key save on an existing device-key row migrates the row in place`() =
        runTest {
            val fixture =
                vaultSaveFixture(
                    repository = seededVaultRepository(),
                    draft = draftUi(credentialsId = "local-9"),
                )
            val save = runCredentialSave(fixture.coordinator, fixture.apiState, apiKey = "sk-device")

            assertTrue(save.succeeded)
            assertEquals("Credentials saved", save.snackbar)
            assertEquals(1, fixture.vaultPort.enrollCalls.size)
            assertTrue(fixture.vaultPort.deleteCalls.isEmpty())
            assertTrue(fixture.apiProviderUseCases.saveApiProviderDraft.calls.isEmpty())
            assertEquals(1, fixture.repository.getAllCredentials().size)
            assertEquals(ApiCredentialsId("local-9"), fixture.repository.getAllCredentials().single().id)
            assertEquals(
                ByokVaultCredentialMarker.aliasFor("cred-1"),
                fixture.repository.getAllCredentials().single().credentialAlias,
            )
        }

    @Test
    fun `blank legacy re-save keeps the vaulted row untouched`() =
        runTest {
            val fixture =
                vaultSaveFixture(
                    repository = seededVaultRepository(),
                    draft = draftUi(credentialsId = "local-9", vaultId = "cred-1"),
                )
            fixture.apiProviderUseCases.saveApiProviderDraft.result =
                Result.success(
                    ApiProviderDraftSaveResult(
                        persistedAsset = domainAsset("local-9", ByokVaultCredentialMarker.aliasFor("cred-1")),
                    ),
                )
            val save =
                runCredentialSave(fixture.coordinator, fixture.apiState, apiKey = "", isSignedIn = false)

            assertTrue(save.succeeded)
            assertTrue(fixture.vaultPort.deleteCalls.isEmpty())
            assertEquals(
                ByokVaultCredentialMarker.aliasFor("cred-1"),
                fixture.apiProviderUseCases.saveApiProviderDraft.calls
                    .single()
                    .credentialAlias,
            )
        }

    @Test
    fun `vault enroll forwards a custom base URL and endpoint mode`() =
        runTest {
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val vaultPort = FakeByokVaultPort()
            val repository = FakeApiModelPort()
            apiProviderUseCases.getApiModelAssets.flow =
                MutableStateFlow(listOf(domainAsset("local-1", ByokVaultCredentialMarker.aliasFor("cred-1"))))
            val coordinator = coordinator(apiProviderUseCases, vaultPort, repository)
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft = draftUi(baseUrl = "https://custom.example.test/v1"),
                    ),
                )

            coordinator.onSaveApiCredentials(
                scope = this,
                apiState = apiState,
                currentApiKey = MutableStateFlow("sk-secret"),
                callbacks =
                    VaultSaveCallbacks(
                        onSuccess = { _, _ -> },
                        onShowSnackbar = {},
                    ),
                isSignedIn = true,
            )
            advanceUntilIdle()

            assertEquals(listOf("https://custom.example.test/v1"), vaultPort.enrollBaseUrlCalls)
            assertEquals(listOf(OpenAiApiMode.RESPONSES), vaultPort.enrollModeCalls)
            val saved = repository.saveCredentialsCalls.single()
            assertEquals("https://custom.example.test/v1", saved.credentials.baseUrl)
            assertEquals(OpenAiApiMode.RESPONSES, saved.credentials.openaiApiMode)
        }

    @Test
    fun `blank-key edit of a saved vaulted credential updates vault metadata instead of enrolling`() =
        runTest {
            val fixture =
                vaultSaveFixture(
                    repository = seededVaultRepository(),
                    draft =
                        draftUi(
                            credentialsId = "local-9",
                            vaultId = "cred-1",
                            baseUrl = "https://custom.example.test/v1",
                        ),
                )
            val save = runCredentialSave(fixture.coordinator, fixture.apiState, apiKey = "")

            assertTrue(save.succeeded)
            assertTrue(fixture.vaultPort.enrollCalls.isEmpty())
            val update = fixture.vaultPort.updateCalls.single()
            assertEquals("cred-1", update.vaultCredentialId)
            assertEquals("Main", update.label)
            assertEquals("https://custom.example.test/v1", update.baseUrl)
            assertEquals(OpenAiApiMode.RESPONSES, update.openaiApiMode)
            val stored = fixture.repository.getCredentialsById(ApiCredentialsId("local-9"))
            assertEquals("https://custom.example.test/v1", stored?.baseUrl)
            assertEquals(OpenAiApiMode.RESPONSES, stored?.openaiApiMode)
        }

    @Test
    fun `blank-key edit clearing the base URL stores null`() =
        runTest {
            val repository =
                FakeApiModelPort().apply {
                    seedCredentials(
                        listOf(
                            ApiCredentials(
                                id = ApiCredentialsId("local-9"),
                                displayName = "Main",
                                provider = ApiProvider.OPENAI,
                                baseUrl = "https://custom.example.test/v1",
                                credentialAlias = ByokVaultCredentialMarker.aliasFor("cred-1"),
                                encryptedApiKey = null,
                                openaiApiMode = OpenAiApiMode.CHAT_COMPLETIONS,
                            ),
                        ),
                    )
                }
            val fixture =
                vaultSaveFixture(
                    repository = repository,
                    draft = draftUi(credentialsId = "local-9", vaultId = "cred-1", baseUrl = null),
                )

            runCredentialSave(fixture.coordinator, fixture.apiState, apiKey = "")

            assertNull(fixture.vaultPort.updateCalls.single().baseUrl)
            assertNull(repository.getCredentialsById(ApiCredentialsId("local-9"))?.baseUrl)
        }

    @Test
    fun `test connection runs for a saved vaulted asset with its vault alias`() =
        runTest {
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val coordinator =
                coordinator(apiProviderUseCases, FakeByokVaultPort(), FakeApiModelPort())
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(assetDraft = draftUi(credentialsId = "local-9", vaultId = "cred-1")),
                )

            coordinator.onTestApiProviderConnection(
                scope = this,
                apiState = apiState,
                currentApiKey = MutableStateFlow(""),
                onShowSnackbar = {},
            )
            advanceUntilIdle()

            val call = apiProviderUseCases.testApiProviderConnection.calls.single()
            assertEquals(ApiProvider.OPENAI, call.provider)
            assertEquals("", call.currentApiKey)
            assertEquals(ByokVaultCredentialMarker.aliasFor("cred-1"), call.credentialAlias)
        }

    @Test
    fun `vaulted test success is invalidated by editing the draft base URL`() =
        runTest {
            val fixtures = FakeSettingsApiProviderUseCases()
            val coordinator = coordinator(fixtures, FakeByokVaultPort(), FakeApiModelPort())
            val currentApiKey = MutableStateFlow("")
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(assetDraft = draftUi(credentialsId = "local-9", vaultId = "cred-1")),
                )

            coordinator.onTestApiProviderConnection(
                scope = this,
                apiState = apiState,
                currentApiKey = currentApiKey,
                onShowSnackbar = {},
            )
            advanceUntilIdle()
            assertEquals(ApiConnectionTestStatus.SUCCESS, apiState.value.connectionTestStatus)

            coordinator.onApiProviderAssetDraftChange(
                scope = this,
                apiState = apiState,
                currentApiKey = currentApiKey,
                asset =
                    draftUi(
                        credentialsId = "local-9",
                        vaultId = "cred-1",
                        baseUrl = "https://draft-only.example.test/v1",
                    ),
            )
            advanceUntilIdle()

            assertEquals(ApiConnectionTestStatus.IDLE, apiState.value.connectionTestStatus)
        }

    @Test
    fun `vaulted test is skipped when the draft base URL differs from the saved asset`() =
        runTest {
            val fixtures = FakeSettingsApiProviderUseCases()
            val coordinator = coordinator(fixtures, FakeByokVaultPort(), FakeApiModelPort())
            val saved =
                draftUi(
                    credentialsId = "local-9",
                    vaultId = "cred-1",
                    baseUrl = "https://proxy.example.test/v1",
                )
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        selectedAsset = saved,
                        assetDraft =
                            saved.copy(baseUrl = "https://other.example.test/v1"),
                    ),
                )

            coordinator.onTestApiProviderConnection(
                scope = this,
                apiState = apiState,
                currentApiKey = MutableStateFlow(""),
                onShowSnackbar = {},
            )
            advanceUntilIdle()

            assertTrue(fixtures.testApiProviderConnection.calls.isEmpty())
        }

    @Test
    fun `vaulted test is skipped when the draft mode differs from the saved asset`() =
        runTest {
            val fixtures = FakeSettingsApiProviderUseCases()
            val coordinator = coordinator(fixtures, FakeByokVaultPort(), FakeApiModelPort())
            val saved =
                draftUi(
                    credentialsId = "local-9",
                    vaultId = "cred-1",
                    baseUrl = "https://proxy.example.test/v1",
                )
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        selectedAsset = saved,
                        assetDraft = saved.copy(openaiApiMode = OpenAiApiModeUi.CHAT_COMPLETIONS),
                    ),
                )

            coordinator.onTestApiProviderConnection(
                scope = this,
                apiState = apiState,
                currentApiKey = MutableStateFlow(""),
                onShowSnackbar = {},
            )
            advanceUntilIdle()

            assertTrue(fixtures.testApiProviderConnection.calls.isEmpty())
        }

    @Test
    fun `vaulted test runs when the draft base URL matches the saved asset after normalization`() =
        runTest {
            val fixtures = FakeSettingsApiProviderUseCases()
            val coordinator = coordinator(fixtures, FakeByokVaultPort(), FakeApiModelPort())
            val saved =
                draftUi(
                    credentialsId = "local-9",
                    vaultId = "cred-1",
                    baseUrl = "https://proxy.example.test/v1",
                )
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        selectedAsset = saved,
                        assetDraft = saved.copy(baseUrl = "https://proxy.example.test/v1/"),
                    ),
                )

            coordinator.onTestApiProviderConnection(
                scope = this,
                apiState = apiState,
                currentApiKey = MutableStateFlow(""),
                onShowSnackbar = {},
            )
            advanceUntilIdle()

            assertEquals(1, fixtures.testApiProviderConnection.calls.size)
        }

    @Test
    fun `typed key test runs with an edited draft base URL`() =
        runTest {
            val fixtures = FakeSettingsApiProviderUseCases()
            val coordinator = coordinator(fixtures, FakeByokVaultPort(), FakeApiModelPort())
            val saved =
                draftUi(
                    credentialsId = "local-9",
                    vaultId = "cred-1",
                    baseUrl = "https://proxy.example.test/v1",
                )
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        selectedAsset = saved,
                        assetDraft = saved.copy(baseUrl = "https://other.example.test/v1"),
                    ),
                )

            coordinator.onTestApiProviderConnection(
                scope = this,
                apiState = apiState,
                currentApiKey = MutableStateFlow("sk-secret"),
                onShowSnackbar = {},
            )
            advanceUntilIdle()

            assertEquals(1, fixtures.testApiProviderConnection.calls.size)
        }

    @Test
    fun `vaulted draft difference predicate ignores a typed key`() {
        val saved =
            draftUi(
                credentialsId = "local-9",
                vaultId = "cred-1",
                baseUrl = "https://proxy.example.test/v1",
            )
        val draft = saved.copy(baseUrl = "https://other.example.test/v1")
        assertTrue(
            vaultedDraftDiffersFromSaved(draft, saved, apiKey = "", credentialAlias = saved.credentialAlias),
        )
        assertFalse(
            vaultedDraftDiffersFromSaved(draft, saved, apiKey = "sk-secret", credentialAlias = saved.credentialAlias),
        )
        assertFalse(
            vaultedDraftDiffersFromSaved(saved, saved, apiKey = "", credentialAlias = saved.credentialAlias),
        )
    }

    private class VaultSaveFixture(
        val apiProviderUseCases: FakeSettingsApiProviderUseCases,
        val vaultPort: FakeByokVaultPort,
        val repository: FakeApiModelPort,
        val coordinator: ByokProvidersCoordinator,
        val apiState: MutableStateFlow<ApiProvidersTransientState>,
    )

    private fun vaultSaveFixture(
        repository: FakeApiModelPort,
        draft: ApiModelAssetUi,
        vaultPort: FakeByokVaultPort = FakeByokVaultPort(),
    ): VaultSaveFixture {
        val apiProviderUseCases = FakeSettingsApiProviderUseCases()
        apiProviderUseCases.getApiModelAssets.flow =
            MutableStateFlow(listOf(domainAsset("local-9", ByokVaultCredentialMarker.aliasFor("cred-1"))))
        return VaultSaveFixture(
            apiProviderUseCases = apiProviderUseCases,
            vaultPort = vaultPort,
            repository = repository,
            coordinator = coordinator(apiProviderUseCases, vaultPort, repository),
            apiState = MutableStateFlow(ApiProvidersTransientState(assetDraft = draft)),
        )
    }

    private data class RecordedSave(
        val succeeded: Boolean,
        val snackbar: String?,
    )

    private fun TestScope.runCredentialSave(
        coordinator: ByokProvidersCoordinator,
        apiState: MutableStateFlow<ApiProvidersTransientState>,
        apiKey: String,
        isSignedIn: Boolean = true,
    ): RecordedSave {
        var succeeded = false
        var snackbar: String? = null
        coordinator.onSaveApiCredentials(
            scope = this,
            apiState = apiState,
            currentApiKey = MutableStateFlow(apiKey),
            callbacks =
                VaultSaveCallbacks(
                    onSuccess = { _, _ -> succeeded = true },
                    onShowSnackbar = { snackbar = it },
                ),
            isSignedIn = isSignedIn,
        )
        advanceUntilIdle()
        return RecordedSave(succeeded = succeeded, snackbar = snackbar)
    }

    @Test
    fun `credentials save is disabled for a non-https base URL`() {
        val editor = ApiProviderEditorUiState()
        assertFalse(
            isCredentialsSaveEnabled(editor, draftUi(baseUrl = "http://proxy.example.test/v1"), "sk-secret"),
        )
        assertTrue(
            isCredentialsSaveEnabled(editor, draftUi(baseUrl = "https://proxy.example.test/v1"), "sk-secret"),
        )
        assertTrue(isCredentialsSaveEnabled(editor, draftUi(baseUrl = null), "sk-secret"))
    }

    @Test
    fun `credentials save ignores a legacy base URL on a vault provider without custom base URL support`() {
        val vaultEditor = ApiProviderEditorUiState(vaultEnrollmentApplies = true)
        assertTrue(
            isCredentialsSaveEnabled(
                vaultEditor,
                draftUi(provider = ApiProvider.GOOGLE, baseUrl = "http://legacy.example.test/v1"),
                "sk-secret",
            ),
        )
        assertFalse(
            isCredentialsSaveEnabled(
                vaultEditor,
                draftUi(provider = ApiProvider.ANTHROPIC, baseUrl = "http://proxy.example.test/v1"),
                "sk-secret",
            ),
        )
        assertFalse(
            isCredentialsSaveEnabled(
                ApiProviderEditorUiState(vaultEnrollmentApplies = false),
                draftUi(provider = ApiProvider.GOOGLE, baseUrl = "http://legacy.example.test/v1"),
                "sk-secret",
            ),
        )
    }

    @Test
    fun `merged vault error copy is identical for shared failures and distinct per operation`() {
        val expired = "Your session has expired. Sign in again and try again."
        assertEquals(expired, byokVaultErrorMessage(ProvidedInferenceException.Unauthenticated(), ByokVaultOperation.STORE))
        assertEquals(expired, byokVaultErrorMessage(ProvidedInferenceException.Unauthenticated(), ByokVaultOperation.DELETE))
        assertTrue(
            byokVaultErrorMessage(ProvidedInferenceException.Upstream(500, "boom"), ByokVaultOperation.STORE)
                .contains("store"),
        )
        assertTrue(
            byokVaultErrorMessage(ProvidedInferenceException.Upstream(500, "boom"), ByokVaultOperation.DELETE)
                .contains("delete"),
        )
        assertEquals(
            "Vault storage is not available for this account.",
            byokVaultErrorMessage(ProvidedInferenceException.EntitlementRequired("entitlement_required"), ByokVaultOperation.STORE),
        )
    }

    @Test
    fun `vault error copy names the base URL for an invalid store request`() {
        assertEquals(
            "That base URL isn't valid. Use a public https:// URL without query parameters.",
            byokVaultErrorMessage(
                ProvidedInferenceException.Upstream(400, "invalid_request"),
                ByokVaultOperation.STORE,
            ),
        )
        assertTrue(
            byokVaultErrorMessage(
                ProvidedInferenceException.Upstream(400, "invalid_request"),
                ByokVaultOperation.DELETE,
            ).contains("delete"),
        )
        assertTrue(
            byokVaultErrorMessage(
                ProvidedInferenceException.Upstream(400, "other_error"),
                ByokVaultOperation.STORE,
            ).contains("store"),
        )
    }

    @Test
    fun `vault error copy surfaces a not-configured message`() {
        val message = "Cannot update a vault credential under a different provider."
        assertEquals(
            message,
            byokVaultErrorMessage(
                InferenceModelNotConfiguredException(message),
                ByokVaultOperation.STORE,
            ),
        )
        assertEquals(
            message,
            byokVaultErrorMessage(
                InferenceModelNotConfiguredException(message),
                ByokVaultOperation.DELETE,
            ),
        )
    }
}
