package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveEmbeddingProgressUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsUseCases
import com.browntowndev.enclave.application.usecase.telemetry.ObserveUsageSpendSummaryUseCase
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

private const val STATE_SHARING_TIMEOUT_MS = 5_000L

// ENC-1438 (LongParameterList, 14 params): Cohesive input contract for settings-screen state assembly.; grouping rejected: splitting the source list would scatter the one uiState path this type owns.
@Suppress("LongParameterList")
internal class SettingsUiStateProvider
    @Inject
    constructor(
        private val settingsUseCases: SettingsUseCases,
        private val settingsUiStateFactory: SettingsUiStateFactory,
        private val observeEntitlementStateUseCase: ObserveEntitlementStateUseCase,
        private val observeUsageSpendSummaryUseCase: ObserveUsageSpendSummaryUseCase,
        private val observeEmbeddingProgress: ObserveEmbeddingProgressUseCase,
        private val observeDownloadWorkUseCase: ObserveDownloadWorkUseCase,
        private val usageSpendDelegate: SettingsUsageSpendDelegate,
        private val byokState: ByokConfigureStateHolder,
        private val ttsHolder: TtsConfigureStateHolder,
        private val liveVoiceHolder: LiveVoiceConfigureStateHolder,
        private val mediaHolder: MediaConfigureStateHolder,
        private val localModelHolder: LocalModelConfigureStateHolder,
        private val assignmentHolder: AssignmentStateHolder,
        private val transientState: SettingsTransientStateHolder,
    ) {
        val persistedSettings: Flow<SettingsData> = settingsUseCases.preferences.getSettings()

        // Assignment use cases for the live-voice delete forward (ENC-1060).
        val assignments = settingsUseCases.assignments

        private val localModelAssetsFlow = settingsUseCases.localModels.getLocalModelAssets()
        private val modelPackRowsFlow = localModelPackRowsFlow(settingsUseCases.localModels, observeDownloadWorkUseCase)
        private val localModelPresenceFlow = localModelPresenceFlow(settingsUseCases.localModels, observeDownloadWorkUseCase)
        private val memoriesFlow =
            settingsUseCases.memories.getAllMemoriesFlow().map { list -> list.map { StoredMemory(it.id, it.content, it.category.toUi()) } }
        private val apiModelAssetsFlow = settingsUseCases.apiProviders.getApiModelAssets()
        private val ttsProviderAssetsFlow = settingsUseCases.tts.getTtsProviders()
        private val liveVoiceProviderAssetsFlow = settingsUseCases.liveVoice.getLiveVoiceProviders()
        private val mediaProviderAssetsFlow = settingsUseCases.media.getMediaProviders()
        private val usageSpendSummaryFlow =
            transientState.usageSpendPeriod.flatMapLatest { observeUsageSpendSummaryUseCase(it.toDomain()) }.distinctUntilChanged()
        private val providedMonthlyUsageFlow = usageSpendDelegate.providedMonthlyUsageFlow(transientState.providedUsageOpenRequests)

        fun isAuthenticated(): Boolean = settingsUseCases.auth.getAuthState().value is AuthState.Authenticated

        fun startRoster(scope: CoroutineScope) {
            // ENC-1043: re-check the live Provided catalog on settings entry.
            // Remote Config stays once-guarded; the first frame never waits on the network.
            assignments.observeProvidedRoster.start(scope)
        }

        fun uiState(scope: CoroutineScope): StateFlow<SettingsUiState> =
            combine(
                settingsUiStateFactory.observeUiState(screenSources()),
                byokState.currentApiKey,
            ) { state, apiKey ->
                state.copy(currentApiKey = apiKey)
            }.stateIn(
                scope = scope,
                started = SharingStarted.WhileSubscribed(STATE_SHARING_TIMEOUT_MS),
                initialValue = SettingsUiState(),
            )

        private fun screenSources(): SettingsUiStateSources =
            SettingsUiStateSources(
                persistedSettings = persistedSettings,
                localAssets = localModelAssetsFlow,
                apiAssets = apiModelAssetsFlow,
                ttsAssets = ttsProviderAssetsFlow,
                liveVoiceAssets = liveVoiceProviderAssetsFlow,
                mediaAssets = mediaProviderAssetsFlow,
                defaultModels = assignments.getDefaultModels(),
                authState = settingsUseCases.auth.getAuthState(),
                entitlementState = observeEntitlementStateUseCase(),
                sheetVisibility = transientState.sheetVisibility,
                memories = memoriesFlow,
                feedbackText = transientState.feedbackText,
                localModelsState = localModelHolder.localModelsState,
                apiState = byokState.apiState,
                ttsState = ttsHolder.ttsState,
                liveVoiceState = liveVoiceHolder.liveVoiceState,
                mediaState = mediaHolder.mediaState,
                searchSkillState = byokState.searchSkillState,
                assignmentsState = assignmentHolder.assignmentsState,
                deletionState = byokState.deletionState,
                memoriesState = transientState.memoriesState,
                dataControlsState = transientState.dataControlsState,
                currentTavilyApiKey = byokState.currentTavilyApiKey,
                currentExaApiKey = byokState.currentExaApiKey,
                currentXApiKey = transientState.currentXApiKey,
                xSearchState = transientState.xSearchState,
                syncIndexingStatus = observeEmbeddingProgress.syncIndexingStatus,
                syncRetryRequired = transientState.syncRetryRequired,
                isGoogleSignInInFlight = transientState.isGoogleSignInInFlight,
                accountSwitchWipe =
                    combine(
                        transientState.pendingAccountSwitchWipe,
                        transientState.isAccountSwitchWipeRunning,
                        transientState.accountSwitchWipeLocalDataMayBeDeleted,
                    ) { pendingWipe, wipeRunning, wipeMayBeDeleted ->
                        AccountSwitchWipeState(pendingWipe, wipeRunning, wipeMayBeDeleted)
                    },
                usageSpendSummary = usageSpendSummaryFlow,
                providedMonthlyUsageResult = providedMonthlyUsageFlow,
                modelPackRows = modelPackRowsFlow,
                localModelPresence = localModelPresenceFlow,
                enabledModelsState = assignments.observeEnabledModels(),
                byokEnabledModelsState = assignments.observeByokEnabledModels(),
                localEnabledModelsState = assignments.observeLocalEnabledModels(),
                providedMediaEnabledModelsState = assignments.observeProvidedMediaEnabledModels(),
                providedMediaCatalogState = assignments.observeProvidedMediaCatalog.loadState,
                providedRosterData = assignments.observeProvidedRoster(),
                enabledModelsTransient = assignmentHolder.enabledModelsTransient,
            )
    }

private fun UsagePeriodUi.toDomain(): UsagePeriod =
    when (this) {
        UsagePeriodUi.LIFETIME -> UsagePeriod.LIFETIME
        UsagePeriodUi.CURRENT_MONTH -> UsagePeriod.CURRENT_MONTH
    }
