package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.ProvidedTtsAsset
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import com.browntowndev.enclave.domain.model.telemetry.UsageSpendSummary
import com.browntowndev.enclave.feature.settings.usage.UsageSpendUiMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class AccountPresenceSettingsTest {
    private lateinit var factory: SettingsUiStateFactory

    @BeforeEach
    fun setup() {
        factory =
            buildSettingsUiStateFactory(
                localModelAssetUiMapper = LocalModelAssetUiMapper(),
                apiModelAssetUiMapper = ApiModelAssetUiMapper(),
                ttsProviderAssetUiMapper = TtsProviderAssetUiMapper(),
                mediaProviderAssetUiMapper = MediaProviderAssetUiMapper(),
                apiDiscoveryUiFilter = ApiDiscoveryUiFilter(),
                applyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase(),
                usageSpendUiMapper = UsageSpendUiMapper(),
            )
    }

    @Test
    fun `no account hides every cloud surface and forces local transcription`() {
        val state = factory.create(args(authState = AuthState.Unauthenticated))

        assertEquals(AccountPresenceUi.NO_ACCOUNT, state.home.accountPresence)
        assertEquals(TranscriptionModeUi.LOCAL, state.home.transcriptionMode)
        assertTrue(state.apiProvidersSheet.assets.isEmpty())
        assertTrue(state.ttsProvidersSheet.assets.isEmpty())
        assertTrue(state.ttsProvidersSheet.pickerAssets.isEmpty())
        assertTrue(state.liveVoiceProvidersSheet.assets.isEmpty())
        assertTrue(state.mediaProvidersSheet.assets.isEmpty())
        assertFalse(state.searchSkillEditor.enabled)
        assertFalse(state.xSearchEditor.enabled)
        assertFalse(state.dataControls.canDeleteAccount)
        assertEquals(AccountPresenceUi.NO_ACCOUNT, state.enabledModels.accountPresence)
        assertTrue(state.enabledModels.cloud.models.isEmpty())
        assertTrue(state.enabledModels.byok.models.isEmpty())
        assertTrue(state.assignments.providedAssets.isEmpty())
    }

    @Test
    fun `no account choice hides cloud surfaces while auth loads`() {
        val state =
            factory.create(
                args(
                    authState = AuthState.Loading,
                    persistedSettings =
                        SettingsData(
                            transcriptionMode = TranscriptionMode.CLOUD,
                            accountPresenceChoice = AccountPresenceChoice.NoAccount,
                        ),
                ),
            )

        assertEquals(AccountPresenceUi.NO_ACCOUNT, state.home.accountPresence)
        assertEquals(TranscriptionModeUi.LOCAL, state.home.transcriptionMode)
        assertTrue(state.apiProvidersSheet.assets.isEmpty())
    }

    @Test
    fun `signed in keeps every cloud surface unchanged`() {
        val state =
            factory.create(
                args(
                    authState =
                        AuthState.Authenticated(UserProfile("uid", "User", "u@example.com", null)),
                ),
            )

        assertEquals(AccountPresenceUi.SIGNED_IN, state.home.accountPresence)
        assertEquals(TranscriptionModeUi.CLOUD, state.home.transcriptionMode)
        assertEquals(1, state.apiProvidersSheet.assets.size)
        assertEquals(
            listOf("tts-1", ProvidedTtsAsset.ID.value),
            state.ttsProvidersSheet.pickerAssets.map { it.id },
        )
        assertEquals(1, state.liveVoiceProvidersSheet.assets.size)
        assertEquals(1, state.mediaProvidersSheet.assets.size)
        assertTrue(state.searchSkillEditor.enabled)
        assertTrue(state.xSearchEditor.enabled)
        assertTrue(state.dataControls.canDeleteAccount)
        assertEquals(AccountPresenceUi.SIGNED_IN, state.enabledModels.accountPresence)
        assertEquals(1, state.enabledModels.byok.models.size)
    }

    private fun args(
        authState: AuthState,
        persistedSettings: SettingsData =
            SettingsData(
                transcriptionMode = TranscriptionMode.CLOUD,
                searchEnabled = true,
                xSearchEnabled = true,
            ),
    ) =
        SettingsUiStateCreateArgs(
            persistedSettings = persistedSettings,
            localAssets = emptyList(),
            apiAssets = listOf(apiAsset()),
            ttsAssets = listOf(ttsAsset()),
            liveVoiceAssets = listOf(liveVoiceAsset()),
            mediaAssets = listOf(mediaAsset()),
            defaultModels = emptyList(),
            authState = authState,
            entitlementState = EntitlementState.SignedOut,
            sheetVisibility = SheetVisibilityState(),
            memories = emptyList(),
            feedbackText = "",
            localModelsState = LocalModelsTransientState(),
            apiState = ApiProvidersTransientState(),
            ttsState = TtsProvidersTransientState(),
            mediaState = MediaProvidersTransientState(),
            searchSkillState = SearchSkillTransientState(),
            assignmentsState = AssignmentDialogTransientState(),
            deletionState = DeletionTransientState(),
            memoriesState = MemoriesTransientState(),
            dataControlsState = DataControlsTransientState(),
            currentTavilyApiKey = "",
            currentExaApiKey = "",
            currentXApiKey = "",
            xSearchState = XSearchTransientState(),
            vaultReauthSheet = VaultReauthSheetState.Hidden,
            usageSpendSummary =
                UsageSpendSummary(
                    period = UsagePeriod.LIFETIME,
                    periodStartUtcMs = null,
                    periodEndUtcMs = null,
                    totalCostUsd = BigDecimal.ZERO,
                    telemetryBackedTurnCount = 0,
                    missingCostTurnCount = 0,
                    providerBreakdown = emptyList(),
                ),
        )

    private fun apiAsset() =
        ApiModelAsset(
            credentials =
                ApiCredentials(
                    id = ApiCredentialsId("cred-1"),
                    displayName = "OpenRouter",
                    provider = ApiProvider.OPENROUTER,
                    baseUrl = null,
                    credentialAlias = "alias-1",
                ),
            configurations =
                listOf(
                    ApiModelConfiguration(
                        id = ApiModelConfigurationId("cfg-1"),
                        apiCredentialsId = ApiCredentialsId("cred-1"),
                        modelId = "openai/gpt-5",
                        isMultimodal = false,
                        displayName = "GPT-5",
                    ),
                ),
        )

    private fun ttsAsset() =
        TtsProviderAsset(
            id = TtsProviderId("tts-1"),
            displayName = "Default OpenAI TTS",
            provider = ApiProvider.OPENAI,
            voiceName = "alloy",
            modelName = null,
            baseUrl = null,
            credentialAlias = "alias-1",
        )

    private fun liveVoiceAsset() =
        LiveVoiceProviderAsset(
            id = LiveVoiceProviderId("lv-1"),
            displayName = "Live Voice",
            provider = ApiProvider.OPENAI,
            voiceName = "alloy",
            credentialAlias = "alias-1",
        )

    private fun mediaAsset() =
        MediaProviderAsset(
            id = MediaProviderId("media-1"),
            displayName = "Images",
            provider = ApiProvider.OPENAI,
            capability = MediaCapability.IMAGE,
            credentialAlias = "alias-1",
        )
}
