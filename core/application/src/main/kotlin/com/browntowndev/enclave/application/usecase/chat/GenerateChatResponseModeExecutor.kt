package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ChatInferenceExecutorPort
import com.browntowndev.enclave.application.port.inference.PipelineExecutorPort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.services.chat.emitInferenceFailureState
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.util.concurrent.CancellationException

internal class GenerateChatResponseModeExecutor(
    private val activeModelProvider: ActiveModelProviderPort,
    private val chatInferenceExecutor: ChatInferenceExecutorPort,
    private val pipelineExecutor: PipelineExecutorPort,
) {
    // ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    internal fun executeResponseMode(
        responseMode: ChatResponseMode,
        prompt: String,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        chatId: ChatId,
        userHasImage: Boolean,
        fileAttachments: List<com.browntowndev.enclave.domain.model.chat.FileAttachment>,
        backgroundInferenceEnabled: Boolean,
    ): Flow<MessageGenerationState> =
        when (responseMode) {
            ChatResponseMode.Fast ->
                executeSingleModelMode(
                    prompt = prompt,
                    userMessageId = userMessageId,
                    assistantMessageId = assistantMessageId,
                    chatId = chatId,
                    userHasImage = userHasImage,
                    modelType = ModelType.FAST,
                    backgroundInferenceEnabled = backgroundInferenceEnabled,
                )

            ChatResponseMode.Thinking ->
                executeSingleModelMode(
                    prompt = prompt,
                    userMessageId = userMessageId,
                    assistantMessageId = assistantMessageId,
                    chatId = chatId,
                    userHasImage = userHasImage,
                    modelType = ModelType.THINKING,
                    backgroundInferenceEnabled = backgroundInferenceEnabled,
                )

            ChatResponseMode.Council ->
                executeCrewMode(
                    prompt = prompt,
                    chatId = chatId,
                    userMessageId = userMessageId,
                    assistantMessageId = assistantMessageId,
                    userHasImage = userHasImage,
                    fileAttachments = fileAttachments,
                )

            is ChatResponseMode.Other ->
                executeOverrideMode(
                    modelOverride = responseMode.modelOverride,
                    prompt = prompt,
                    userMessageId = userMessageId,
                    assistantMessageId = assistantMessageId,
                    chatId = chatId,
                    userHasImage = userHasImage,
                    backgroundInferenceEnabled = backgroundInferenceEnabled,
                )
        }

    // ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    internal fun executeOverrideMode(
        modelOverride: ChatModelOverride,
        prompt: String,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        chatId: ChatId,
        userHasImage: Boolean,
        backgroundInferenceEnabled: Boolean,
    ): Flow<MessageGenerationState> =
        flow {
            val config =
                activeModelProvider.getActiveConfigurationByOverride(modelOverride)
                    ?: run {
                        emit(
                            MessageGenerationState.Failed(
                                IllegalStateException(
                                    "Override configuration not found for ${modelOverride.displayName}",
                                ),
                                ModelType.FAST,
                            ),
                        )
                        return@flow
                    }
            emit(
                overrideTelemetryState(
                    config = config,
                    assistantMessageId = assistantMessageId,
                    chatId = chatId,
                ),
            )
            emitAll(
                chatInferenceExecutor.executeWithOverride(
                    prompt = prompt,
                    userMessageId = userMessageId,
                    assistantMessageId = assistantMessageId,
                    chatId = chatId,
                    userHasImage = userHasImage,
                    modelOverride = modelOverride,
                    resolvedConfiguration = config,
                    backgroundInferenceEnabled = backgroundInferenceEnabled,
                ),
            )
        }

    // ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    internal fun executeSingleModelMode(
        prompt: String,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        chatId: ChatId,
        userHasImage: Boolean,
        modelType: ModelType,
        backgroundInferenceEnabled: Boolean,
    ): Flow<MessageGenerationState> =
        chatInferenceExecutor.execute(
            prompt = prompt,
            userMessageId = userMessageId,
            assistantMessageId = assistantMessageId,
            chatId = chatId,
            userHasImage = userHasImage,
            modelType = modelType,
            backgroundInferenceEnabled = backgroundInferenceEnabled,
        )

    // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    internal fun executeCrewMode(
        prompt: String,
        chatId: ChatId,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        userHasImage: Boolean,
        fileAttachments: List<com.browntowndev.enclave.domain.model.chat.FileAttachment>,
    ): Flow<MessageGenerationState> =
        flow {
            try {
                if (userHasImage) {
                    emit(MessageGenerationState.Processing(ModelType.MAIN))
                }
                val apiVisionConfigured =
                    activeModelProvider
                        .getActiveConfiguration(ModelType.VISION)
                        ?.let { config -> config.isLocal == false && config.isMultimodal }
                        ?: false
                val crewPrompt =
                    prepareChatPrompt(
                        prompt = prompt,
                        hasImageContext = userHasImage,
                        imageHandling = if (userHasImage && apiVisionConfigured) ChatImageHandling.TOOL else ChatImageHandling.NONE,
                        fileAttachments = fileAttachments,
                    )

                emitAll(
                    pipelineExecutor.executePipeline(
                        chatId = chatId.value,
                        userMessage = crewPrompt,
                        userMessageId = userMessageId,
                        assistantMessageId = assistantMessageId,
                        toolingEnabled = userHasImage && apiVisionConfigured,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitInferenceFailureState(e, ModelType.MAIN)
            }
        }
}
