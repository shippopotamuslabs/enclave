package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ModelDeletionTarget
import com.browntowndev.enclave.application.usecase.settings.PreparedModelDeletion
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeByokVaultPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CancellationException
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

/** ENC-1168 vault outcome telemetry: pinned emitted outcomes for blocked saves and vault enroll/delete failures. */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainDispatcherRule::class)
class ByokVaultOutcomeTelemetryTest : ByokVaultTestSupport {
    @Test
    fun `signed-out blocked save emits one auth blocked outcome for a new row`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val coordinator =
                coordinator(FakeSettingsApiProviderUseCases(), FakeByokVaultPort(), FakeApiModelPort(), telemetryEventPort = telemetryEventPort)
            val apiState = MutableStateFlow(ApiProvidersTransientState(assetDraft = draftUi()))

            saveApiCredentials(coordinator, this, apiState, isSignedIn = false)
            advanceUntilIdle()

            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_save.blocked",
                OperationErrorType.AUTH_UNAUTHENTICATED,
                "reason=auth_unauthenticated;provider=openai;row=new_credential",
            )
        }

    @Test
    fun `signed-out blocked save on a vaulted draft emits the vaulted row shape`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val coordinator =
                coordinator(FakeSettingsApiProviderUseCases(), FakeByokVaultPort(), FakeApiModelPort(), telemetryEventPort = telemetryEventPort)
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(assetDraft = draftUi(credentialsId = "local-9", vaultId = "cred-1")),
                )

            saveApiCredentials(coordinator, this, apiState, isSignedIn = false)
            advanceUntilIdle()

            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_save.blocked",
                OperationErrorType.AUTH_UNAUTHENTICATED,
                "reason=auth_unauthenticated;provider=openai;row=vaulted_credential",
            )
        }

    @Test
    fun `unsupported provider blocked save emits the unsupported outcome`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val coordinator =
                coordinator(FakeSettingsApiProviderUseCases(), FakeByokVaultPort(), FakeApiModelPort(), telemetryEventPort = telemetryEventPort)
            val apiState =
                MutableStateFlow(ApiProvidersTransientState(assetDraft = draftUi(provider = ApiProvider.ANTHROPIC)))
            val save = saveApiCredentials(coordinator, this, apiState, isSignedIn = true)
            advanceUntilIdle()

            assertEquals(
                "Anthropic cloud chat is not available through Enclave functions yet.",
                save.snackbar,
            )
            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_save.blocked",
                OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED,
                "reason=byok_vault_provider_unsupported;provider=anthropic;row=new_credential",
            )
        }

    @Test
    fun `legacy device-key blocked save emits the legacy outcome`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val coordinator =
                coordinator(FakeSettingsApiProviderUseCases(), FakeByokVaultPort(), FakeApiModelPort(), telemetryEventPort = telemetryEventPort)
            val apiState =
                MutableStateFlow(ApiProvidersTransientState(assetDraft = draftUi(credentialsId = "local-3")))

            saveApiCredentials(coordinator, this, apiState, isSignedIn = true)
            advanceUntilIdle()

            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_save.blocked",
                OperationErrorType.UNKNOWN,
                "reason=legacy_device_credential;provider=openai;row=legacy_device_credential",
            )
        }

    @Test
    fun `provider-switched vaulted draft with alias-only marker enrolls and cleans up the alias credential`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val vaultPort = FakeByokVaultPort()
            val repository = FakeApiModelPort()
            apiProviderUseCases.getApiModelAssets.flow =
                MutableStateFlow(listOf(domainAsset("local-5", ByokVaultCredentialMarker.aliasFor("cred-1"))))
            val coordinator =
                coordinator(apiProviderUseCases, vaultPort, repository, telemetryEventPort = telemetryEventPort)
            // Provider-switch shape: the raw vaulted:<id> alias survives
            // while byokVaultCredentialId was cleared by the mapper.
            val switchedDraft =
                draftUi(credentialsId = "local-5", vaultId = "cred-old").copy(byokVaultCredentialId = null)
            assertEquals(ByokVaultCredentialMarker.aliasFor("cred-old"), switchedDraft.credentialAlias)
            assertNull(switchedDraft.byokVaultCredentialId)
            val apiState = MutableStateFlow(ApiProvidersTransientState(assetDraft = switchedDraft))

            val save = saveApiCredentials(coordinator, this, apiState, isSignedIn = true)
            advanceUntilIdle()

            assertTrue(save.succeeded)
            assertNull(save.snackbar)
            assertEquals(1, vaultPort.enrollCalls.size)
            // Rotation cleanup uses the alias-derived previous id.
            assertEquals(listOf("cred-old"), vaultPort.deleteCalls)
            assertTrue(telemetryEventPort.emittedOperationOutcomes.isEmpty())
        }

    @Test
    fun `rotation cleanup delete failure emits the delete outcome and still succeeds`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val vaultPort = FakeByokVaultPort()
            vaultPort.deleteFailure = ProvidedInferenceException.Upstream(500, "boom")
            val repository = FakeApiModelPort()
            apiProviderUseCases.getApiModelAssets.flow =
                MutableStateFlow(listOf(domainAsset("local-5", ByokVaultCredentialMarker.aliasFor("cred-1"))))
            val coordinator =
                coordinator(apiProviderUseCases, vaultPort, repository, telemetryEventPort = telemetryEventPort)
            val switchedDraft =
                draftUi(credentialsId = "local-5", vaultId = "cred-old").copy(byokVaultCredentialId = null)
            val apiState = MutableStateFlow(ApiProvidersTransientState(assetDraft = switchedDraft))

            val save = saveApiCredentials(coordinator, this, apiState, isSignedIn = true)
            advanceUntilIdle()

            assertTrue(save.succeeded)
            assertEquals("Stored in your vault, but the old vault key couldn't be removed.", save.snackbar)
            assertNull(apiState.value.vaultSaveError)
            assertEquals(listOf("cred-old"), vaultPort.deleteCalls)
            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_delete",
                OperationErrorType.HTTP_5XX,
                "reason=vault_delete_failed;provider=openai;error=http_5xx",
            )
        }

    @Test
    fun `alias draft enroll guard failure emits the legacy blocked outcome`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val vaultPort = FakeByokVaultPort()
            vaultPort.enrollFailure =
                InferenceModelNotConfiguredException("Existing credential already holds a device API key")
            val coordinator =
                coordinator(FakeSettingsApiProviderUseCases(), vaultPort, FakeApiModelPort(), telemetryEventPort = telemetryEventPort)
            // Stored vaulted:<id> alias plus an existing credentials id:
            // the alias-first gate passes, then the enroll guard refuses.
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(assetDraft = draftUi(credentialsId = "local-3", vaultId = "cred-old")),
                )

            val save = saveApiCredentials(coordinator, this, apiState, isSignedIn = true)
            advanceUntilIdle()

            assertFalse(save.succeeded)
            assertEquals("Delete this credential and re-add it to store the key in your vault.", save.snackbar)
            assertEquals(1, vaultPort.enrollCalls.size)
            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_save.blocked",
                OperationErrorType.UNKNOWN,
                "reason=legacy_device_credential;provider=openai;row=vaulted_credential",
            )
            assertTrue(
                telemetryEventPort.emittedOperationOutcomes.none { it.operationName == "settings.provider.vault_save" },
            )
        }

    @Test
    fun `blank-key salvage with a device source while signed out emits the auth blocked outcome`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val coordinator =
                coordinator(FakeSettingsApiProviderUseCases(), FakeByokVaultPort(), FakeApiModelPort(), telemetryEventPort = telemetryEventPort)
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft = draftUi(),
                        selectedReusableApiCredentialAlias = "device-alias",
                    ),
                )
            val save = saveApiCredentials(coordinator, this, apiState, apiKey = "", isSignedIn = false)
            advanceUntilIdle()

            assertEquals("Sign in to store your provider key in your vault.", save.snackbar)
            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_save.blocked",
                OperationErrorType.AUTH_UNAUTHENTICATED,
                "reason=auth_unauthenticated;provider=openai;row=new_credential",
            )
        }

    @Test
    fun `blank-key salvage with a device source while signed in emits the device-key-retired outcome`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val coordinator =
                coordinator(FakeSettingsApiProviderUseCases(), FakeByokVaultPort(), FakeApiModelPort(), telemetryEventPort = telemetryEventPort)
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft = draftUi(credentialsId = "local-9"),
                        selectedReusableApiCredentialAlias = "device-alias",
                    ),
                )
            val save = saveApiCredentials(coordinator, this, apiState, apiKey = "", isSignedIn = true)
            advanceUntilIdle()

            assertEquals(
                "Keys stored on this device can no longer be used. Store the key in your vault instead.",
                save.snackbar,
            )
            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_save.blocked",
                OperationErrorType.UNKNOWN,
                "reason=device_key_retired;provider=openai;row=legacy_device_credential",
            )
        }

    @Test
    fun `successful enroll emits no vault outcome`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            apiProviderUseCases.getApiModelAssets.flow =
                MutableStateFlow(listOf(domainAsset("local-1", ByokVaultCredentialMarker.aliasFor("cred-1"))))
            val coordinator =
                coordinator(apiProviderUseCases, FakeByokVaultPort(), FakeApiModelPort(), telemetryEventPort = telemetryEventPort)
            val apiState = MutableStateFlow(ApiProvidersTransientState(assetDraft = draftUi()))

            saveApiCredentials(coordinator, this, apiState, isSignedIn = true)
            advanceUntilIdle()

            assertTrue(telemetryEventPort.emittedOperationOutcomes.isEmpty())
        }

    @Test
    fun `enroll unauthenticated failure emits the auth-mapped vault save outcome`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val vaultPort = FakeByokVaultPort()
            vaultPort.enrollFailure = ProvidedInferenceException.Unauthenticated()
            val coordinator =
                coordinator(FakeSettingsApiProviderUseCases(), vaultPort, FakeApiModelPort(), telemetryEventPort = telemetryEventPort)
            val apiState = MutableStateFlow(ApiProvidersTransientState(assetDraft = draftUi()))

            saveApiCredentials(coordinator, this, apiState, isSignedIn = true)
            advanceUntilIdle()

            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_save",
                OperationErrorType.AUTH_UNAUTHENTICATED,
                "reason=vault_enroll_failed;provider=openai;error=auth_unauthenticated",
            )
        }

    @Test
    fun `enroll upstream 5xx failure emits the http-5xx vault save outcome`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val vaultPort = FakeByokVaultPort()
            vaultPort.enrollFailure = ProvidedInferenceException.Upstream(500, "boom")
            val coordinator =
                coordinator(FakeSettingsApiProviderUseCases(), vaultPort, FakeApiModelPort(), telemetryEventPort = telemetryEventPort)
            val apiState = MutableStateFlow(ApiProvidersTransientState(assetDraft = draftUi()))

            saveApiCredentials(coordinator, this, apiState, isSignedIn = true)
            advanceUntilIdle()

            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_save",
                OperationErrorType.HTTP_5XX,
                "reason=vault_enroll_failed;provider=openai;error=http_5xx",
            )
        }

    @Test
    fun `enroll succeeds but the local save fails emits vault_save_failed`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val vaultPort = FakeByokVaultPort()
            val repository = FakeApiModelPort()
            repository.saveCredentialsFailure = IllegalStateException("db boom")
            val coordinator =
                coordinator(FakeSettingsApiProviderUseCases(), vaultPort, repository, telemetryEventPort = telemetryEventPort)
            val apiState = MutableStateFlow(ApiProvidersTransientState(assetDraft = draftUi()))

            val save = saveApiCredentials(coordinator, this, apiState, isSignedIn = true)
            advanceUntilIdle()

            assertEquals(1, vaultPort.enrollCalls.size)
            assertEquals(1, repository.saveCredentialsCalls.size)
            assertFalse(save.succeeded)
            assertNotNull(apiState.value.vaultSaveError)
            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_save",
                OperationErrorType.UNKNOWN,
                "reason=vault_save_failed;provider=openai;error=unknown",
            )
        }

    @Test
    fun `enroll cancellation emits no outcome and sets no sheet error`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val vaultPort = FakeByokVaultPort()
            vaultPort.enrollFailure = CancellationException("cancelled")
            val coordinator =
                coordinator(FakeSettingsApiProviderUseCases(), vaultPort, FakeApiModelPort(), telemetryEventPort = telemetryEventPort)
            val apiState = MutableStateFlow(ApiProvidersTransientState(assetDraft = draftUi()))

            val save = saveApiCredentials(coordinator, this, apiState, isSignedIn = true)
            advanceUntilIdle()

            assertFalse(save.succeeded)
            assertNull(apiState.value.vaultSaveError)
            assertTrue(telemetryEventPort.emittedOperationOutcomes.isEmpty())
        }

    @Test
    fun `vault delete failure emits the delete outcome without a provider when unresolvable`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val vaultPort = FakeByokVaultPort()
            vaultPort.deleteFailure = ProvidedInferenceException.Upstream(500, "boom")
            val deletionUseCases = FakeSettingsDeletionUseCases()
            deletionUseCases.prepareModelDeletion.result =
                PreparedModelDeletion.Ready(ModelDeletionTarget.ApiProvider(ApiCredentialsId("local-9")))
            val coordinator =
                coordinator(
                    FakeSettingsApiProviderUseCases(),
                    vaultPort,
                    seededVaultRepository(),
                    deletionUseCases,
                    telemetryEventPort = telemetryEventPort,
                )
            var succeeded = false

            coordinator.onDeleteVaultedApiModelAsset(
                scope = this,
                deletionState = MutableStateFlow(DeletionTransientState()),
                request =
                    vaultDeleteRequest(candidates = emptyList()),
                onShowSnackbar = {},
                onSuccess = { succeeded = true },
            )
            advanceUntilIdle()

            assertFalse(succeeded)
            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_delete",
                OperationErrorType.HTTP_5XX,
                "reason=vault_delete_failed;error=http_5xx",
            )
        }

    @Test
    fun `vault delete failure carries the captured provider after the local row is gone`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val vaultPort = FakeByokVaultPort()
            vaultPort.deleteFailure = ProvidedInferenceException.Upstream(503, "boom")
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            // Production shape: the row is in the already-collected
            // asset state at click time and gone from the assets flow
            // after the execute step removes it.
            val assetsFlow =
                MutableStateFlow(listOf(domainAsset("local-9", ByokVaultCredentialMarker.aliasFor("cred-1"))))
            apiProviderUseCases.getApiModelAssets.flow = assetsFlow
            val deletionUseCases = FakeSettingsDeletionUseCases()
            deletionUseCases.prepareModelDeletion.result =
                PreparedModelDeletion.Ready(ModelDeletionTarget.ApiProvider(ApiCredentialsId("local-9")))
            deletionUseCases.executeModelDeletionWithReassignment.onInvoke = { assetsFlow.value = emptyList() }
            val coordinator =
                coordinator(
                    apiProviderUseCases,
                    vaultPort,
                    seededVaultRepository(),
                    deletionUseCases,
                    telemetryEventPort = telemetryEventPort,
                )
            var succeeded = false

            coordinator.onDeleteVaultedApiModelAsset(
                scope = this,
                deletionState = MutableStateFlow(DeletionTransientState()),
                request =
                    vaultDeleteRequest(),
                onShowSnackbar = {},
                onSuccess = { succeeded = true },
            )
            advanceUntilIdle()

            assertFalse(succeeded)
            assertTrue(assetsFlow.value.isEmpty())
            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_delete",
                OperationErrorType.HTTP_5XX,
                "reason=vault_delete_failed;provider=openai;error=http_5xx",
            )
        }

    @Test
    fun `editor delete prefers the stored provider over an edited draft provider`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val vaultPort = FakeByokVaultPort()
            vaultPort.deleteFailure = ProvidedInferenceException.Upstream(503, "boom")
            val deletionUseCases = FakeSettingsDeletionUseCases()
            deletionUseCases.prepareModelDeletion.result =
                PreparedModelDeletion.Ready(ModelDeletionTarget.ApiProvider(ApiCredentialsId("local-9")))
            val coordinator =
                coordinator(
                    FakeSettingsApiProviderUseCases(),
                    vaultPort,
                    seededVaultRepository(),
                    deletionUseCases,
                    telemetryEventPort = telemetryEventPort,
                )
            var succeeded = false

            coordinator.onDeleteVaultedApiModelAsset(
                scope = this,
                deletionState = MutableStateFlow(DeletionTransientState()),
                request =
                    vaultDeleteRequest(
                        candidates =
                            listOf(draftUi(credentialsId = "local-9", vaultId = "cred-1")) +
                                listOf(
                                    draftUi(
                                        credentialsId = "local-9",
                                        provider = ApiProvider.ANTHROPIC,
                                        vaultId = "cred-1",
                                    ),
                                ),
                    ),
                onShowSnackbar = {},
                onSuccess = { succeeded = true },
            )
            advanceUntilIdle()

            assertFalse(succeeded)
            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_delete",
                OperationErrorType.HTTP_5XX,
                "reason=vault_delete_failed;provider=openai;error=http_5xx",
            )
        }

    @Test
    fun `provider-switched vaulted draft still counts as vault enrollment`() {
        // The mapper clears byokVaultCredentialId for a non-proxy
        // provider switch; the raw vaulted:<id> alias survives, so
        // the alias-first derivation must keep enrollment applying.
        val draft =
            draftUi(credentialsId = "local-9", provider = ApiProvider.OPENAI, vaultId = "cred-1")
                .copy(byokVaultCredentialId = null)

        assertTrue(
            byokVaultEnrollmentApplies(
                isSignedIn = true,
                provider = ApiProvider.OPENAI,
                credentialsId = draft.credentialsId,
                vaultCredentialId =
                    ByokVaultCredentialMarker.vaultCredentialIdFromAlias(draft.credentialAlias)
                        ?: draft.byokVaultCredentialId,
            ),
        )
        assertEquals("cred-1", draft.draftVaultValues().existingVaultCredentialId)
        assertTrue(draft.draftVaultValues().isVaulted)
    }

    @Test
    fun `swipe-delete-shaped vault delete failure carries the threaded provider`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val vaultPort = FakeByokVaultPort()
            vaultPort.deleteFailure = ProvidedInferenceException.Upstream(500, "boom")
            val deletionUseCases = FakeSettingsDeletionUseCases()
            deletionUseCases.prepareModelDeletion.result =
                PreparedModelDeletion.Ready(ModelDeletionTarget.ApiProvider(ApiCredentialsId("local-9")))
            val coordinator =
                coordinator(
                    FakeSettingsApiProviderUseCases(),
                    vaultPort,
                    seededVaultRepository(),
                    deletionUseCases,
                    telemetryEventPort = telemetryEventPort,
                )
            var succeeded = false

            // Swipe-delete never selects the tapped asset: the snapshot
            // holds a different (or no) asset, so only the threaded
            // provider can supply the segment.
            coordinator.onDeleteVaultedApiModelAsset(
                scope = this,
                deletionState = MutableStateFlow(DeletionTransientState()),
                request =
                    vaultDeleteRequest(provider = ApiProvider.ANTHROPIC),
                onShowSnackbar = {},
                onSuccess = { succeeded = true },
            )
            advanceUntilIdle()

            assertFalse(succeeded)
            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_delete",
                OperationErrorType.HTTP_5XX,
                "reason=vault_delete_failed;provider=anthropic;error=http_5xx",
            )
        }

    @Test
    fun `vault delete cancellation emits no outcome`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val deleteUseCase = FakeDeleteByokVaultCredentialUseCase()
            deleteUseCase.failure = CancellationException("cancelled")
            val coordinator =
                vaultCoordinator(FakeSettingsApiProviderUseCases(), deleteUseCase, telemetryEventPort)
            var cancelled = false

            try {
                coordinator.deleteVaultCredential("cred-1", null) {}
            } catch (e: CancellationException) {
                // Observed, not rethrown: runTest would cancel the test body.
                cancelled = true
            }

            assertTrue(cancelled)
            assertTrue(telemetryEventPort.emittedOperationOutcomes.isEmpty())
        }

    @Test
    fun `blocked save on a mapper-shaped vaulted Anthropic draft emits the vaulted row shape`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val vaultPort = FakeByokVaultPort()
            val coordinator =
                coordinator(FakeSettingsApiProviderUseCases(), vaultPort, FakeApiModelPort(), telemetryEventPort = telemetryEventPort)
            // Mapper shape for a non-proxy provider: the raw vaulted
            // marker stays in the alias while byokVaultCredentialId is
            // cleared (AssignmentSelectionUiMappers proxy-eligible gate).
            val mapperDraft =
                ApiModelAssetUiMapper().map(
                    domainAsset("local-7", ByokVaultCredentialMarker.aliasFor("cred-7"), ApiProvider.ANTHROPIC),
                )
            assertEquals(ByokVaultCredentialMarker.aliasFor("cred-7"), mapperDraft.credentialAlias)
            assertNull(mapperDraft.byokVaultCredentialId)
            val apiState = MutableStateFlow(ApiProvidersTransientState(assetDraft = mapperDraft))

            val save = saveApiCredentials(coordinator, this, apiState, isSignedIn = true)
            advanceUntilIdle()

            assertEquals("Anthropic cloud chat is not available through Enclave functions yet.", save.snackbar)
            assertTrue(vaultPort.enrollCalls.isEmpty())
            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_save.blocked",
                OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED,
                "reason=byok_vault_provider_unsupported;provider=anthropic;row=vaulted_credential",
            )
        }

    @Test
    fun `alias-only vaulted Anthropic delete reaches the server delete and emits the anthropic segment`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val vaultPort = FakeByokVaultPort()
            vaultPort.deleteFailure = ProvidedInferenceException.Upstream(503, "boom")
            val deletionUseCases = FakeSettingsDeletionUseCases()
            deletionUseCases.prepareModelDeletion.result =
                PreparedModelDeletion.Ready(ModelDeletionTarget.ApiProvider(ApiCredentialsId("local-7")))
            val coordinator =
                coordinator(
                    FakeSettingsApiProviderUseCases(),
                    vaultPort,
                    seededVaultRepository(),
                    deletionUseCases,
                    telemetryEventPort = telemetryEventPort,
                )
            // Mapper-shaped non-proxy asset: the vaulted:<id> alias
            // survives while the UI vault id field is cleared, so the
            // alias-first derivation must supply the server delete id.
            val mapperAsset =
                ApiModelAssetUiMapper().map(
                    domainAsset("local-7", ByokVaultCredentialMarker.aliasFor("cred-7"), ApiProvider.ANTHROPIC),
                )
            assertNull(mapperAsset.byokVaultCredentialId)
            assertEquals("cred-7", mapperAsset.draftVaultValues().existingVaultCredentialId)
            var succeeded = false

            coordinator.onDeleteVaultedApiModelAsset(
                scope = this,
                deletionState = MutableStateFlow(DeletionTransientState()),
                request =
                    vaultDeleteRequest(
                        credentialsId = "local-7",
                        vaultCredentialId = mapperAsset.draftVaultValues().existingVaultCredentialId!!,
                        candidates = listOf(mapperAsset),
                    ),
                onShowSnackbar = {},
                onSuccess = { succeeded = true },
            )
            advanceUntilIdle()

            assertFalse(succeeded)
            assertEquals(listOf("cred-7"), vaultPort.deleteCalls)
            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_delete",
                OperationErrorType.HTTP_5XX,
                "reason=vault_delete_failed;provider=anthropic;error=http_5xx",
            )
        }

    @Test
    fun `post-enroll persisted lookup failure emits vault_save_failed not vault_enroll_failed`() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val apiProviderUseCases = FakeSettingsApiProviderUseCases()
            val vaultPort = FakeByokVaultPort()
            val repository = FakeApiModelPort()
            val coordinator =
                coordinator(apiProviderUseCases, vaultPort, repository, telemetryEventPort = telemetryEventPort)
            val apiState = MutableStateFlow(ApiProvidersTransientState(assetDraft = draftUi()))

            val save = saveApiCredentials(coordinator, this, apiState, isSignedIn = true)
            advanceUntilIdle()

            // Enroll and its local save succeeded; the persisted-asset
            // lookup over the empty asset flow then failed.
            assertEquals(1, vaultPort.enrollCalls.size)
            assertEquals(1, repository.saveCredentialsCalls.size)
            assertFalse(save.succeeded)
            assertNotNull(apiState.value.vaultSaveError)
            assertVaultFailureOutcome(
                telemetryEventPort.emittedOperationOutcomes.single(),
                "settings.provider.vault_save",
                OperationErrorType.UNKNOWN,
                "reason=vault_save_failed;provider=openai;error=unknown",
            )
            assertTrue(
                telemetryEventPort.emittedOperationOutcomes.none { it.errorMessage.orEmpty().contains("vault_enroll_failed") },
            )
        }
}
