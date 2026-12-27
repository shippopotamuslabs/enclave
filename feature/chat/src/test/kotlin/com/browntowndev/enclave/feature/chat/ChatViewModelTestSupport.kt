package com.browntowndev.enclave.feature.chat

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import com.browntowndev.enclave.application.port.inference.DenyOutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.ToolExecutionEventPort
import com.browntowndev.enclave.application.port.media.TtsPlaybackControllerPort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.DenyAllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.application.port.repository.UiSelectionPort
import com.browntowndev.enclave.application.telemetry.FakeInferenceTelemetryPort
import com.browntowndev.enclave.application.usecase.artifact.ExportArtifactDocumentsUseCase
import com.browntowndev.enclave.application.usecase.chat.ChatUseCases
import com.browntowndev.enclave.application.usecase.chat.GetModelDisplayNameUseCase
import com.browntowndev.enclave.application.usecase.chat.StageImageAttachmentUseCase
import com.browntowndev.enclave.application.usecase.inference.ActiveChatTurnSnapshotUseCase
import com.browntowndev.enclave.application.usecase.inference.CancelInferenceUseCase
import com.browntowndev.enclave.application.usecase.inference.ExecuteToolCallUseCase
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManager
import com.browntowndev.enclave.application.usecase.inference.ObserveOutboundToolConfirmationUseCase
import com.browntowndev.enclave.application.usecase.inference.ObserveToolExecutionEventsUseCase
import com.browntowndev.enclave.application.usecase.inference.ParseAppendBlocksArtifactIdUseCase
import com.browntowndev.enclave.application.usecase.inference.ParseWebSearchResultUseCase
import com.browntowndev.enclave.application.usecase.inference.ResolveOutboundToolConfirmationUseCase
import com.browntowndev.enclave.application.usecase.media.CaptureRealtimeAudioUseCase
import com.browntowndev.enclave.application.usecase.media.ControlTtsPlaybackUseCase
import com.browntowndev.enclave.application.usecase.media.StreamingAudioPlaybackUseCase
import com.browntowndev.enclave.application.usecase.media.VoiceChatAudioRouteUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.GetActiveModelConfigurationUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsUseCases
import com.browntowndev.enclave.application.usecase.share.ImportSharedChatUseCase
import com.browntowndev.enclave.application.usecase.share.ShareChatUseCase
import com.browntowndev.enclave.application.usecase.telemetry.ObserveChatTelemetryUseCase
import com.browntowndev.enclave.application.usecase.telemetry.ObserveMessageTelemetryUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.core.testing.fakeOperationOutcomeEmitter
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.core.testing.FakeUiSelectionRepository
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackCoordinator
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.feature.chat.delegates.ArtifactExportCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ChatInputCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ChatShareCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ChatTelemetryCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ChatUiStateReducer
import com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator
import com.browntowndev.enclave.feature.chat.delegates.LiveVoiceCoordinator
import com.browntowndev.enclave.feature.chat.delegates.SpeechInputCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ToolExecutionBannerCoordinator
import com.browntowndev.enclave.feature.chat.delegates.TtsController
import com.browntowndev.enclave.feature.chat.mapping.ChatMessageUiMapper
import com.browntowndev.enclave.feature.chat.mapping.PhotoAttachmentPolicyResolver
import com.browntowndev.enclave.feature.chat.stats.ChatTelemetryUiMapper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent

object ChatViewModelTestSupport {
    data class Harness(
        val viewModel: ChatViewModel,
        val inferenceOrchestrator: InferenceOrchestrator,
        val chatInputCoordinator: ChatInputCoordinator,
    )

    fun createViewModel(
        settingsUseCases: SettingsUseCases,
        chatUseCases: ChatUseCases,
        savedStateHandle: SavedStateHandle,
        cancelInferenceUseCase: CancelInferenceUseCase,
        inferenceLockManager: InferenceLockManager,
        modelDisplayNamesUseCase: GetModelDisplayNameUseCase,
        activeModelProvider: com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort,
        toolExecutionEventPort: ToolExecutionEventPort,
        errorHandler: ViewModelErrorHandler,
        loggingPort: LoggingPort = FakeLoggingPort(),
        activeChatTurnSnapshotPort: ActiveChatTurnSnapshotPort,
        playbackController: TtsPlaybackControllerPort,
        studioRepository: StudioPort,
        shareChatUseCase: ShareChatUseCase,
        importSharedChatUseCase: ImportSharedChatUseCase = FakeImportSharedChatUseCase(),
        chatRepository: ChatPort,
        exportArtifactDocumentsUseCase: ExportArtifactDocumentsUseCase,
        stageImageAttachmentUseCase: StageImageAttachmentUseCase,
        uiSelectionRepository: UiSelectionPort = FakeUiSelectionRepository(),
        inferenceTelemetryRepositoryPort: FakeInferenceTelemetryPort = FakeInferenceTelemetryPort(),
        setDefaultModelUseCase: com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase =
            com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase(),
        optionalPackUseCases: com.browntowndev.enclave.application.usecase.download.InFeatureOptionalPackUseCases =
            com.browntowndev.enclave.core.testing.download
                .FakeInFeatureOptionalPackUseCases()
                .bundle,
    ): ChatViewModel =
        createHarness(
            settingsUseCases = settingsUseCases,
            chatUseCases = chatUseCases,
            savedStateHandle = savedStateHandle,
            cancelInferenceUseCase = cancelInferenceUseCase,
            inferenceLockManager = inferenceLockManager,
            modelDisplayNamesUseCase = modelDisplayNamesUseCase,
            activeModelProvider = activeModelProvider,
            toolExecutionEventPort = toolExecutionEventPort,
            errorHandler = errorHandler,
            loggingPort = loggingPort,
            activeChatTurnSnapshotPort = activeChatTurnSnapshotPort,
            playbackController = playbackController,
            studioRepository = studioRepository,
            shareChatUseCase = shareChatUseCase,
            importSharedChatUseCase = importSharedChatUseCase,
            chatRepository = chatRepository,
            exportArtifactDocumentsUseCase = exportArtifactDocumentsUseCase,
            stageImageAttachmentUseCase = stageImageAttachmentUseCase,
            uiSelectionRepository = uiSelectionRepository,
            inferenceTelemetryRepositoryPort = inferenceTelemetryRepositoryPort,
            setDefaultModelUseCase = setDefaultModelUseCase,
            optionalPackUseCases = optionalPackUseCases,
        ).viewModel

    fun createHarness(
        settingsUseCases: SettingsUseCases,
        chatUseCases: ChatUseCases,
        savedStateHandle: SavedStateHandle,
        cancelInferenceUseCase: CancelInferenceUseCase,
        inferenceLockManager: InferenceLockManager,
        modelDisplayNamesUseCase: GetModelDisplayNameUseCase,
        activeModelProvider: com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort,
        toolExecutionEventPort: ToolExecutionEventPort,
        errorHandler: ViewModelErrorHandler,
        loggingPort: LoggingPort = FakeLoggingPort(),
        activeChatTurnSnapshotPort: ActiveChatTurnSnapshotPort,
        playbackController: TtsPlaybackControllerPort,
        studioRepository: StudioPort,
        shareChatUseCase: ShareChatUseCase,
        importSharedChatUseCase: ImportSharedChatUseCase = FakeImportSharedChatUseCase(),
        chatRepository: ChatPort,
        exportArtifactDocumentsUseCase: ExportArtifactDocumentsUseCase,
        stageImageAttachmentUseCase: StageImageAttachmentUseCase,
        uiSelectionRepository: UiSelectionPort = FakeUiSelectionRepository(),
        inferenceTelemetryRepositoryPort: FakeInferenceTelemetryPort = FakeInferenceTelemetryPort(),
        outboundToolConfirmationPort: OutboundToolConfirmationPort = DenyOutboundToolConfirmationPort,
        setDefaultModelUseCase: com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase =
            com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase(),
        optionalPackUseCases: com.browntowndev.enclave.application.usecase.download.InFeatureOptionalPackUseCases =
            com.browntowndev.enclave.core.testing.download
                .FakeInFeatureOptionalPackUseCases()
                .bundle,
    ): Harness {
        val chatMessageUiMapper = ChatMessageUiMapper()
        val inferenceOrchestrator =
            RecordingInferenceOrchestrator(
                chatUseCases = chatUseCases,
                settingsUseCases = settingsUseCases,
                cancelInferenceUseCase = cancelInferenceUseCase,
                activeChatTurnSnapshotPort = activeChatTurnSnapshotPort,
                chatRepository = chatRepository,
                errorHandler = errorHandler,
                savedStateHandle = savedStateHandle,
                pipelineExecutor = FakePipelineExecutorPort(),
                applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            )
        val chatInputCoordinator =
            ChatInputCoordinator(
                stageImageAttachmentUseCase = stageImageAttachmentUseCase,
                chatUseCases = chatUseCases,
                errorHandler = errorHandler,
            )
        val speechInputCoordinator =
            SpeechInputCoordinator(
                chatUseCases = chatUseCases,
                errorHandler = errorHandler,
                loggingPort = loggingPort,
            )
        val ttsController =
            TtsController(
                controlTtsPlaybackUseCase = ControlTtsPlaybackUseCase(playbackController),
                loggingPort = loggingPort,
                errorHandler = errorHandler,
            )
        val cacLifecyclePort =
            com.browntowndev.enclave.core.testing
                .FakeCacSessionLifecyclePort()
        val cacSessionPort =
            com.browntowndev.enclave.core.testing
                .FakeCacSessionPort()
        val cacGitHubPort = com.browntowndev.enclave.core.testing.FakeGitHubConnectionPort()
        val cacSessionCoordinator =
            com.browntowndev.enclave.feature.chat.delegates.CacSessionCoordinator(
                observeCacBindingUseCase =
                    com.browntowndev.enclave.application.usecase.cac.ObserveCacBindingUseCase(
                        cacLifecyclePort,
                    ),
                startCacSessionUseCase =
                    com.browntowndev.enclave.application.usecase.cac.StartCacSessionUseCase(
                        cacLifecyclePort,
                        com.browntowndev.enclave.core.testing.FakeEntitlementPort(
                            com.browntowndev.enclave.domain.model.entitlement.EntitlementState.Entitled(),
                        ),
                    ),
                stopCacSessionUseCase =
                    com.browntowndev.enclave.application.usecase.cac.StopCacSessionUseCase(
                        cacLifecyclePort,
                    ),
                listCacEnvironmentsUseCase =
                    com.browntowndev.enclave.application.usecase.cac.ListCacEnvironmentsUseCase(
                        cacSessionPort,
                    ),
                getGitHubConnectionUseCase = com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase(cacGitHubPort),
                getCacEnvironmentForApprovalUseCase =
                    com.browntowndev.enclave.application.usecase.cac.GetCacEnvironmentForApprovalUseCase(
                        com.browntowndev.enclave.core.testing
                            .FakeCacEnvironmentManagementPort(),
                    ),
                getGitHubConnectUrlUseCase = com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase(cacGitHubPort),
                bindCacEnvironmentRepoUseCase =
                    com.browntowndev.enclave.application.usecase.cac.BindCacEnvironmentRepoUseCase(
                        com.browntowndev.enclave.core.testing
                            .FakeCacEnvironmentManagementPort(),
                    ),
                stopIdleCacSessionsUseCase =
                    com.browntowndev.enclave.application.usecase.cac.StopIdleCacSessionsUseCase(
                        cacLifecyclePort,
                        cacSessionPort,
                        com.browntowndev.enclave.core.testing
                            .FakeCacChatBindingStorePort(),
                        com.browntowndev.enclave.core.testing
                            .FakeSettingsPort(),
                        com.browntowndev.enclave.domain.util
                            .SystemClock(),
                    ),
                startCacProgressPollingUseCase =
                    com.browntowndev.enclave.application.usecase.cac.StartCacProgressPollingUseCase(
                        com.browntowndev.enclave.core.testing
                            .FakeCacSessionProgressStarterPort(),
                    ),
                stopCacProgressPollingUseCase =
                    com.browntowndev.enclave.application.usecase.cac.StopCacProgressPollingUseCase(
                        com.browntowndev.enclave.core.testing
                            .FakeCacSessionProgressStarterPort(),
                    ),
                observeEntitlementStateUseCase =
                    com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase(
                        com.browntowndev.enclave.core.testing.FakeEntitlementPort(
                            com.browntowndev.enclave.domain.model.entitlement.EntitlementState.Entitled(),
                        ),
                    ),
                activeChatIdOwner = inferenceOrchestrator,
                errorHandler = errorHandler,
                loggingPort = loggingPort,
            )
        val providerAuthPromptPort =
            com.browntowndev.enclave.core.testing.FakeProviderAuthPromptPort()
        val providerAuthCoordinator =
            com.browntowndev.enclave.feature.chat.delegates.ProviderAuthCoordinator(
                getGitHubConnectionUseCase = com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase(cacGitHubPort),
                getGitHubConnectUrlUseCase = com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase(cacGitHubPort),
                observeProviderAuthPromptUseCase =
                    com.browntowndev.enclave.application.usecase.inference.ObserveProviderAuthPromptUseCase(
                        providerAuthPromptPort,
                    ),
                resolveProviderAuthPromptUseCase =
                    com.browntowndev.enclave.application.usecase.inference.ResolveProviderAuthPromptUseCase(
                        providerAuthPromptPort,
                    ),
                loggingPort = loggingPort,
            )
        val toolExecutionBannerCoordinator =
            ToolExecutionBannerCoordinator(
                observeToolExecutionEventsUseCase = ObserveToolExecutionEventsUseCase(toolExecutionEventPort),
                loggingPort = loggingPort,
                activeChatTurnSnapshotUseCase = ActiveChatTurnSnapshotUseCase(activeChatTurnSnapshotPort),
                parseWebSearchResultUseCase = ParseWebSearchResultUseCase(),
                parseAppendBlocksArtifactIdUseCase = ParseAppendBlocksArtifactIdUseCase(),
                clock = SystemClock(),
            )
        val artifactExportCoordinator =
            ArtifactExportCoordinator(
                chatUseCases = chatUseCases,
                updateArtifactExportPreferenceUseCase =
                    com.browntowndev.enclave.application.usecase.chat
                        .UpdateArtifactExportPreferenceUseCase(chatRepository),
                exportArtifactDocumentsUseCase = exportArtifactDocumentsUseCase,
                loggingPort = loggingPort,
                operationOutcomeEmitter =
                    com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter(
                        com.browntowndev.enclave.application.usecase.telemetry
                            .EmitOperationOutcomeUseCase(
                                com.browntowndev.enclave.core.testing.FakeTelemetryEventPort(),
                            ),
                        SystemClock(),
                        loggingPort,
                    ),
                clock = SystemClock(),
            )
        val chatShareCoordinator =
            ChatShareCoordinator(
                shareChatUseCase = shareChatUseCase,
                importSharedChatUseCase = importSharedChatUseCase,
                errorHandler = errorHandler,
            )
        val chatTelemetryCoordinator =
            ChatTelemetryCoordinator(
                observeMessageTelemetryUseCase =
                    ObserveMessageTelemetryUseCase(inferenceTelemetryRepositoryPort),
                observeChatTelemetryUseCase =
                    ObserveChatTelemetryUseCase(inferenceTelemetryRepositoryPort),
                mapper = ChatTelemetryUiMapper(),
            )
        val chatUiStateReducer = ChatUiStateReducer(chatMessageUiMapper = chatMessageUiMapper)
        val photoAttachmentPolicyResolver =
            PhotoAttachmentPolicyResolver(getActiveModelConfigurationUseCase = GetActiveModelConfigurationUseCase(activeModelProvider))
        val liveVoiceCoordinator =
            LiveVoiceCoordinator(
                liveVoiceSessionController =
                    com.browntowndev.enclave.application.usecase.chat.LiveVoiceSessionController(
                        FakeLiveVoiceSessionUseCase(),
                    ),
                persistVoiceTurnUseCase = FakePersistVoiceTurnUseCase(),
                captureRealtimeAudioUseCase = CaptureRealtimeAudioUseCase(FakeRealtimeAudioCapturePort()),
                streamingAudioPlaybackUseCase = StreamingAudioPlaybackUseCase(FakeStreamingAudioPlayerPort()),
                errorHandler = errorHandler,
                loggingPort = loggingPort,
                executeToolCallUseCase = ExecuteToolCallUseCase(FakeToolExecutor()),
                voiceChatAudioRouteUseCase = VoiceChatAudioRouteUseCase(FakeVoiceChatAudioRoutePort()),
                registerAllowedExtractUrlsUseCase =
                    com.browntowndev.enclave.application.usecase.inference.RegisterAllowedExtractUrlsUseCase(
                        DenyAllowedExtractUrlStorePort,
                    ),
                requestOutboundToolConfirmationUseCase =
                    com.browntowndev.enclave.application.usecase.inference.RequestOutboundToolConfirmationUseCase(
                        outboundToolConfirmationPort,
                    ),
                parseWebSearchResultUseCase = ParseWebSearchResultUseCase(),
                activeChatIdOwner = inferenceOrchestrator,
            )

        return Harness(
            inferenceOrchestrator = inferenceOrchestrator,
            chatInputCoordinator = chatInputCoordinator,
            viewModel =
                ChatViewModel(
                    coreDeps =
                        ChatCoreDeps(
                            chatUseCases = chatUseCases,
                            chatSessionInteractor =
                                com.browntowndev.enclave.application.usecase.chat.ChatSessionInteractor(
                                    chatUseCases = chatUseCases,
                                    settingsUseCases = settingsUseCases,
                                    observeActiveChatTurnSnapshot =
                                        com.browntowndev.enclave.application.usecase.chat.ObserveActiveChatTurnSnapshotUseCase(
                                            activeChatTurnSnapshotPort,
                                        ),
                                    clearActiveChatTurnSnapshot =
                                        com.browntowndev.enclave.application.usecase.chat.ClearActiveChatTurnSnapshotUseCase(
                                            activeChatTurnSnapshotPort,
                                        ),
                                    getModelDisplayNameUseCase = modelDisplayNamesUseCase,
                                ),
                            clearActiveChatTurnSnapshot =
                                com.browntowndev.enclave.application.usecase.chat.ClearActiveChatTurnSnapshotUseCase(
                                    activeChatTurnSnapshotPort,
                                ),
                            markWebSearchSourcesExtracted =
                                com.browntowndev.enclave.application.usecase.chat.MarkWebSearchSourcesExtractedUseCase(
                                    activeChatTurnSnapshotPort,
                                ),
                            getSelectedChatMode =
                                com.browntowndev.enclave.application.usecase.chat.GetSelectedChatModeUseCase(
                                    uiSelectionRepository,
                                ),
                            setSelectedChatMode =
                                com.browntowndev.enclave.application.usecase.chat.SetSelectedChatModeUseCase(
                                    uiSelectionRepository,
                                ),
                        ),
                    inputDeps =
                        ChatInputDeps(
                            inferenceOrchestrator = inferenceOrchestrator,
                            chatInputCoordinator = chatInputCoordinator,
                            speechInputCoordinator = speechInputCoordinator,
                            ttsController = ttsController,
                            toolExecutionBannerCoordinator = toolExecutionBannerCoordinator,
                            observeChatStudioMedia =
                                com.browntowndev.enclave.application.usecase.studio.ObserveChatStudioMediaUseCase(
                                    studioRepository,
                                ),
                        ),
                    sessionDeps =
                        ChatSessionDeps(
                            cacSessionCoordinator = cacSessionCoordinator,
                            providerAuthCoordinator = providerAuthCoordinator,
                            artifactExportCoordinator = artifactExportCoordinator,
                            chatShareCoordinator = chatShareCoordinator,
                            chatTelemetryCoordinator = chatTelemetryCoordinator,
                        ),
                    uiDeps =
                        ChatUiDeps(
                            chatUiStateReducer = chatUiStateReducer,
                            chatMessageUiMapper = chatMessageUiMapper,
                            photoAttachmentPolicyResolver = photoAttachmentPolicyResolver,
                            liveVoiceCoordinator = liveVoiceCoordinator,
                            localModelAssetUiMapper = LocalModelAssetUiMapper(),
                            apiModelAssetUiMapper = ApiModelAssetUiMapper(),
                        ),
                    toolDeps =
                        ChatToolDeps(
                            errorHandler = errorHandler,
                            loggingPort = loggingPort,
                            inferenceLockManager = inferenceLockManager,
                            observeOutboundToolConfirmation =
                                ObserveOutboundToolConfirmationUseCase(outboundToolConfirmationPort),
                            resolveOutboundToolConfirmation =
                                ResolveOutboundToolConfirmationUseCase(outboundToolConfirmationPort),
                            optionalPackCoordinator =
                                InFeatureOptionalPackCoordinator(
                                    optionalPackUseCases = optionalPackUseCases,
                                    errorHandler = errorHandler,
                                    operationOutcomeEmitter =
                                        fakeOperationOutcomeEmitter(
                                            telemetryPort = FakeTelemetryEventPort(),
                                            clock = SystemClock(),
                                            loggingPort = loggingPort,
                                        ),
                                ),
                            setDefaultModel = setDefaultModelUseCase,
                        ),
                    savedStateHandle = savedStateHandle,
                ),
        )
    }
}

/**
 * Keeps [ChatViewModel.uiState] subscribed for the duration of a test
 * (ENC-892: `uiState` is shared with `WhileSubscribed(5_000)`, so it only
 * computes while collected).
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
fun TestScope.collectChatUiState(viewModel: ChatViewModel) {
    backgroundScope.launch { viewModel.uiState.collect() }
    runCurrent()
}
