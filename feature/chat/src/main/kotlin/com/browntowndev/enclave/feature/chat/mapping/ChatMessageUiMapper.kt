package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.application.usecase.chat.ModelDisplayNameResult
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ContentUi
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.toArtifactCardUiModel
import com.browntowndev.enclave.feature.chat.toFileAttachmentUi
import com.browntowndev.enclave.feature.chat.toPipelineStepUi
import com.browntowndev.enclave.feature.chat.toUiList
import javax.inject.Inject

class ChatMessageUiMapper
    @Inject
    constructor(
        private val clock: com.browntowndev.enclave.domain.util.Clock,
    ) {
        /** Test convenience: production injection always supplies the bound Clock. */
        constructor() : this(com.browntowndev.enclave.domain.util.SystemClock())
        /** UI-only sentinel until [Message.chatId] is assigned after first persist. */
        private val optimisticPendingChatId = ChatId("optimistic-pending")

        private data class CachedChatMessage(
            val sourceMessage: Message,
            val modelDisplayNames: Map<ModelType, ModelDisplayNameResult>,
            val effectivePhase: TurnPhase,
            val chatMessage: ChatMessage,
        )

        private val cache = LinkedHashMap<MessageId, CachedChatMessage>()
        private var cachedChatId: ChatId? = null

        fun onActiveChatChanged(chatId: ChatId?) {
            if (chatId == cachedChatId) return
            cachedChatId = chatId
            cache.clear()
        }

        fun map(
            message: Message,
            modelDisplayNames: Map<ModelType, ModelDisplayNameResult>,
            turnPhase: TurnPhase? = null,
        ): ChatMessage =
            mapResolved(message, modelDisplayNames, TurnPhaseIndicatorMapper.effectivePhase(turnPhase, message))

        fun mapResolved(
            message: Message,
            modelDisplayNames: Map<ModelType, ModelDisplayNameResult>,
            effectivePhase: TurnPhase,
        ): ChatMessage {
            cachedChatMessage(message, modelDisplayNames, effectivePhase)?.let { return it }

            val role =
                when (message.role) {
                    Role.USER -> MessageRole.User
                    Role.ASSISTANT -> MessageRole.Assistant
                    Role.SYSTEM -> MessageRole.Assistant
                }
            val modelDisplayName =
                when (val result = message.modelType?.let { modelType -> modelDisplayNames[modelType] }) {
                    null -> "Agent"
                    is ModelDisplayNameResult.Resolved -> result.name
                    ModelDisplayNameResult.DecryptFailed ->
                        ChatInferenceErrorCopyMapper.MODEL_SETTINGS_DECRYPT_MESSAGE
                }

            val chatMessage =
                ChatMessage(
                    id = message.id.value,
                    chatId = (message.chatId ?: cachedChatId ?: optimisticPendingChatId).value,
                    role = role,
                    content =
                        ContentUi(
                            text = message.content.text,
                            pipelineStep = resolvePipelineStepUi(message),
                            imageUris = message.content.imageUris,
                            webSearchSources = message.webSearchSources.toUiList(),
                            artifacts =
                                if (message.messageState.isTerminal) {
                                    message.content.artifacts.map { it.toArtifactCardUiModel(clock.currentTimeMillis()) }
                                } else {
                                    emptyList()
                                },
                            fileAttachments = message.content.fileAttachments.map { it.toFileAttachmentUi() },
                            generatedMediaUris = message.content.generatedMediaUris,
                            generatedMediaAssetIds = message.content.generatedMediaAssetIds,
                            generatedMediaTypes = message.content.generatedMediaTypes,
                            generatedMediaPrompts = message.content.generatedMediaPrompts,
                        ),
                    formattedTimestamp = formatTimestamp(message.createdAt),
                    indicatorState = TurnPhaseIndicatorMapper.indicatorStateForPhase(effectivePhase, message),
                    modelDisplayName = modelDisplayName,
                    webSearchSources = message.webSearchSources.toUiList(),
                    transcriptSegments = mapTranscriptSegmentsToUi(message),
                )
            cache[message.id] =
                CachedChatMessage(
                    sourceMessage = message,
                    modelDisplayNames = modelDisplayNames,
                    effectivePhase = effectivePhase,
                    chatMessage = chatMessage,
                )
            return chatMessage
        }

        private fun cachedChatMessage(
            message: Message,
            modelDisplayNames: Map<ModelType, ModelDisplayNameResult>,
            effectivePhase: TurnPhase,
        ): ChatMessage? {
            val entry = cache[message.id] ?: return null
            val hit =
                entry.sourceMessage == message &&
                    entry.modelDisplayNames === modelDisplayNames &&
                    entry.effectivePhase == effectivePhase
            return entry.chatMessage.takeIf { hit }
        }

        // Guard legacy Room/Firestore rows stamped FINAL on non-council models.
        private fun resolvePipelineStepUi(message: Message) =
            when (val step = message.content.pipelineStep) {
                PipelineStep.FINAL ->
                    if (message.modelType == ModelType.FINAL_SYNTHESIS) step.toPipelineStepUi() else null
                else -> step?.toPipelineStepUi()
            }
    }
