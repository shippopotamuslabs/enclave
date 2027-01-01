package com.browntowndev.enclave.feature.moa.service

import com.browntowndev.enclave.application.usecase.inference.ExecuteCouncilPipelineUseCase

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.annotation.VisibleForTesting
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.usecase.chat.TurnSession
import com.browntowndev.enclave.application.usecase.chat.TurnSessionFactory
import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.application.usecase.inference.CouncilPipelineStepSupport
import com.browntowndev.enclave.application.usecase.inference.InferenceEventBus
import com.browntowndev.enclave.application.usecase.inference.RestorePipelineStateUseCase
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineState
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Custom foreground Service for executing the Council ChatModeUi pipeline.
 * Uses `specialUse` foreground service type which has no quota limits
 * (unlike dataSync which has a 6-hour limit in any 24-hour period on Android 15+).
 *
 * This service:
 * 1. Runs as a foreground service for the entire pipeline (persistent notification)
 * 2. Executes all 4 steps: DRAFT_ONE -> DRAFT_TWO -> SYNTHESIS -> FINAL
 * 3. Emits progress via [InferenceEventBus] for real-time UI updates
 * 4. Handles cancellation via notification action
 */
// ENC-1437 (TooManyFunctions, kept): Android Service lifecycle surface (onStartCommand/onDestroy/foreground handling) is the OS entry point; extraction would scatter one service lifecycle.
@Suppress("TooManyFunctions")
@AndroidEntryPoint
class InferenceService : Service() {
    companion object {
        const val TAG = "InferenceService"
        const val ACTION_START = "com.browntowndev.enclave.inference.ACTION_START"
        const val ACTION_RESUME = "com.browntowndev.enclave.inference.ACTION_RESUME"
        const val ACTION_STOP = "com.browntowndev.enclave.inference.ACTION_STOP"
        const val EXTRA_CHAT_ID = "chat_id"
        const val EXTRA_USER_MESSAGE = "user_message"
        const val EXTRA_STATE_JSON = "state_json"
        const val EXTRA_USER_MESSAGE_ID = "user_message_id"
        const val EXTRA_ASSISTANT_MESSAGE_ID = "assistant_message_id"

        private const val THERMAL_HEADROOM_FORECAST_SECONDS = 30
        private const val THERMAL_HEADROOM_SAFE_DEFAULT = 1.0f
        private const val THERMAL_SHUTDOWN_HEADROOM_THRESHOLD = 0.95f
        private const val THERMAL_CHECK_INTERVAL_MS = 1_000L
    }

    /** Turn message ids (ENC-1437 grouping): the user/assistant pair a pipeline job settles. */
    private data class PipelineTurnMessageIds(
        val userMessageId: String?,
        val assistantMessageId: String?,
    )

    private val notificationManager: android.app.NotificationManager
        get() = getSystemService(android.app.NotificationManager::class.java)

    @Inject
    lateinit var executeCouncilPipelineUseCase: ExecuteCouncilPipelineUseCase

    @Inject
    lateinit var inferenceEventBus: InferenceEventBus

    @Inject
    lateinit var turnSessionFactory: TurnSessionFactory

    @Inject
    lateinit var turnSessionRegistry: TurnSessionRegistry

    @Inject
    lateinit var restorePipelineStateUseCase: RestorePipelineStateUseCase

    @VisibleForTesting
    // ENC-780: sanctioned per the rule's contract record - Android Service owns its scope for the service lifetime.
    internal var serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @Volatile
    private var currentJob: Job? = null

    @Volatile
    private var currentChatId: String? = null

    @Volatile
    private var isRunning = false

    private var lastThermalCheckMs = 0L

    override fun onCreate() {
        super.onCreate()
        CouncilPipelineNotifications.createNotificationChannels(notificationManager)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        when (intent?.action) {
            ACTION_START -> handleStartCommand(intent, startId)
            ACTION_RESUME -> handleResumeCommand(intent, startId)
            ACTION_STOP -> handleStopCommand(startId)
        }
        return START_NOT_STICKY
    }

    private fun handleStartCommand(
        intent: Intent,
        serviceStartId: Int,
    ) {
        val chatId = intent.getStringExtra(EXTRA_CHAT_ID)
        val userMessage = intent.getStringExtra(EXTRA_USER_MESSAGE)
        val stateJson = intent.getStringExtra(EXTRA_STATE_JSON)

        if (chatId == null || userMessage == null) {
            DebugLog.w(TAG, "Missing required extras: chatId or userMessage")
            stopSelf(serviceStartId)
            return
        }

        val state =
            try {
                stateJson?.let { restorePipelineStateUseCase(it) }
                    ?: PipelineState.createInitial(chatId, userMessage, nowMs = System.currentTimeMillis())
            } catch (e: Exception) {
                DebugLog.e(TAG, "Failed to parse state: ${e.message}")
                PipelineState.createInitial(chatId, userMessage, nowMs = System.currentTimeMillis())
            }

        val seatOverrides = decodeSeatOverrides(intent)
        launchPipelineJob(
            chatId = chatId,
            serviceStartId = serviceStartId,
            initialStep = state.currentStep,
            turnIds =
                PipelineTurnMessageIds(
                    userMessageId = intent.getStringExtra(EXTRA_USER_MESSAGE_ID),
                    assistantMessageId = intent.getStringExtra(EXTRA_ASSISTANT_MESSAGE_ID),
                ),
        ) { session ->
            executePipeline(chatId, state, session, seatOverrides)
        }
    }

    private fun handleStopCommand(serviceStartId: Int) {
        DebugLog.i(TAG, "Stop command received")
        currentJob?.cancel()
        if (currentJob?.isActive != true) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(serviceStartId)
        }
    }

    private fun handleResumeCommand(
        intent: Intent,
        serviceStartId: Int,
    ) {
        val chatId = intent.getStringExtra(EXTRA_CHAT_ID)
        val stateJson = intent.getStringExtra(EXTRA_STATE_JSON)

        if (chatId == null || stateJson == null) {
            DebugLog.w(TAG, "Missing required extras: chatId or stateJson for resume")
            stopSelf(serviceStartId)
            return
        }

        val savedState =
            try {
                restorePipelineStateUseCase(stateJson)
            } catch (e: Exception) {
                DebugLog.e(TAG, "Failed to parse saved state: ${e.message}")
                stopSelf(serviceStartId)
                return
            }

        launchPipelineJob(
            chatId = chatId,
            serviceStartId = serviceStartId,
            initialStep = savedState.currentStep,
            turnIds =
                PipelineTurnMessageIds(
                    userMessageId = intent.getStringExtra(EXTRA_USER_MESSAGE_ID),
                    assistantMessageId = intent.getStringExtra(EXTRA_ASSISTANT_MESSAGE_ID),
                ),
        ) { session ->
            executePipeline(chatId, savedState, session)
        }
    }

    private fun launchPipelineJob(
        chatId: String,
        serviceStartId: Int,
        initialStep: PipelineStep,
        turnIds: PipelineTurnMessageIds,
        block: suspend (TurnSession?) -> Unit,
    ) {
        currentJob?.cancel()
        startPipelineForeground(initialStep, hasMoreSteps = initialStep.next() != null)
        isRunning = true
        currentChatId = chatId

        val turnSession = startPipelineSession(chatId, turnIds.userMessageId, turnIds.assistantMessageId, initialStep)

        val pipelineJob =
            serviceScope.launch {
                try {
                    // TurnSession.execute is the sole terminal owner: a
                    // driver failure settles Failed (classified), and
                    // cancellation settles Cancelled with persist inside
                    // the execute settle, so no cleanup flush runs here.
                    if (turnSession != null) {
                        turnSessionRegistry.runRegistered(turnSession) { block(turnSession) }
                    } else {
                        block(null)
                    }
                } catch (e: CancellationException) {
                    handlePipelineCancellation(chatId)
                    throw e
                } catch (e: Exception) {
                    handlePipelineFailure(chatId, e)
                } finally {
                    if (currentJob === this@launch) {
                        currentJob = null
                        inferenceEventBus.clearPipelineRequest(chatId)
                        isRunning = false
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf(serviceStartId)
                    }
                }
            }
        currentJob = pipelineJob
    }

    private fun startPipelineSession(
        chatId: String,
        userMessageId: String?,
        assistantMessageId: String?,
        initialStep: PipelineStep,
    ): TurnSession? =
        if (!userMessageId.isNullOrBlank() && !assistantMessageId.isNullOrBlank()) {
            turnSessionFactory.start(
                mode = Mode.COUNCIL,
                key = ActiveChatTurnKey(ChatId(chatId), MessageId(assistantMessageId)),
                userMessageId = MessageId(userMessageId),
                primaryModelType = CouncilPipelineStepSupport.getModelTypeForStep(initialStep),
            )
        } else {
            null
        }

    private fun handlePipelineCancellation(chatId: String) {
        // The execute settle already persisted the Cancelled terminal;
        // nothing remains to flush for this chat.
        DebugLog.i(TAG, "Pipeline cancelled for chat: $chatId")
    }

    private suspend fun handlePipelineFailure(
        chatId: String,
        e: Exception,
    ) {
        DebugLog.e(TAG, "Pipeline error for chat $chatId: ${e.message}", e)
        // The execute settle already persisted the Failed terminal for
        // every active message; the bus copy only feeds pipeline UI.
        val failedState =
            MessageGenerationState.Failed(
                e,
                ModelType.MAIN,
            )
        inferenceEventBus.emitPipelineState(chatId, failedState)
    }

    override fun onDestroy() {
        currentJob?.cancel()
        currentChatId?.let { inferenceEventBus.clearPipelineRequest(it) }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startPipelineForeground(
        currentStep: PipelineStep,
        hasMoreSteps: Boolean,
    ) {
        val cancelIntent = createCancelPendingIntent()
        val notification =
            createProgressNotification(
                currentStep = currentStep,
                hasMoreSteps = hasMoreSteps,
                cancelPendingIntent = cancelIntent,
            )

        startForeground(
            CouncilPipelineNotifications.NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
    }

    private suspend fun executePipeline(
        chatId: String,
        initialState: PipelineState,
        turnSession: TurnSession?,
        seatOverrides: Map<ModelType, com.browntowndev.enclave.domain.model.chat.ChatModelOverride> = emptyMap(),
    ) {
        val powerManager = getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
        val finalState =
            executeCouncilPipelineUseCase(
                chatId = chatId,
                initialState = initialState,
                turnSession = turnSession,
                onStepProgress = { step, hasMoreSteps ->
                    updateProgressNotification(step, hasMoreSteps)
                },
                onThermalCheck = {
                    powerManager?.let { enforceThermalHeadroomOrAbort(it) }
                },
                seatOverrides = seatOverrides,
            )
        showCompletionNotification(chatId, finalState.durationSeconds(System.currentTimeMillis()))
    }

    private fun readThermalHeadroom(powerManager: android.os.PowerManager): Float =
        try {
            powerManager.getThermalHeadroom(THERMAL_HEADROOM_FORECAST_SECONDS)
        } catch (e: Exception) {
            DebugLog.e(TAG, "getThermalHeadroom failed; assuming safe headroom", e)
            THERMAL_HEADROOM_SAFE_DEFAULT
        }

    private fun enforceThermalHeadroomOrAbort(powerManager: android.os.PowerManager) {
        val now = System.currentTimeMillis()
        if (now - lastThermalCheckMs < THERMAL_CHECK_INTERVAL_MS) {
            return
        }
        lastThermalCheckMs = now
        val headroom = readThermalHeadroom(powerManager)
        if (headroom.isNaN()) {
            return
        }
        if (headroom >= THERMAL_SHUTDOWN_HEADROOM_THRESHOLD) {
            throw IllegalStateException("response was killed by Android due to thermal shutdown")
        }
    }

    @VisibleForTesting
    internal fun createCancelPendingIntent(): PendingIntent = CouncilPipelineNotifications.createCancelPendingIntent(this)

    @VisibleForTesting
    internal fun createProgressNotification(
        currentStep: PipelineStep,
        hasMoreSteps: Boolean,
        cancelPendingIntent: PendingIntent,
    ): Notification =
        CouncilPipelineNotifications.createProgressNotification(
            service = this,
            chatId = currentChatId.orEmpty(),
            currentStep = currentStep,
            hasMoreSteps = hasMoreSteps,
            cancelPendingIntent = cancelPendingIntent,
        )

    private fun updateProgressNotification(
        currentStep: PipelineStep,
        hasMoreSteps: Boolean,
    ) {
        val cancelIntent = createCancelPendingIntent()
        val notification =
            createProgressNotification(
                currentStep = currentStep,
                hasMoreSteps = hasMoreSteps,
                cancelPendingIntent = cancelIntent,
            )
        notificationManager.notify(CouncilPipelineNotifications.NOTIFICATION_ID, notification)
    }

    private fun showCompletionNotification(
        chatId: String,
        thinkingDurationSeconds: Int,
    ) {
        CouncilPipelineNotifications.showCompletionNotification(
            service = this,
            notificationManager = notificationManager,
            chatId = chatId,
            thinkingDurationSeconds = thinkingDurationSeconds,
        )
    }

}
