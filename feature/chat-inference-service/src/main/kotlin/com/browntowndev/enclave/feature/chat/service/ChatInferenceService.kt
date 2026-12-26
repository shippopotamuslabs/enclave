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
import com.browntowndev.enclave.application.usecase.chat.CancelChatInferenceUseCase
import com.browntowndev.enclave.application.usecase.chat.ChatGenerationProgressPersister
import com.browntowndev.enclave.application.usecase.chat.ChatGenerationProgressSession
import com.browntowndev.enclave.application.usecase.chat.ChatInferenceErrorClassifier
import com.browntowndev.enclave.application.usecase.chat.PublishActiveChatTurnSnapshotUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.notifications.ForegroundNotificationChannels
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.error.AgentFailureException
import com.browntowndev.enclave.domain.model.inference.ModelType
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import com.browntowndev.enclave.core.ui.R as CoreUiR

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
// ENC-943 (TooManyFunctions, 22 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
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
    lateinit var chatGenerationProgressPersister: ChatGenerationProgressPersister

    @Inject
    lateinit var publishActiveChatTurnSnapshotUseCase: PublishActiveChatTurnSnapshotUseCase

    @Inject
    lateinit var cancelChatInferenceUseCase: CancelChatInferenceUseCase

    @Inject
    lateinit var loggingPort: LoggingPort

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
    private var currentSession: ChatGenerationProgressSession? = null

    @Volatile
    private var isStopping = false

    private var latestStartId: Int = -1

    override fun onCreate() {
        super.onCreate()
        loggingPort.info(TAG, "onCreate")
        createNotificationChannels()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        latestStartId = startId
        loggingPort.info(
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
                loggingPort.info(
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
                loggingPort.info(TAG, "ACTION_STOP received")
                if (!isStopping) {
                    isStopping = true
                    stopInference()

                    // If no job is active, stop immediately. Otherwise, the job's finally block will handle it.
                    if (currentJob?.isActive != true) {
                        stopForeground(ChatInferenceNotificationPolicy.FOREGROUND_STOP_MODE)
                        stopSelf(latestStartId)
                    }
                } else {
                    loggingPort.info(TAG, "Already stopping, ignoring ACTION_STOP")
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
        loggingPort.info(
            TAG,
            "startInference chat=${startInferenceArgs.chatId.value} " +
                "assistantMessageId=${startInferenceArgs.assistantMessageId.value} " +
                "modelType=${effectiveModelType.name} override=${startInferenceArgs.modelOverride?.displayName} " +
                "userHasImage=${startInferenceArgs.userHasImage}",
        )
        startForeground(ONGOING_NOTIFICATION_ID, createOngoingNotification(startInferenceArgs.chatId))
        loggingPort.debug(TAG, "foreground service started chat=${startInferenceArgs.chatId.value}")

        currentJob = serviceScope.launch { runInferenceJob(startInferenceArgs, effectiveModelType) }
    }

    private suspend fun kotlinx.coroutines.CoroutineScope.runInferenceJob(
        startInferenceArgs: StartInferenceArgs,
        effectiveModelType: ModelType,
    ) {
        val persistenceSession =
            chatGenerationProgressPersister.startSession(
                mode = inferenceMode(startInferenceArgs.modelOverride),
                chatId = startInferenceArgs.chatId,
                userMessageId = startInferenceArgs.userMessageId,
                assistantMessageId = startInferenceArgs.assistantMessageId,
            )
        currentSession = persistenceSession
        try {
            loggingPort.debug(
                TAG,
                "service job started chat=${startInferenceArgs.chatId.value} " +
                    "assistantMessageId=${startInferenceArgs.assistantMessageId.value}",
            )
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
                persistenceSession = persistenceSession,
            )
        } catch (e: CancellationException) {
            handleInferenceCancellation(startInferenceArgs.chatId, startInferenceArgs.assistantMessageId, persistenceSession)
            throw e
        } catch (e: Exception) {
            publishServiceFailure(startInferenceArgs, effectiveModelType, persistenceSession, e, systemError = false)
        } catch (e: Throwable) {
            publishServiceFailure(startInferenceArgs, effectiveModelType, persistenceSession, e, systemError = true)
        } finally {
            if (currentJob === this) {
                currentJob = null
                currentSession = null
                stopForeground(ChatInferenceNotificationPolicy.FOREGROUND_STOP_MODE)
                stopSelf(startInferenceArgs.serviceStartId)
            }
        }
    }

    private suspend fun publishServiceFailure(
        startInferenceArgs: StartInferenceArgs,
        effectiveModelType: ModelType,
        persistenceSession: ChatGenerationProgressSession,
        error: Throwable,
        systemError: Boolean,
    ) {
        val rawError = if (systemError) RuntimeException(error) else error
        val classified = ChatInferenceErrorClassifier.classify(rawError)
        val failureError =
            if (classified.kind == ChatInferenceFailureKind.UNKNOWN && classified.correlationId != null) {
                loggingPort.error(
                    TAG,
                    "Unknown chat turn failure Reference: ${classified.correlationId}",
                    error,
                )
                AgentFailureException(
                    kind = ChatInferenceFailureKind.UNKNOWN,
                    message = rawError.message ?: "Unknown failure",
                    correlationId = classified.correlationId,
                    cause = rawError,
                )
            } else {
                if (systemError) {
                    loggingPort.error(TAG, "Inference failed in service due to system error", error)
                } else {
                    loggingPort.error(TAG, "Inference failed in service", error)
                }
                rawError
            }
        val failure = MessageGenerationState.Failed(failureError, effectiveModelType)
        publishFailureState(
            chatId = startInferenceArgs.chatId,
            assistantMessageId = startInferenceArgs.assistantMessageId,
            state = failure,
            persistenceSession = persistenceSession,
            logMessage =
                if (systemError) {
                    "System-error publish failed with system error"
                } else {
                    "Failure publish failed with system error"
                },
        )
    }

    // ENC-654: every single-model slot (including legacy FAST/THINKING
    // extras) collapses to the default mode; overrides map to OTHER.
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
        persistenceSession: ChatGenerationProgressSession,
    ) {
        states.collect { state ->
            val mappedState = mapInferenceState(state, effectiveModelType)
            if (mappedState is MessageGenerationState.Finished) {
                maybeShowCompletionNotification(chatId)
            }
            publishState(
                chatId = chatId,
                assistantMessageId = assistantMessageId,
                state = mappedState,
                persistenceSession = persistenceSession,
            )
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

    private suspend fun handleInferenceCancellation(
        chatId: ChatId,
        assistantMessageId: MessageId,
        persistenceSession: ChatGenerationProgressSession,
    ) {
        loggingPort.info(
            TAG,
            "Inference cancelled in service chat=${chatId.value} assistantMessageId=${assistantMessageId.value}",
        )
        cancelChatInferenceUseCase()
        withContext(NonCancellable) {
            // Cleanup persists must never double-fault: a persist
            // Error here would mask the cancellation being handled.
            publishCleanupSuppressingError("Cleanup persist failed with system error") {
                persistenceSession.flush(markIncompleteAsCancelled = true)
            }
            publishCleanupSuppressingError("Cancelled snapshot publish failed with system error") {
                publishCancelledTerminalSnapshot(
                    chatId = chatId,
                    assistantMessageId = assistantMessageId,
                    persistenceSession = persistenceSession,
                )
            }
        }
    }

    private suspend fun publishCleanupSuppressingError(
        logMessage: String,
        block: suspend () -> Unit,
    ) {
        try {
            block()
        } catch (persistError: Error) {
            loggingPort.error(TAG, logMessage, persistError)
        }
    }

    private suspend fun publishFailureState(
        chatId: ChatId,
        assistantMessageId: MessageId,
        state: MessageGenerationState,
        persistenceSession: ChatGenerationProgressSession,
        logMessage: String,
    ) {
        try {
            publishState(
                chatId = chatId,
                assistantMessageId = assistantMessageId,
                state = state,
                persistenceSession = persistenceSession,
            )
        } catch (persistError: Error) {
            loggingPort.error(TAG, logMessage, persistError)
        }
    }

    private suspend fun publishCancelledTerminalSnapshot(
        chatId: ChatId,
        assistantMessageId: MessageId,
        persistenceSession: ChatGenerationProgressSession,
    ) {
        val snapshot = persistenceSession.accumulatedMessages()
        if (snapshot.messages.isEmpty()) return
        val key = ActiveChatTurnKey(chatId, assistantMessageId)
        publishActiveChatTurnSnapshotUseCase(key, snapshot)
        loggingPort.debug(
            TAG,
            "Published cancelled terminal snapshot chat=${chatId.value} " +
                "assistantMessageId=${assistantMessageId.value} " +
                "state=${snapshot.messages[assistantMessageId]?.messageState}",
        )
    }

    private suspend fun publishState(
        chatId: ChatId,
        assistantMessageId: MessageId,
        state: MessageGenerationState,
        persistenceSession: ChatGenerationProgressSession,
    ) {
        val snapshot = persistenceSession.applyState(state)
        val snapMessage = snapshot.messages[assistantMessageId]
        loggingPort.debug(
            TAG,
            "publishState evt=${state::class.simpleName} " +
                "snapState=${snapMessage?.messageState} " +
                "segs=${snapMessage?.transcriptSegments?.size}",
        )
        publishActiveChatTurnSnapshotUseCase(
            key = ActiveChatTurnKey(chatId, assistantMessageId),
            snapshot = snapshot,
        )
    }

    private fun stopInference() {
        loggingPort.info(TAG, "stopInference requested")
        cancelChatInferenceUseCase()
        currentJob?.cancel()

        // No duplicate flush here (ENC-221): cancelling the inference job runs
        // its CancellationException handler, which flushes the session and
        // publishes the cancelled terminal snapshot under NonCancellable on
        // the same session instance. That handler is the sole flush owner:
        // a session exists only while its owning job is live, and a finished
        // job has already persisted its terminal state and cleared the
        // session. The previous Dispatchers.IO launch duplicated that flush
        // concurrently over unsynchronized session state and escaped the
        // scope's dispatcher. Likewise there is no stopSelf here: the job's
        // finally block is the sole deferred stop when a job was active, and
        // the ACTION_STOP handler stops immediately when no job is active.
    }

    private fun decodeModelTypeExtra(encoded: String?): ModelType {
        val name = encoded ?: return ModelType.DEFAULT
        return when (name) {
            ModelType.FAST.name, ModelType.THINKING.name -> ModelType.DEFAULT
            else -> ModelType.valueOf(name)
        }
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
            .setSmallIcon(CoreUiR.drawable.ic_notification)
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
            loggingPort.debug(TAG, "App is foregrounded; skipping completion notification")
        }
    }

    private fun showCompletionNotification(chatId: ChatId) {
        val deepLinkPendingIntent = ChatNotificationDeepLink.pendingIntent(this, chatId)

        val notification =
            NotificationCompat
                .Builder(this, COMPLETION_CHANNEL_ID)
                .setContentTitle("Enclave")
                .setContentText("Response ready — tap to view")
                .setSmallIcon(CoreUiR.drawable.ic_notification)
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
