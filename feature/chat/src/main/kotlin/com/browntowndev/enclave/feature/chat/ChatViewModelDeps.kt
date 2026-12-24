package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.chat.ChatSessionInteractor
import com.browntowndev.enclave.application.usecase.chat.ChatUseCases
import com.browntowndev.enclave.application.usecase.chat.ClearActiveChatTurnSnapshotUseCase
import com.browntowndev.enclave.application.usecase.chat.GetSelectedChatModeUseCase
import com.browntowndev.enclave.application.usecase.chat.MarkWebSearchSourcesExtractedUseCase
import com.browntowndev.enclave.application.usecase.chat.SetSelectedChatModeUseCase
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManager
import com.browntowndev.enclave.application.usecase.inference.ObserveOutboundToolConfirmationUseCase
import com.browntowndev.enclave.application.usecase.inference.ResolveOutboundToolConfirmationUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveChatStudioMediaUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackCoordinator
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.feature.chat.delegates.ArtifactExportCoordinator
import com.browntowndev.enclave.feature.chat.delegates.CacSessionCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ChatInputCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ChatShareCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ChatTelemetryCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ChatUiStateReducer
import com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator
import com.browntowndev.enclave.feature.chat.delegates.LiveVoiceCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ProviderAuthCoordinator
import com.browntowndev.enclave.feature.chat.delegates.SpeechInputCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ToolExecutionBannerCoordinator
import com.browntowndev.enclave.feature.chat.delegates.TtsController
import com.browntowndev.enclave.feature.chat.mapping.ChatMessageUiMapper
import com.browntowndev.enclave.feature.chat.mapping.PhotoAttachmentPolicyResolver
import javax.inject.Inject

/**
 * Chat session use cases for [ChatViewModel]. Grouped so the ViewModel
 * stays under the constructor-parameter threshold (ENC-1031).
 */
class ChatCoreDeps
    @Inject
    constructor(
        val chatUseCases: ChatUseCases,
        val chatSessionInteractor: ChatSessionInteractor,
        val clearActiveChatTurnSnapshot: ClearActiveChatTurnSnapshotUseCase,
        val markWebSearchSourcesExtracted: MarkWebSearchSourcesExtractedUseCase,
        val getSelectedChatMode: GetSelectedChatModeUseCase,
        val setSelectedChatMode: SetSelectedChatModeUseCase,
    )

/** Input and inference delegates for [ChatViewModel] (ENC-1031 grouping). */
class ChatInputDeps
    @Inject
    constructor(
        val inferenceOrchestrator: InferenceOrchestrator,
        val chatInputCoordinator: ChatInputCoordinator,
        val speechInputCoordinator: SpeechInputCoordinator,
        val ttsController: TtsController,
        val toolExecutionBannerCoordinator: ToolExecutionBannerCoordinator,
        val observeChatStudioMedia: ObserveChatStudioMediaUseCase,
    )

/** Session-service delegates for [ChatViewModel] (ENC-1031 grouping). */
class ChatSessionDeps
    @Inject
    constructor(
        val cacSessionCoordinator: CacSessionCoordinator,
        val providerAuthCoordinator: ProviderAuthCoordinator,
        val artifactExportCoordinator: ArtifactExportCoordinator,
        val chatShareCoordinator: ChatShareCoordinator,
        val chatTelemetryCoordinator: ChatTelemetryCoordinator,
    )

/** UI-state and mapping delegates for [ChatViewModel] (ENC-1031 grouping). */
class ChatUiDeps
    @Inject
    constructor(
        val chatUiStateReducer: ChatUiStateReducer,
        val chatMessageUiMapper: ChatMessageUiMapper,
        val photoAttachmentPolicyResolver: PhotoAttachmentPolicyResolver,
        val liveVoiceCoordinator: LiveVoiceCoordinator,
        val localModelAssetUiMapper: LocalModelAssetUiMapper,
        val apiModelAssetUiMapper: ApiModelAssetUiMapper,
    )

/** Tool-confirmation and infrastructure dependencies for [ChatViewModel] (ENC-1031 grouping). */
// ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
@Suppress("LongParameterList")
class ChatToolDeps
    @Inject
    constructor(
        val errorHandler: ViewModelErrorHandler,
        val loggingPort: LoggingPort,
        val inferenceLockManager: InferenceLockManager,
        val observeOutboundToolConfirmation: ObserveOutboundToolConfirmationUseCase,
        val resolveOutboundToolConfirmation: ResolveOutboundToolConfirmationUseCase,
        val optionalPackCoordinator: InFeatureOptionalPackCoordinator,
        val setDefaultModel: SetDefaultModelUseCase,
    )
