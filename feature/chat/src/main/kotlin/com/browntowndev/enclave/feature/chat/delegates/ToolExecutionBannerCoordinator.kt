package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.usecase.inference.ActiveChatTurnSnapshotUseCase
import com.browntowndev.enclave.application.usecase.inference.ObserveToolExecutionEventsUseCase
import com.browntowndev.enclave.application.usecase.inference.ParseAppendBlocksArtifactIdUseCase
import com.browntowndev.enclave.application.usecase.inference.ParseWebSearchResultUseCase
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Presentation controller (ENC-525 classification): derives the active-tool-call banner from tool-execution/snapshot event streams; no repository access. */
class ToolExecutionBannerCoordinator
    @Inject
    constructor(
        private val observeToolExecutionEventsUseCase: ObserveToolExecutionEventsUseCase,
        private val loggingPort: LoggingPort,
        private val activeChatTurnSnapshotUseCase: ActiveChatTurnSnapshotUseCase,
        private val parseWebSearchResultUseCase: ParseWebSearchResultUseCase,
        private val parseAppendBlocksArtifactIdUseCase: ParseAppendBlocksArtifactIdUseCase,
        private val clock: Clock,
    ) {
        private val delegate =
            ToolExecutionBannerDelegate(
                observeToolExecutionEventsUseCase = observeToolExecutionEventsUseCase,
                loggingPort = loggingPort,
                activeChatTurnSnapshotUseCase = activeChatTurnSnapshotUseCase,
                parseWebSearchResultUseCase = parseWebSearchResultUseCase,
                parseAppendBlocksArtifactIdUseCase = parseAppendBlocksArtifactIdUseCase,
                clock = clock,
            )

        val activeToolCallBanner: StateFlow<ToolCallBannerUi?> = delegate.activeToolCallBanner

        fun start(
            scope: CoroutineScope,
            currentChatId: () -> ChatId?,
            initialChatId: ChatId?,
            activeTurnKey: () -> ActiveChatTurnKey?,
            onExtractingUrl: (String) -> Unit,
        ) {
            delegate.start(scope, currentChatId, initialChatId, activeTurnKey, onExtractingUrl)
        }

        fun clearBanner() {
            delegate.clearBanner()
        }

    }
