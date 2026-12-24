package com.browntowndev.enclave.feature.moa.service

import android.content.Context
import android.content.Intent
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.ModelType
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Handles starting and stopping the InferenceService with proper intents.
 * Used by PipelineExecutorPort to control the foreground service.
 */
@Singleton
open class InferenceServiceStarter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        /**
         * Creates an intent to start the inference pipeline service.
         *
         * @param chatId Unique identifier for the chat session
         * @param userMessage The user's input text
         * @param stateJson Optional serialized pipeline state for resuming
         * @return Intent ready for startForegroundService()
         */
        // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        fun createStartIntent(
            chatId: String,
            userMessage: String,
            stateJson: String? = null,
            userMessageId: String? = null,
            assistantMessageId: String? = null,
            seatOverrides: Map<ModelType, ChatModelOverride> =
                emptyMap(),
        ): Intent =
            Intent(context, InferenceService::class.java).apply {
                action = InferenceService.ACTION_START
                putExtra(InferenceService.EXTRA_CHAT_ID, chatId)
                putExtra(InferenceService.EXTRA_USER_MESSAGE, userMessage)
                stateJson?.let { putExtra(InferenceService.EXTRA_STATE_JSON, it) }
                userMessageId?.let { putExtra(InferenceService.EXTRA_USER_MESSAGE_ID, it) }
                assistantMessageId?.let { putExtra(InferenceService.EXTRA_ASSISTANT_MESSAGE_ID, it) }
                seatOverrides.forEach { (slot, override) ->
                    val (configId, kind) =
                        when (override) {
                            is ChatModelOverride.Local ->
                                override.configId.value to "local"
                            is ChatModelOverride.Api ->
                                override.configId.value to "api"
                            is ChatModelOverride.Provided ->
                                override.configId.value to "provided"
                        }
                    putExtra(seatExtraKey(slot), configId)
                    putExtra(seatKindExtraKey(slot), kind)
                    putExtra(seatNameExtraKey(slot), override.displayName)
                }
            }

        /**
         * Creates an intent to stop the inference service.
         *
         * @return Intent ready for startService()
         */
        fun createStopIntent(): Intent =
            Intent(context, InferenceService::class.java).apply {
                action = InferenceService.ACTION_STOP
            }

        /**
         * Starts the inference service as a foreground service.
         * Uses startForegroundService() which requires the service to call startForeground()
         * within 5 seconds.
         *
         * @param chatId Unique identifier for the chat session
         * @param userMessage The user's input text
         * @param stateJson Optional serialized pipeline state for resuming
         * @throws SecurityException if foreground service permission not granted
         */
        // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        open fun startService(
            chatId: String,
            userMessage: String,
            stateJson: String? = null,
            userMessageId: String? = null,
            assistantMessageId: String? = null,
            seatOverrides: Map<ModelType, ChatModelOverride> =
                emptyMap(),
        ) {
            val intent =
                createStartIntent(
                    chatId = chatId,
                    userMessage = userMessage,
                    stateJson = stateJson,
                    userMessageId = userMessageId,
                    assistantMessageId = assistantMessageId,
                    seatOverrides = seatOverrides,
                )
            context.startForegroundService(intent)
        }

        /**
         * Stops the inference service gracefully.
         * Sends a stop action intent to the service.
         */
        open fun stopService() {
            val intent = createStopIntent()
            try {
                context.startService(intent)
            } catch (ignored: IllegalStateException) {
                // Service already stopped while app is backgrounded.
            }
        }

        /**
         * Creates an intent to resume the inference pipeline from a saved state.
         *
         * @param chatId Unique identifier for the chat session
         * @param stateJson The serialized pipeline state to resume from
         * @return Intent ready for startForegroundService()
         */
        fun createResumeIntent(
            chatId: String,
            stateJson: String,
        ): Intent =
            Intent(context, InferenceService::class.java).apply {
                action = InferenceService.ACTION_RESUME
                putExtra(InferenceService.EXTRA_CHAT_ID, chatId)
                putExtra(InferenceService.EXTRA_STATE_JSON, stateJson)
            }

        /**
         * Starts the inference service to resume from a saved state.
         *
         * @param chatId Unique identifier for the chat session
         * @param stateJson The serialized pipeline state to resume from
         */
        fun startServiceResume(
            chatId: String,
            stateJson: String,
        ) {
            val intent = createResumeIntent(chatId, stateJson)
            context.startForegroundService(intent)
        }
    }

internal fun seatExtraKey(slot: ModelType): String =
    "seat_${slot.apiValue}"

internal fun seatKindExtraKey(slot: ModelType): String =
    "seat_kind_${slot.apiValue}"

internal fun seatNameExtraKey(slot: ModelType): String =
    "seat_name_${slot.apiValue}"

/**
 * Decodes per-seat model overrides from a start intent (ENC-623).
 *
 * Codec asymmetry, kept deliberately: the encoder in [InferenceServiceStarter.createStartIntent]
 * writes an override for any [ModelType] key it is given, while this decoder reads only the four
 * council seat slots ([ModelType.DRAFT_ONE], [ModelType.DRAFT_TWO], [ModelType.MAIN],
 * [ModelType.FINAL_SYNTHESIS]). Non-seat keys therefore never round-trip through the intent.
 *
 * Fails closed (ENC-623 R1): a present config id with a missing or unknown kind extra drops that
 * seat override (logged) instead of misrouting it to the API factory. Only the exact encoder
 * kinds `local`, `api`, and `provided` decode.
 */
internal fun decodeSeatOverrides(
    intent: Intent,
    logger: LoggingPort? = null,
): Map<ModelType, ChatModelOverride> {
    val slots =
        listOf(
            ModelType.DRAFT_ONE,
            ModelType.DRAFT_TWO,
            ModelType.MAIN,
            ModelType.FINAL_SYNTHESIS,
        )
    return slots.mapNotNull { slot ->
        val configId = intent.getStringExtra(seatExtraKey(slot)) ?: return@mapNotNull null
        val kind = intent.getStringExtra(seatKindExtraKey(slot))
        val name = intent.getStringExtra(seatNameExtraKey(slot)) ?: configId
        val override =
            when (kind) {
                "local" ->
                    ChatModelOverride.Local(
                        LocalModelConfigurationId(configId),
                        name,
                    )
                "api" ->
                    ChatModelOverride.Api(
                        ApiModelConfigurationId(configId),
                        name,
                    )
                "provided" ->
                    ChatModelOverride.Provided(
                        ProvidedModelConfigurationId(configId),
                        name,
                    )
                else -> {
                    logger?.warning(
                        "InferenceServiceStarter",
                        "Dropping seat override for $slot: missing or unknown kind '$kind'",
                    )
                    null
                }
            }
        override?.let { slot to it }
    }.toMap()
}
