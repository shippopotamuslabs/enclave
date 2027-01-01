package com.browntowndev.enclave.feature.chat.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.services.chat.DirectChatInferenceExecutor
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.markActiveTraceFailure
import com.browntowndev.enclave.application.usecase.chat.CancelChatInferenceUseCase
import com.browntowndev.enclave.application.usecase.chat.ChatInferenceErrorClassifier
import com.browntowndev.enclave.application.usecase.chat.TurnSession
import com.browntowndev.enclave.application.usecase.chat.TurnSessionFactory
import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.core.notifications.ForegroundNotificationChannels
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.TurnFailureKind
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OutcomeFailureReason
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.SpanAttribute
import com.browntowndev.enclave.domain.model.telemetry.SpanKind
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan
import com.browntowndev.enclave.domain.model.telemetry.outcomeFailureReason
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.browntowndev.enclave.core.notifications.R as NotificationsR

private data class InferenceStatesArgs(
    val prompt: String,
    val userMessageId: MessageId,
    val assistantMessageId: MessageId,
    val chatId: ChatId,
    val userHasImage: Boolean,
    val modelType: ModelType,
    val modelOverride: ChatModelOverride?,
)


private data class StartInferenceArgs(
    val prompt: String,
    val userMessageId: MessageId,
    val assistantMessageId: MessageId,
    val chatId: ChatId,
    val userHasImage: Boolean,
    val modelType: ModelType,
    val modelOverride: ChatModelOverride? = null,
    val serviceStartId: Int,
)


// ENC-943 (LargeClass, 420 lines): Large cohesive implementation/facade over delegated logic.; grouping rejected: splitting would scatter one lifecycle across classes.
// ENC-1437 (TooManyFunctions, kept): Android Service lifecycle surface (onStartCommand/onBind/notifications) is the OS entry point; extracting it would scatter one service lifecycle across delegates.
@Suppress("LargeClass", "TooManyFunctions")
@AndroidEntryPoint
class ChatInferenceService : Service() {
    companion object {
        const val TAG = "ChatInferenceService"
        const val ACTION_START = "com.browntowndev.enclave.chat.ACTION_START"
        const val ACTION_STOP = "com.browntowndev.enclave.chat.ACTION_STOP"

        const val EXTRA_PROMPT = "extra_prompt"
        const val EXTRA_USER_MESSAGE_ID = "extra_user_message_id"
        const val EXTRA_ASSISTANT_MESSAGE_ID = "extra_assistant_message_id"
        const val EXTRA_CHAT_ID = "extra_chat_id"
        const val EXTRA_USER_HAS_IMAGE = "extra_user_has_image"
        const val EXTRA_MODEL_TYPE = "extra_model_type"

        private const val ONGOING_NOTIFICATION_ID = 1001
        private const val COMPLETION_NOTIFICATION_ID = 1002
        private const val CHANNEL_ID = "chat_inference_channel"
        private const val COMPLETION_CHANNEL_ID = "chat_completion_channel"
    }

    @Inject
    lateinit var directChatInferenceExecutor: DirectChatInferenceExecutor

    @Inject
    lateinit var turnSessionFactory: TurnSessionFactory

    @Inject
    lateinit var turnSessionRegistry: TurnSessionRegistry

    @Inject
    lateinit var cancelChatInferenceUseCase: CancelChatInferenceUseCase

    @Inject
    lateinit var telemetry: Telemetry


    private val job = SupervisorJob()
    // ENC-780: sanctioned per the rule's contract record - Android Service owns its scope, cancelled with the service job.
    private val serviceScope = CoroutineScope(Dispatchers.Default + job)

    @Volatile
    private var currentJob: Job? = null

    @Volatile
    private var currentChatId: ChatId? = null

    @Volatile
    private var currentAssistantMessageId: MessageId? = null

    @Volatile
    private var currentSession: TurnSession? = null

    @Volatile
    private var isStopping = false

    private var latestStartId: Int = -1

    override fun onCreate() {
        super.onCreate()
        DebugLog.i(TAG, "onCreate")
        createNotificationChannels()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        latestStartId = startId
        DebugLog.i(
            TAG,
            "onStartCommand action=${intent?.action} flags=$flags startId=$startId hasIntent=${intent != null}",
        )
        when (intent?.action) {
            ACTION_START -> {
                isStopping = false
                val prompt = intent.getStringExtra(EXTRA_PROMPT) ?: ""
                val userMessageId = MessageId(intent.getStringExtra(EXTRA_USER_MESSAGE_ID) ?: "")
                val assistantMessageId = MessageId(intent.getStringExtra(EXTRA_ASSISTANT_MESSAGE_ID) ?: "")
                val chatId = ChatId(intent.getStringExtra(EXTRA_CHAT_ID) ?: "")
                val userHasImage = intent.getBooleanExtra(EXTRA_USER_HAS_IMAGE, false)
                val modelOverride = ChatInferenceServiceIntentCodec.getModelOverride(intent)
                val modelType = decodeModelTypeExtra(intent.getStringExtra(EXTRA_MODEL_TYPE))
                DebugLog.i(
                    TAG,
                    "ACTION_START chat=${chatId.value} " +
                        "assistantMessageId=${assistantMessageId.value} " +
                        "modelType=${modelType.name} override=${modelOverride?.displayName} " +
                        "userHasImage=$userHasImage",
                )

                startInference(
                    startInferenceArgs = StartInferenceArgs(
                        prompt = prompt,
                        userMessageId = userMessageId,
                        assistantMessageId = assistantMessageId,
                        chatId = chatId,
                        userHasImage = userHasImage,
                        modelType = modelType,
                        modelOverride = modelOverride,
                        serviceStartId = startId,
                    ),
                )
            }
            ACTION_STOP -> {
                DebugLog.i(TAG, "ACTION_STOP received")
                if (!isStopping) {
                    isStopping = true
                    stopInference()

                    // If no job is active, stop immediately. Otherwise, the job's finally block will handle it.
                    if (currentJob?.isActive != true) {
                        stopForeground(ChatInferenceNotificationPolicy.FOREGROUND_STOP_MODE)
                        stopSelf(latestStartId)
                    }
                } else {
                    DebugLog.i(TAG, "Already stopping, ignoring ACTION_STOP")
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startInference(
        startInferenceArgs: StartInferenceArgs,
    ) {
        currentJob?.cancel()
        currentChatId = startInferenceArgs.chatId
        currentAssistantMessageId = startInferenceArgs.assistantMessageId
        isStopping = false
        val effectiveModelType =
            if (startInferenceArgs.modelOverride != null) ModelType.DEFAULT else startInferenceArgs.modelType
        DebugLog.i(
            TAG,
            "startInference chat=${startInferenceArgs.chatId.value} " +
                "assistantMessageId=${startInferenceArgs.assistantMessageId.value} " +
                "modelType=${effectiveModelType.name} override=${startInferenceArgs.modelOverride?.displayName} " +
                "userHasImage=${startInferenceArgs.userHasImage}",
        )
        startForeground(ONGOING_NOTIFICATION_ID, createOngoingNotification(startInferenceArgs.chatId))
        DebugLog.d(TAG, "foreground service started chat=${startInferenceArgs.chatId.value}")

        // ENC-1294: one agent-turn span per service run; outcome records
        // emitted inside the turn inherit trace_id/span_id correlation.
        val turnSpan =
            TraceSpan(
                kind = SpanKind.AGENT_TURN,
                attributes = listOf(SpanAttribute.Operation(OperationName("chat.turn"))),
            )
        currentJob =
            serviceScope.launch {
                telemetry.trace(turnSpan) {
                    runInferenceJob(startInferenceArgs, effectiveModelType)
                }
            }
    }

    private suspend fun kotlinx.coroutines.CoroutineScope.runInferenceJob(
        startInferenceArgs: StartInferenceArgs,
        effectiveModelType: ModelType,
    ) {
        val key = ActiveChatTurnKey(startInferenceArgs.chatId, startInferenceArgs.assistantMessageId)
        val session =
            turnSessionFactory.start(
                mode = inferenceMode(startInferenceArgs.modelOverride),
                key = key,
                userMessageId = startInferenceArgs.userMessageId,
                primaryModelType = effectiveModelType,
            )
        currentSession = session
        try {
            DebugLog.d(
                TAG,
                "service job started chat=${startInferenceArgs.chatId.value} " +
                    "assistantMessageId=${startInferenceArgs.assistantMessageId.value}",
            )
            // TurnSession.execute is the sole terminal owner: a driver failure
            // settles Failed (classified), cancellation settles Cancelled, and
            // a stream that ends with no terminal event settles
            // Failed(StreamEndedWithoutTerminal). The driver error rethrows
            // unchanged after the settle.
            turnSessionRegistry.runRegistered(session) {
                collectInferenceStates(
                    states =
                        inferenceStates(
                            inferenceStatesArgs = InferenceStatesArgs(
                                prompt = startInferenceArgs.prompt,
                                userMessageId = startInferenceArgs.userMessageId,
                                assistantMessageId = startInferenceArgs.assistantMessageId,
                                chatId = startInferenceArgs.chatId,
                                userHasImage = startInferenceArgs.userHasImage,
                                modelType = effectiveModelType,
                                modelOverride = startInferenceArgs.modelOverride,
                            ),
                        ),
                    chatId = startInferenceArgs.chatId,
                    assistantMessageId = startInferenceArgs.assistantMessageId,
                    effectiveModelType = effectiveModelType,
                    session = this,
                )
            }
            markTerminalFailureOutcome(session, startInferenceArgs.assistantMessageId)
        } catch (e: CancellationException) {
            DebugLog.i(
                TAG,
                "Inference cancelled in service chat=${startInferenceArgs.chatId.value} " +
                    "assistantMessageId=${startInferenceArgs.assistantMessageId.value}",
            )
            cancelChatInferenceUseCase()
            throw e
        } catch (e: Throwable) {
            // ENC-1294: the session already settled this failure; mirror the
            // bounded reason onto the turn span (no exception attached).
            markActiveTraceFailure(e.outcomeFailureReason())
            logServiceFailure(e, session, startInferenceArgs.assistantMessageId)
        } finally {
            if (currentJob === this) {
                currentJob = null
                currentSession = null
                stopForeground(ChatInferenceNotificationPolicy.FOREGROUND_STOP_MODE)
                stopSelf(startInferenceArgs.serviceStartId)
            }
        }
    }

    // ENC-1294: failures settled by the session without a Failed state
    // (blocked, stream ended without terminal) never threw; mark the span
    // from the terminal outcome. First mark wins, so a typed in-stream
    // reason is never overwritten.
    private suspend fun markTerminalFailureOutcome(
        session: TurnSession,
        assistantMessageId: MessageId,
    ) {
        if (failedOutcomeFor(session, assistantMessageId) != null) {
            markActiveTraceFailure(OutcomeFailureReason(OperationErrorType.UNKNOWN))
        }
    }

    /** The terminal [TurnOutcome.Failed] for [assistantMessageId], if settled. */
    private fun failedOutcomeFor(
        session: TurnSession,
        assistantMessageId: MessageId,
    ): TurnOutcome.Failed? = failedOutcomeForPhase(session.phaseFor(assistantMessageId))

    private fun failedOutcomeForPhase(phase: TurnPhase?): TurnOutcome.Failed? =
        (phase as? TurnPhase.Terminal)?.outcome as? TurnOutcome.Failed

    private fun logUnknownFailureReference(
        correlationId: String?,
        error: Throwable?,
    ) {
        DebugLog.e(TAG, "Unknown chat turn failure Reference: $correlationId", error)
    }

    private fun logServiceFailure(
        error: Throwable,
        session: TurnSession,
        assistantMessageId: MessageId,
    ) {
        // The settled session already classified this failure and persisted
        // its correlationId on the Failed outcome; log that same id so the
        // support Reference matches the stored failure. Classify fresh only
        // when the session never settled (no Failed outcome to read).
        val settledCorrelationId = failedOutcomeFor(session, assistantMessageId)?.correlationId
        if (settledCorrelationId != null) {
            logUnknownFailureReference(settledCorrelationId, error)
            return
        }
        val classified = ChatInferenceErrorClassifier.classify(error)
        if (classified.kind == ChatInferenceFailureKind.UNKNOWN && classified.correlationId != null) {
            logUnknownFailureReference(classified.correlationId, error)
        } else {
            DebugLog.e(TAG, "Inference failed in service", error)
        }
    }

    // ENC-654: every single-model slot collapses to the default mode;
    // overrides map to OTHER.
    private fun inferenceMode(modelOverride: ChatModelOverride?): Mode =
        if (modelOverride != null) Mode.OTHER else Mode.DEFAULT

    private fun inferenceStates(
        inferenceStatesArgs: InferenceStatesArgs,
    ): kotlinx.coroutines.flow.Flow<MessageGenerationState> {
        return if (inferenceStatesArgs.modelOverride != null) {
            directChatInferenceExecutor.executeWithResolvedModelOverride(
                prompt = inferenceStatesArgs.prompt,
                userMessageId = inferenceStatesArgs.userMessageId,
                assistantMessageId = inferenceStatesArgs.assistantMessageId,
                chatId = inferenceStatesArgs.chatId,
                userHasImage = inferenceStatesArgs.userHasImage,
                modelOverride = inferenceStatesArgs.modelOverride,
            )
        } else {
            directChatInferenceExecutor.execute(
                prompt = inferenceStatesArgs.prompt,
                userMessageId = inferenceStatesArgs.userMessageId,
                assistantMessageId = inferenceStatesArgs.assistantMessageId,
                chatId = inferenceStatesArgs.chatId,
                userHasImage = inferenceStatesArgs.userHasImage,
                modelType = inferenceStatesArgs.modelType,
                backgroundInferenceEnabled = false,
            )
        }
    }

    private suspend fun collectInferenceStates(
        states: kotlinx.coroutines.flow.Flow<MessageGenerationState>,
        chatId: ChatId,
        assistantMessageId: MessageId,
        effectiveModelType: ModelType,
        session: TurnSession,
    ) {
        states.collect { state ->
            val mappedState = mapInferenceState(state, effectiveModelType)
            if (mappedState is MessageGenerationState.Finished) {
                maybeShowCompletionNotification(chatId)
            }
            // ENC-1294: failed turns usually arrive as Failed states, not
            // throwables; mirror the bounded reason onto the turn span.
            if (mappedState is MessageGenerationState.Failed) {
                markActiveTraceFailure(mappedState.error.outcomeFailureReason())
            }
            session.applyGenerationState(mappedState)
            val phase = session.phaseFor(assistantMessageId)
            DebugLog.d(
                TAG,
                "applied evt=${mappedState::class.simpleName} phase=$phase",
            )
            // ENC-1474: a Failed value (not a throw) never reaches
            // logServiceFailure; log its cause here so an UNKNOWN
            // classification is never silent.
            val failedOutcome =
                failedOutcomeForPhase(phase)
                    ?.takeIf { outcome ->
                        (outcome.failureKind as? TurnFailureKind.Classified)?.kind ==
                            ChatInferenceFailureKind.UNKNOWN
                    }
            if (failedOutcome != null) {
                logUnknownFailureReference(
                    failedOutcome.correlationId,
                    (mappedState as? MessageGenerationState.Failed)?.error,
                )
            }
        }
    }

    private fun mapInferenceState(
        state: MessageGenerationState,
        effectiveModelType: ModelType,
    ): MessageGenerationState {
        val failedError = (state as? MessageGenerationState.Failed)?.error
        return if (failedError is ActiveModelConfigurationDecryptException) {
            ChatInferenceDecryptFailureMapper.toFailedState(effectiveModelType)
        } else {
            state
        }
    }


    private fun stopInference() {
        DebugLog.i(TAG, "stopInference requested")
        cancelChatInferenceUseCase()
        currentJob?.cancel()

        // Cancelling the inference job settles the TurnSession as Cancelled
        // (persist + terminal publish) inside TurnSession.execute; that
        // settle is the sole flush owner. Likewise there is no stopSelf
        // here: the job's finally block is the sole deferred stop when a
        // job was active, and the ACTION_STOP handler stops immediately
        // when no job is active.
    }

    private fun decodeModelTypeExtra(encoded: String?): ModelType {
        val name = encoded ?: return ModelType.DEFAULT
        return runCatching { ModelType.valueOf(name) }.getOrDefault(ModelType.DEFAULT)
    }

    private fun createOngoingNotification(chatId: ChatId): Notification {
        val stopIntent =
            Intent(this, ChatInferenceService::class.java).apply {
                action = ACTION_STOP
            }
        val stopPendingIntent =
            PendingIntent.getService(
                this,
                0,
                stopIntent,
                PendingIntent.FLAG_IMMUTABLE,
            )

        val deepLinkPendingIntent = ChatNotificationDeepLink.pendingIntent(this, chatId)

        return NotificationCompat
            .Builder(this, CHANNEL_ID)
            .setContentTitle("Enclave")
            .setContentText("Replying to your prompt...")
            .setSmallIcon(NotificationsR.drawable.ic_notification)
            .setOngoing(true)
            .setSilent(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPendingIntent)
            .setContentIntent(deepLinkPendingIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /**
     * Shows the completion notification only when the app is not in the foreground.
     * Uses [ProcessLifecycleOwner] to check the app's lifecycle state, which avoids
     * showing a redundant notification when the user is actively viewing the chat.
     */
    private fun maybeShowCompletionNotification(chatId: ChatId) {
        val isForeground =
            ProcessLifecycleOwner
                .get()
                .lifecycle.currentState
                .isAtLeast(Lifecycle.State.STARTED)
        if (ChatInferenceNotificationPolicy.shouldShowCompletionNotification(isForeground)) {
            showCompletionNotification(chatId)
        } else {
            DebugLog.d(TAG, "App is foregrounded; skipping completion notification")
        }
    }

    private fun showCompletionNotification(chatId: ChatId) {
        val deepLinkPendingIntent = ChatNotificationDeepLink.pendingIntent(this, chatId)

        val notification =
            NotificationCompat
                .Builder(this, COMPLETION_CHANNEL_ID)
                .setContentTitle("Enclave")
                .setContentText("Response ready — tap to view")
                .setSmallIcon(NotificationsR.drawable.ic_notification)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(deepLinkPendingIntent)
                .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(COMPLETION_NOTIFICATION_ID, notification)
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ForegroundNotificationChannels.create(
            manager,
            ForegroundNotificationChannels.Spec(
                id = CHANNEL_ID,
                name = "Chat Inference",
                importance = NotificationManager.IMPORTANCE_LOW,
                description = "Shows ongoing AI generation status",
            ),
            ForegroundNotificationChannels.Spec(
                id = COMPLETION_CHANNEL_ID,
                name = "Inference Completion",
                importance = NotificationManager.IMPORTANCE_HIGH,
                description = "Notifies when AI response is ready",
            ),
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        job.cancel()
    }
}
