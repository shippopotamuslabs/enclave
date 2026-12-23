package com.browntowndev.enclave.feature.chat.delegates

import androidx.annotation.VisibleForTesting
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.LiveVoiceToolset
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.media.LiveVoiceEvent
import com.browntowndev.enclave.application.port.media.RealtimeCaptureEvent
import com.browntowndev.enclave.application.port.media.StreamingAudioConfig
import com.browntowndev.enclave.application.usecase.chat.LiveVoiceSessionController
import com.browntowndev.enclave.application.usecase.chat.LiveVoiceSessionOpenResult
import com.browntowndev.enclave.application.usecase.inference.ExecuteToolCallUseCase
import com.browntowndev.enclave.application.usecase.media.CaptureRealtimeAudioUseCase
import com.browntowndev.enclave.application.usecase.media.StreamingAudioPlaybackUseCase
import com.browntowndev.enclave.application.usecase.media.VoiceChatAudioRouteUseCase
import com.browntowndev.enclave.application.usecase.chat.PersistVoiceTurnUseCase
import com.browntowndev.enclave.application.usecase.inference.AgentTurnTaintTracker
import com.browntowndev.enclave.application.usecase.inference.ParseWebSearchResultUseCase
import com.browntowndev.enclave.application.usecase.inference.RegisterAllowedExtractUrlsUseCase
import com.browntowndev.enclave.application.usecase.inference.RequestOutboundToolConfirmationUseCase
import com.browntowndev.enclave.domain.util.NativeToolResultFormatter
import com.browntowndev.enclave.domain.util.malformedReasonOrNull
import com.browntowndev.enclave.domain.util.parsedOrNull
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.feature.chat.LiveVoiceUiState
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi
import com.browntowndev.enclave.feature.chat.mapping.ToolCallBannerMapper
import com.browntowndev.enclave.domain.util.BargeInDetector
import com.browntowndev.enclave.domain.util.PcmRms
import com.browntowndev.enclave.domain.util.RealtimeAudioCaptureGain
import com.browntowndev.enclave.domain.util.formatFixed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/** Realtime voice controller (ENC-525 classification): session/persistence/capture/playback/tool access runs behind use cases (ENC-651). */
class LiveVoiceCoordinator
    @Inject
    constructor(
        internal val liveVoiceSessionController: LiveVoiceSessionController,
        private val persistVoiceTurnUseCase: PersistVoiceTurnUseCase,
        private val captureRealtimeAudioUseCase: CaptureRealtimeAudioUseCase,
        private val streamingAudioPlaybackUseCase: StreamingAudioPlaybackUseCase,
        internal val errorHandler: ViewModelErrorHandler,
        internal val loggingPort: LoggingPort,
        private val executeToolCallUseCase: ExecuteToolCallUseCase,
        private val voiceChatAudioRouteUseCase: VoiceChatAudioRouteUseCase,
        private val registerAllowedExtractUrlsUseCase: RegisterAllowedExtractUrlsUseCase,
        private val requestOutboundToolConfirmationUseCase: RequestOutboundToolConfirmationUseCase,
        private val parseWebSearchResultUseCase: ParseWebSearchResultUseCase,
        private val activeChatIdOwner: ActiveChatIdOwner,
    ) {
        internal val _state = MutableStateFlow<LiveVoiceUiState>(LiveVoiceUiState.Idle)
        val state: StateFlow<LiveVoiceUiState> = _state.asStateFlow()

        private val lifecycleMutex = Mutex()
        internal var activeScope: CoroutineScope? = null
        private var captureJob: Job? = null
        private var eventsJob: Job? = null
        internal var startJob: Job? = null
        private var endJob: Job? = null
        internal var sessionGeneration: Int = 0
        private var isTearingDown: Boolean = false

        internal var currentAsset: LiveVoiceProviderAsset? = null
        private val toolJobs = ConcurrentHashMap<String, Job>()
        internal val acceptedToolCallIds = ConcurrentHashMap.newKeySet<String>()
        private var activeToolCallBanner: ToolCallBannerUi? = null
        internal var currentAssistantMessageId: MessageId? = null
        internal val turnWebSearchSources = mutableListOf<WebSearchSource>()
        internal val taintTracker = AgentTurnTaintTracker()

        internal var chatId: ChatId? = null
        internal var userCaption: String = ""
        internal var assistantCaption: String = ""
        internal var isMuted: Boolean = false
        private var captureSampleRateHz: Int = CAPTURE_SAMPLE_RATE_OPENAI_HZ
        private var playbackConfig: StreamingAudioConfig = StreamingAudioConfig.PCM_16_24KHZ_MONO
        internal var playerInitialized: Boolean = false
        internal var playbackStarted: Boolean = false
        internal var captureAudioSessionId: Int? = null
        internal var isEchoCancellationActive: Boolean = false
        internal var userBargeInActive: Boolean = false
        internal var suppressAssistantOutput: Boolean = false
        internal val bargeInDetector = BargeInDetector()
        internal var isAssistantResponseActive: Boolean = false
        internal var turnPersisted: Boolean = false
        internal var assistantTranscriptFinalized: Boolean = false
        internal var responseCompleteAwaitingTranscript: Boolean = false
        internal var assistantResponseCancelled: Boolean = false
        private val sessionEventRouter = SessionEventRouter()

        fun start(
            scope: CoroutineScope,
            chatId: ChatId?,
        ) {
            scope.launch {
                lifecycleMutex.withLock {
                    if (endJob?.isActive == true) {
                        endJob?.join()
                    }
                    teardown(resetToIdle = false)
                    isTearingDown = false
                    sessionGeneration += 1
                    val generation = sessionGeneration
                    resetSessionState(scope, chatId)
                    startSessionOpen(scope, generation)
                }
            }
        }





        fun end(scope: CoroutineScope) {
            val finalUser = userCaption
            val finalAssistant = assistantCaption
            val generation = sessionGeneration

            endJob =
                scope.launch(
                    errorHandler.coroutineExceptionHandler("chat.livevoice.end", "Failed to end Live Voice", ""),
                ) {
                    lifecycleMutex.withLock {
                        if (generation != sessionGeneration) return@withLock
                        try {
                            persistCurrentTurnOnce(
                                userText = finalUser,
                                assistantText = finalAssistant,
                            )
                        } finally {
                            if (generation == sessionGeneration) {
                                teardown(resetToIdle = true)
                            }
                        }
                    }
                }
        }

        fun toggleMute() {
            isMuted = !isMuted
            updateActiveUiState()
        }

        fun cancel() {
            sessionGeneration += 1
            teardown(resetToIdle = true)
        }

        internal fun applyProviderConfig(asset: LiveVoiceProviderAsset) {
            captureSampleRateHz = captureRateForProvider(asset.provider)
            playbackConfig = playbackConfigForProvider(asset.provider)
        }

        internal fun subscribeToEvents(
            scope: CoroutineScope,
            generation: Int,
        ) {
            eventsJob?.cancel()
            eventsJob =
                liveVoiceSessionController
                    .events()
                    .onEach { event ->
                        if (generation != sessionGeneration) return@onEach
                        // Handle events sequentially, in arrival order. Launching a coroutine per
                        // event lets audio chunks interleave and re-enter ensurePlayerInitialized(),
                        // which releases the AudioTrack mid-playback (no audio) and races caption
                        // state. Awaiting handleEvent here serializes the session event stream.
                        sessionEventRouter.handle(event)
                    }.launchIn(scope)
        }

        private suspend fun ensurePlayerInitialized() {
            val config = liveVoicePlaybackConfig()
            if (!playerInitialized) {
                streamingAudioPlaybackUseCase.initialize(config)
                playerInitialized = true
            }
        }

        private suspend fun reinitializePlayerForCaptureSession() {
            streamingAudioPlaybackUseCase.stop()
            playerInitialized = false
            playbackStarted = false
            streamingAudioPlaybackUseCase.initialize(liveVoicePlaybackConfig())
            playerInitialized = true
        }

        private fun liveVoicePlaybackConfig(): StreamingAudioConfig =
            playbackConfig.copy(
                audioSessionId = captureAudioSessionId,
                useVoiceCommunicationRoute = captureAudioSessionId != null,
            )

        private fun startCapturePump() {
            val scope = activeScope ?: return
            captureJob?.cancel()
            captureJob =
                captureRealtimeAudioUseCase
                    .captureEvents(captureSampleRateHz)
                    .catch { error ->
                        loggingPort.error(TAG, "Live Voice capture error: ${error.message}")
                        _state.value =
                            LiveVoiceUiState.Error(
                                error.message ?: "Microphone capture failed",
                            )
                        teardown(resetToIdle = false)
                    }.onEach { event ->
                        when (event) {
                            is RealtimeCaptureEvent.SessionStarted -> {
                                captureAudioSessionId = event.info.audioSessionId
                                isEchoCancellationActive = event.info.isEchoCancellationActive
                                loggingPort.debug(
                                    TAG,
                                    "Capture session ready: aecActive=$isEchoCancellationActive " +
                                        "sessionId=${event.info.audioSessionId}",
                                )
                                reinitializePlayerForCaptureSession()
                            }
                            is RealtimeCaptureEvent.Pcm16Frame -> processCaptureFrame(event.bytes)
                        }
                    }.launchIn(
                        scope +
                            errorHandler.coroutineExceptionHandler(
                                "chat.livevoice.capture",
                                "Microphone capture failed",
                                "",
                            ),
                    )
        }

        private suspend fun processCaptureFrame(frame: ByteArray) {
            val micLevel = PcmRms.level(frame)
            latestMicLevel = micLevel

            if (_state.value is LiveVoiceUiState.AssistantSpeaking) {
                advanceAssistantAudioLevel()
            }

            maybeInterruptForBargeIn(micLevel)

            updateActiveUiState()
            if (isMuted) return

            val mayUploadMic =
                shouldUseFullDuplexCapture() || _state.value !is LiveVoiceUiState.AssistantSpeaking
            uploadFrameFor(frame, mayUploadMic)?.let { liveVoiceSessionController.sendAudio(it) }
        }




        private fun beginAssistantTurn() {
            if (turnPersisted) return
            if (currentAssistantMessageId == null) {
                currentAssistantMessageId = MessageId(UUID.randomUUID().toString())
            }
            isAssistantResponseActive = true
            assistantTranscriptFinalized = false
            responseCompleteAwaitingTranscript = false
            userBargeInActive = false
            suppressAssistantOutput = false
            bargeInDetector.resetBargeInState()
            assistantCaption = ""
            resetAssistantAudioVisualization()
        }

        internal suspend fun interruptAssistantOutput(persistPartialTurn: Boolean) {
            if (userBargeInActive && suppressAssistantOutput) return
            toolJobs.values.forEach { it.cancel() }
            toolJobs.clear()
            activeToolCallBanner = null
            if (persistPartialTurn && userCaption.isNotBlank()) {
                persistCurrentTurnOnce()
            }
            userBargeInActive = true
            suppressAssistantOutput = true
            val wasAssistantResponseActive = isAssistantResponseActive
            isAssistantResponseActive = false
            if (wasAssistantResponseActive) {
                assistantResponseCancelled = true
                liveVoiceSessionController.cancelAssistantResponse()
            }
            activateListeningAfterBargeIn()
        }

        private suspend fun finalizeAssistantTurnPersistence() {
            if (turnPersisted) return
            // Gemini Live ends turns with turnComplete and streams only transcript
            // deltas -- no transcript-final event ever arrives (ENC-637). Persist
            // the accumulated captions at completion for that provider instead of
            // awaiting a final event; the next turn would reset them unpersisted.
            // Suppressed (interrupted) output still must not persist.
            val outputSuppressed = assistantResponseCancelled || userBargeInActive || suppressAssistantOutput
            val geminiCompletesWithoutTranscriptDone =
                currentAsset?.provider == ApiProvider.GOOGLE && !outputSuppressed
            if (assistantTranscriptFinalized || geminiCompletesWithoutTranscriptDone) {
                assistantTranscriptFinalized = true
                persistCurrentTurnOnce()
                return
            }
            responseCompleteAwaitingTranscript = true
        }

        internal fun shouldUseFullDuplexCapture(): Boolean =
            isEchoCancellationActive && captureAudioSessionId != null

        internal fun isInterruptibleAssistantOutput(): Boolean =
            _state.value is LiveVoiceUiState.AssistantSpeaking || playbackStarted

        private fun activateListeningAfterBargeIn() {
            streamingAudioPlaybackUseCase.stop()
            playerInitialized = false
            playbackStarted = false
            bargeInDetector.resetBargeInState()
            _state.value =
                LiveVoiceUiState.Listening(
                    userCaption = userCaption,
                    assistantCaption = assistantCaption,
                    isMuted = isMuted,
                    micLevel = latestMicLevel,
                )
        }

        private fun transitionToListeningAfterAssistant() {
            if (_state.value !is LiveVoiceUiState.AssistantSpeaking &&
                _state.value !is LiveVoiceUiState.Listening
            ) {
                return
            }
            if (!userBargeInActive) {
                suppressAssistantOutput = false
                bargeInDetector.resetBargeInState()
            }
            _state.value =
                LiveVoiceUiState.Listening(
                    userCaption = userCaption,
                    assistantCaption = assistantCaption,
                    isMuted = isMuted,
                    micLevel = latestMicLevel,
                )
        }

        internal var latestMicLevel: Float = 0f
        private var latestAssistantAudioLevel: Float = 0f
        private val assistantAudioLevelSamples = ArrayDeque<Float>()

        private fun enqueueAssistantAudioLevelSamples(pcm16: ByteArray) {
            PcmRms.windowLevels(pcm16).forEach { assistantAudioLevelSamples.addLast(it) }
            while (assistantAudioLevelSamples.size > ASSISTANT_LEVEL_SAMPLE_QUEUE_MAX) {
                assistantAudioLevelSamples.removeFirst()
            }
        }

        private fun advanceAssistantAudioLevel() {
            val nextSample = assistantAudioLevelSamples.pollFirst()
            latestAssistantAudioLevel =
                if (nextSample != null) {
                    nextSample
                } else {
                    PcmRms.decayedLevel(latestAssistantAudioLevel)
                }
        }

        internal fun resetAssistantAudioVisualization() {
            assistantAudioLevelSamples.clear()
            latestAssistantAudioLevel = 0f
        }

        private fun updateActiveUiState() {
            val current = _state.value
            _state.value =
                when (current) {
                    is LiveVoiceUiState.Listening ->
                        current.copy(
                            userCaption = userCaption,
                            assistantCaption = assistantCaption,
                            isMuted = isMuted,
                            micLevel = latestMicLevel,
                            activeToolCallBanner = activeToolCallBanner,
                        )
                    is LiveVoiceUiState.AssistantSpeaking ->
                        current.copy(
                            userCaption = userCaption,
                            assistantCaption = assistantCaption,
                            isMuted = isMuted,
                            audioLevel = latestAssistantAudioLevel,
                            activeToolCallBanner = activeToolCallBanner,
                        )
                    else -> current
                }
        }

        private fun stopJobsAndPlayback() {
            toolJobs.values.forEach { it.cancel() }
            toolJobs.clear()
            acceptedToolCallIds.clear()
            activeToolCallBanner = null
            currentAssistantMessageId = null
            turnWebSearchSources.clear()
            voiceChatAudioRouteUseCase.deactivateSpeakerphone()
            captureJob?.cancel()
            captureJob = null
            eventsJob?.cancel()
            eventsJob = null
            startJob?.cancel()
            startJob = null
            streamingAudioPlaybackUseCase.stop()
            playerInitialized = false
            playbackStarted = false
            captureAudioSessionId = null
            isEchoCancellationActive = false
            userBargeInActive = false
            suppressAssistantOutput = false
            bargeInDetector.resetBargeInState()
            isAssistantResponseActive = false
            turnPersisted = false
            assistantTranscriptFinalized = false
            responseCompleteAwaitingTranscript = false
            assistantResponseCancelled = false
            latestMicLevel = 0f
            resetAssistantAudioVisualization()
        }

        private suspend fun persistCurrentTurnOnce(
            userText: String = userCaption,
            assistantText: String = assistantCaption,
        ) {
            if (turnPersisted) return
            if (userText.isBlank() && assistantText.isBlank()) return
            turnPersisted = true
            assistantTranscriptFinalized = false
            responseCompleteAwaitingTranscript = false
            val resolvedChatId =
                persistVoiceTurnUseCase(
                    chatId = chatId,
                    userText = userText,
                    assistantText = assistantText,
                    webSearchSources = turnWebSearchSources.toList(),
                    assistantMessageId = currentAssistantMessageId,
                )
            resolvedChatId?.let { resolved ->
                if (chatId == null) {
                    activeChatIdOwner.adoptChatId(resolved)
                }
                chatId = resolved
            }
            userCaption = ""
            assistantCaption = ""
            currentAssistantMessageId = null
            turnWebSearchSources.clear()
        }

        private fun isBenignLiveVoiceError(message: String): Boolean {
            val normalized = message.lowercase()
            return normalized.contains("no active response") ||
                normalized.contains("cancellation failed")
        }

        private fun teardown(resetToIdle: Boolean) {
            isTearingDown = true
            taintTracker.reset()
            currentAsset = null
            stopJobsAndPlayback()
            liveVoiceSessionController.closeIn(sessionTeardownScope) { error ->
                loggingPort.error(TAG, "Failed to close Live Voice session: ${error.message}")
            }
            if (resetToIdle) {
                _state.value = LiveVoiceUiState.Idle
            }
        }

        private inner class ToolCallExecutor {
            fun handleRequested(event: LiveVoiceEvent.ToolCallRequested) {
                val scope = activeScope ?: return
                if (!acceptedToolCallIds.add(event.callId)) {
                    loggingPort.debug(
                        TAG,
                        "Ignoring duplicate Live Voice tool call id=${event.callId} name=${event.name}",
                    )
                    return
                }
                if (event.name !in ALLOWED_LIVE_VOICE_TOOLS) {
                    rejectDisallowedTool(scope, event)
                    return
                }
                if (userCaption.isNotBlank()) {
                    registerAllowedExtractUrlsUseCase(chatId, userCaption)
                }
                val generation = sessionGeneration
                toolJobs[event.callId]?.cancel()
                val job =
                    scope.launch {
                        runToolCall(event, generation)
                    }
                toolJobs[event.callId] = job
            }

            private fun rejectDisallowedTool(
                scope: CoroutineScope,
                event: LiveVoiceEvent.ToolCallRequested,
            ) {
                loggingPort.warning(TAG, "Blocked disallowed Live Voice tool=${event.name}")
                val disallowedJson = NativeToolResultFormatter.toolNotAllowedResultJson(event.name)
                scope.launch {
                    suspendRunCatching {
                        liveVoiceSessionController.sendToolResult(event.callId, event.name, disallowedJson)
                    }
                }
            }

            private suspend fun runToolCall(
                event: LiveVoiceEvent.ToolCallRequested,
                generation: Int,
            ) {
                val assistantMessageId =
                    currentAssistantMessageId
                        ?: MessageId(UUID.randomUUID().toString()).also { currentAssistantMessageId = it }
                try {
                    if (!runToolCallBody(event, generation, assistantMessageId)) return
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleToolFailure(event, generation, e)
                } finally {
                    finishToolJob(event.callId)
                }
            }

            private suspend fun runToolCallBody(
                event: LiveVoiceEvent.ToolCallRequested,
                generation: Int,
                assistantMessageId: MessageId,
            ): Boolean {
                if (taintTracker.requiresOutboundConfirmation(event.name)) {
                    val approved = requestOutboundToolConfirmationUseCase(chatId, event.name)
                    if (!approved) {
                        loggingPort.warning(TAG, "Blocked tainted Live Voice outbound tool=${event.name}")
                        liveVoiceSessionController.sendToolResult(
                            event.callId,
                            event.name,
                            NativeToolResultFormatter.toolOutboundBlockedResultJson(),
                        )
                        return false
                    }
                }
                activeToolCallBanner = ToolCallBannerMapper.toStartedBanner(event.name)
                updateActiveUiState()
                val result =
                    withContext(toolExecutionDispatcher) {
                        executeToolCallUseCase.execute(
                            ToolCallRequest(
                                toolName = event.name,
                                argumentsJson = event.argumentsJson,
                                provider = currentAsset?.provider?.name ?: "UNKNOWN",
                                modelType = ModelType.LIVE_VOICE,
                                chatId = chatId,
                            ),
                        )
                    }
                if (generation != sessionGeneration) return false
                taintTracker.recordToolCompleted(event.name)
                recordWebSearchSources(assistantMessageId, result.resultJson)
                liveVoiceSessionController.sendToolResult(event.callId, event.name, result.resultJson)
                return true
            }

            private suspend fun handleToolFailure(
                event: LiveVoiceEvent.ToolCallRequested,
                generation: Int,
                error: Exception,
            ) {
                loggingPort.error(
                    TAG,
                    "Live Voice tool failed id=${event.callId} name=${event.name}: ${error.message}",
                    error,
                )
                if (generation != sessionGeneration) return
                val errorJson = NativeToolResultFormatter.toolErrorResultJson(error.message)
                suspendRunCatching {
                    liveVoiceSessionController.sendToolResult(event.callId, event.name, errorJson)
                }
            }

            private suspend fun recordWebSearchSources(
                assistantMessageId: MessageId,
                resultJson: String,
            ) {
                val webSearchOutcome =
                    parseWebSearchResultUseCase.execute(
                        messageId = assistantMessageId,
                        resultJson = resultJson,
                    )
                webSearchOutcome.parsedOrNull()?.forEach { source ->
                    if (turnWebSearchSources.none { it.url == source.url }) {
                        turnWebSearchSources.add(source)
                    }
                }
                webSearchOutcome.malformedReasonOrNull()?.let { reason ->
                    loggingPort.warning(
                        TAG,
                        "Live Voice web search result malformed reason=$reason",
                    )
                }
            }

            private suspend fun finishToolJob(callId: String) {
                toolJobs.remove(callId, currentCoroutineContext()[Job])
                if (toolJobs.isEmpty()) {
                    activeToolCallBanner = null
                    updateActiveUiState()
                }
            }
        }

        private val toolCallExecutor = ToolCallExecutor()

        private inner class SessionEventRouter {
            suspend fun handle(event: LiveVoiceEvent) {
                if (isTearingDown) return
                loggingPort.debug(TAG, "Live Voice event: ${event::class.simpleName}")
                when (event) {
                    LiveVoiceEvent.Connected -> handleConnected()
                    is LiveVoiceEvent.UserTranscriptDelta -> handleUserTranscriptDelta(event)
                    is LiveVoiceEvent.UserTranscriptDone -> handleUserTranscriptDone(event)
                    is LiveVoiceEvent.AssistantTranscriptDelta -> handleAssistantTranscriptDelta(event)
                    is LiveVoiceEvent.AssistantTranscriptDone -> handleAssistantTranscriptDone(event)
                    is LiveVoiceEvent.AssistantAudioChunk -> handleAssistantAudioChunk(event)
                    LiveVoiceEvent.SpeechStarted -> handleSpeechStarted()
                    is LiveVoiceEvent.Error -> handleError(event)
                    LiveVoiceEvent.Closed -> handleClosed()
                    LiveVoiceEvent.AssistantResponseComplete -> handleAssistantResponseComplete()
                    LiveVoiceEvent.SpeechStopped -> handleSpeechStopped()
                    is LiveVoiceEvent.ToolCallRequested ->
                        toolCallExecutor.handleRequested(event)
                }
            }

            private fun handleConnected() {
                voiceChatAudioRouteUseCase.activateSpeakerphone()
                _state.value =
                    LiveVoiceUiState.Listening(
                        userCaption = userCaption,
                        assistantCaption = assistantCaption,
                        isMuted = isMuted,
                        micLevel = 0f,
                    )
                startCapturePump()
            }

            private fun handleUserTranscriptDelta(event: LiveVoiceEvent.UserTranscriptDelta) {
                userCaption += event.text
                updateActiveUiState()
            }

            private fun handleUserTranscriptDone(event: LiveVoiceEvent.UserTranscriptDone) {
                if (turnPersisted) {
                    turnPersisted = false
                    assistantTranscriptFinalized = false
                    responseCompleteAwaitingTranscript = false
                    currentAssistantMessageId = null
                    turnWebSearchSources.clear()
                }
                userCaption = event.text
                if (event.text.isNotBlank()) {
                    registerAllowedExtractUrlsUseCase(chatId, event.text)
                }
                updateActiveUiState()
            }

            private fun handleAssistantTranscriptDelta(event: LiveVoiceEvent.AssistantTranscriptDelta) {
                if (shouldIgnoreAssistantTranscriptEvents() || turnPersisted) return
                // Begin only on the first delta of a turn: re-beginning on every
                // delta wipes the accumulated caption (ENC-637 delta-only flow).
                if (_state.value is LiveVoiceUiState.Listening && !isAssistantResponseActive) {
                    beginAssistantTurn()
                }
                assistantCaption += event.text
                updateActiveUiState()
            }

            private suspend fun handleAssistantTranscriptDone(event: LiveVoiceEvent.AssistantTranscriptDone) {
                if (shouldIgnoreAssistantTranscriptEvents() || turnPersisted) return
                assistantCaption = event.text
                assistantTranscriptFinalized = true
                if (responseCompleteAwaitingTranscript) {
                    persistCurrentTurnOnce()
                    responseCompleteAwaitingTranscript = false
                    turnPersisted = false
                    assistantTranscriptFinalized = false
                }
                updateActiveUiState()
            }

            private suspend fun handleAssistantAudioChunk(event: LiveVoiceEvent.AssistantAudioChunk) {
                if (shouldIgnoreAssistantAudioChunk()) return
                if (_state.value !is LiveVoiceUiState.AssistantSpeaking) {
                    beginAssistantTurn()
                }
                ensurePlayerInitialized()
                if (!playbackStarted) {
                    streamingAudioPlaybackUseCase.startPlayback()
                    playbackStarted = true
                }
                streamingAudioPlaybackUseCase.enqueueChunk(event.pcm16)
                enqueueAssistantAudioLevelSamples(event.pcm16)
                advanceAssistantAudioLevel()
                _state.value =
                    LiveVoiceUiState.AssistantSpeaking(
                        userCaption = userCaption,
                        assistantCaption = assistantCaption,
                        isMuted = isMuted,
                        audioLevel = latestAssistantAudioLevel,
                        activeToolCallBanner = activeToolCallBanner,
                    )
            }

            private suspend fun handleSpeechStarted() {
                if (!isInterruptibleAssistantOutput()) return
                loggingPort.debug(TAG, "Server detected user speech during assistant playback")
                interruptAssistantOutput(persistPartialTurn = false)
            }

            private fun handleError(event: LiveVoiceEvent.Error) {
                if (isBenignLiveVoiceError(event.message)) {
                    loggingPort.debug(TAG, "Ignoring benign live voice error: ${event.message}")
                    return
                }
                _state.value = LiveVoiceUiState.Error(event.message)
                teardown(resetToIdle = false)
            }

            private fun handleClosed() {
                teardown(resetToIdle = true)
            }

            private suspend fun handleAssistantResponseComplete() {
                isAssistantResponseActive = false
                val wasAlreadyPersisted = turnPersisted
                finalizeAssistantTurnPersistence()
                transitionToListeningAfterAssistant()
                if (turnPersisted) {
                    turnPersisted = false
                    assistantTranscriptFinalized = false
                }
                if (!wasAlreadyPersisted) {
                    assistantResponseCancelled = false
                }
            }

            private fun handleSpeechStopped() {
                userBargeInActive = false
                suppressAssistantOutput = false
                assistantResponseCancelled = false
                bargeInDetector.resetBargeInState()
                transitionToListeningAfterAssistant()
            }

            private fun shouldIgnoreAssistantTranscriptEvents(): Boolean =
                assistantResponseCancelled || userBargeInActive || suppressAssistantOutput

            private fun shouldIgnoreAssistantAudioChunk(): Boolean =
                isTearingDown || assistantResponseCancelled || suppressAssistantOutput || turnPersisted
        }

        internal companion object {
            @VisibleForTesting
            @JvmStatic
            var sessionTeardownScopeOverride: CoroutineScope? = null

            @VisibleForTesting
            @JvmStatic
            var toolExecutionDispatcherOverride: CoroutineDispatcher? = null

            private val toolExecutionDispatcher: CoroutineDispatcher
                get() = toolExecutionDispatcherOverride ?: Dispatchers.IO

            // ENC-780: sanctioned per the rule's contract record - fallback teardown scope only when no override is installed;
            // it owns the fire-and-forget session teardown.
            private val sessionTeardownScope: CoroutineScope
                get() =
                    sessionTeardownScopeOverride
                        ?: CoroutineScope(SupervisorJob() + Dispatchers.IO)

            internal const val TAG = "LiveVoiceCoordinator"
            private val ALLOWED_LIVE_VOICE_TOOLS: Set<String> =
                LiveVoiceToolset.tools.map { it.name }.toSet()
            private const val CAPTURE_SAMPLE_RATE_OPENAI_HZ = 24_000
            private const val CAPTURE_SAMPLE_RATE_GOOGLE_HZ = 16_000
            internal const val LISTENING_MIC_UPLOAD_GAIN = 1.75f
            internal const val ASSISTANT_MIC_UPLOAD_GAIN = 1f
            private const val ASSISTANT_LEVEL_SAMPLE_QUEUE_MAX = 96

            private fun captureRateForProvider(provider: ApiProvider): Int =
                when (provider) {
                    ApiProvider.GOOGLE -> CAPTURE_SAMPLE_RATE_GOOGLE_HZ
                    ApiProvider.OPENAI,
                    ApiProvider.XAI,
                    -> CAPTURE_SAMPLE_RATE_OPENAI_HZ
                    else -> CAPTURE_SAMPLE_RATE_OPENAI_HZ
                }

            private fun playbackConfigForProvider(provider: ApiProvider): StreamingAudioConfig =
                when (provider) {
                    ApiProvider.GOOGLE -> StreamingAudioConfig.PCM_16_16KHZ_MONO
                    ApiProvider.OPENAI,
                    ApiProvider.XAI,
                    -> StreamingAudioConfig.PCM_16_24KHZ_MONO
                    else -> StreamingAudioConfig.PCM_16_24KHZ_MONO
                }
        }
    }

private fun LiveVoiceCoordinator.resetSessionState(
    scope: CoroutineScope,
    chatId: ChatId?,
) {
    activeScope = scope
    this.chatId = chatId
    userCaption = ""
    assistantCaption = ""
    isMuted = false
    playerInitialized = false
    playbackStarted = false
    captureAudioSessionId = null
    isEchoCancellationActive = false
    userBargeInActive = false
    suppressAssistantOutput = false
    bargeInDetector.resetBargeInState()
    isAssistantResponseActive = false
    turnPersisted = false
    assistantTranscriptFinalized = false
    responseCompleteAwaitingTranscript = false
    assistantResponseCancelled = false
    acceptedToolCallIds.clear()
    currentAssistantMessageId = null
    turnWebSearchSources.clear()
    taintTracker.reset()
    latestMicLevel = 0f
    resetAssistantAudioVisualization()
    _state.value = LiveVoiceUiState.Connecting
}

private fun LiveVoiceCoordinator.startSessionOpen(
    scope: CoroutineScope,
    generation: Int,
) {
    startJob =
        scope.launch(
            errorHandler.coroutineExceptionHandler("chat.livevoice.start", "Failed to start Live Voice", ""),
        ) {
            liveVoiceSessionController.open().fold(
                onSuccess = { openResult -> onSessionOpened(scope, generation, openResult) },
                onFailure = { error -> onSessionOpenFailed(generation, error) },
            )
        }
}

private suspend fun LiveVoiceCoordinator.onSessionOpened(
    scope: CoroutineScope,
    generation: Int,
    openResult: LiveVoiceSessionOpenResult,
) {
    if (generation != sessionGeneration) {
        // Stale open: never attach, so this session can
        // never be routed to; close it here instead.
        try {
            openResult.session.close()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best-effort cleanup of a stale session; log and continue.
            loggingPort.warning(LiveVoiceCoordinator.TAG, "Failed to close stale Live Voice session", e)
        }
        return
    }
    liveVoiceSessionController.attach(openResult.session)
    currentAsset = openResult.asset
    applyProviderConfig(openResult.asset)
    subscribeToEvents(scope, generation)
}

private fun LiveVoiceCoordinator.onSessionOpenFailed(
    generation: Int,
    error: Throwable,
) {
    if (generation != sessionGeneration) return
    _state.value =
        LiveVoiceUiState.Error(
            error.message ?: "Failed to start Live Voice",
        )
}

private suspend fun LiveVoiceCoordinator.maybeInterruptForBargeIn(micLevel: Float) {
    if (!isInterruptibleAssistantOutput() || isMuted) return
    bargeInDetector.updateBaseline(micLevel)
    if (userBargeInActive || !bargeInDetector.observeHighEnergy(micLevel, shouldUseFullDuplexCapture())) {
        return
    }
    loggingPort.debug(
        LiveVoiceCoordinator.TAG,
        "Local barge-in detected at mic level ${micLevel.formatFixed(3)}",
    )
    interruptAssistantOutput(persistPartialTurn = true)
}

private fun LiveVoiceCoordinator.uploadFrameFor(
    frame: ByteArray,
    mayUploadMic: Boolean,
): ByteArray? =
    when (_state.value) {
        is LiveVoiceUiState.Listening -> listeningUploadFrame(frame, mayUploadMic)
        is LiveVoiceUiState.AssistantSpeaking ->
            if (mayUploadMic) {
                RealtimeAudioCaptureGain.amplifyPcm16Le(frame, LiveVoiceCoordinator.ASSISTANT_MIC_UPLOAD_GAIN)
            } else {
                null
            }
        else -> null
    }

private fun LiveVoiceCoordinator.listeningUploadFrame(
    frame: ByteArray,
    mayUploadMic: Boolean,
): ByteArray? {
    // Tail playback can still be draining while UI is Listening; keep counting
    // consecutive loud frames so local barge-in can stop buffered audio.
    if (!playbackStarted) {
        bargeInDetector.resetHighEnergyCount()
    }
    return if (mayUploadMic) {
        RealtimeAudioCaptureGain.amplifyPcm16Le(frame, LiveVoiceCoordinator.LISTENING_MIC_UPLOAD_GAIN)
    } else {
        null
    }
}
