package com.browntowndev.enclave.feature.chat.service

import android.app.ForegroundServiceStartNotAllowedException
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.inference.ChatInferenceExecutorPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Implementation of [ChatInferenceExecutorPort] that starts the Android
 * [ChatInferenceService] foreground service for background-safe execution.
 *
 * Successful service start returns no state stream. The service owns live
 * token publication and Room persistence. Only service-start failures emit a
 * terminal [MessageGenerationState.Failed] so the caller can persist the error.
 */
@Singleton
open class ChatInferenceServiceExecutor
    @Inject
    constructor(
        private val serviceStarter: ChatInferenceServiceStarter,
    ) : ChatInferenceExecutorPort {
        companion object {
            private const val TAG = "ChatInferenceServiceExec"
        }

        override fun execute(
            prompt: String,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
            chatId: ChatId,
            userHasImage: Boolean,
            modelType: ModelType,
            backgroundInferenceEnabled: Boolean, // Ignored — this executor IS the background path
        ): Flow<MessageGenerationState> =
            flow {
                DebugLog.i(
                    TAG,
                    "execute() requested chat=${chatId.value} " +
                        "assistantMessageId=${assistantMessageId.value} " +
                        "modelType=${modelType.name} backgroundInferenceEnabled=$backgroundInferenceEnabled",
                )
                try {
                    DebugLog.d(
                        TAG,
                        "starting ChatInferenceService chat=${chatId.value} assistantMessageId=${assistantMessageId.value}",
                    )
                    serviceStarter.startService(
                        request =
                            ChatInferenceServiceStartRequest(
                                prompt = prompt,
                                userMessageId = userMessageId,
                                assistantMessageId = assistantMessageId,
                                chatId = chatId,
                                userHasImage = userHasImage,
                            ),
                        modelType = modelType,
                    )
                    DebugLog.i(
                        TAG,
                        "service start accepted chat=${chatId.value} assistantMessageId=${assistantMessageId.value}",
                    )
                } catch (e: ForegroundServiceStartNotAllowedException) {
                    DebugLog.e(TAG, "Foreground service start was rejected for chat=${chatId.value}", e)
                    emit(MessageGenerationState.Failed(e, modelType))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    DebugLog.e(TAG, "Failed to start ChatInferenceService for chat=${chatId.value}", e)
                    emit(MessageGenerationState.Failed(e, modelType))
                } catch (e: Throwable) {
                    DebugLog.e(TAG, "Failed to start ChatInferenceService for chat=${chatId.value} due to system error", e)
                    emit(MessageGenerationState.Failed(RuntimeException(e), modelType))
                }
            }

        override fun executeWithOverride(
            prompt: String,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
            chatId: ChatId,
            userHasImage: Boolean,
            modelOverride: ChatModelOverride,
            resolvedConfiguration: ActiveModelConfiguration,
            backgroundInferenceEnabled: Boolean,
        ): Flow<MessageGenerationState> =
            flow {
                DebugLog.i(
                    TAG,
                    "executeWithOverride() requested chat=${chatId.value} " +
                        "assistantMessageId=${assistantMessageId.value} " +
                        "override=${modelOverride.displayName} " +
                        "resolvedConfig=${resolvedConfiguration.name} " +
                        "backgroundInferenceEnabled=$backgroundInferenceEnabled",
                )
                try {
                    DebugLog.d(
                        TAG,
                        "starting ChatInferenceService override chat=${chatId.value} " +
                            "assistantMessageId=${assistantMessageId.value}",
                    )
                    serviceStarter.startServiceWithOverride(
                        request =
                            ChatInferenceServiceStartRequest(
                                prompt = prompt,
                                userMessageId = userMessageId,
                                assistantMessageId = assistantMessageId,
                                chatId = chatId,
                                userHasImage = userHasImage,
                            ),
                        modelOverride = modelOverride,
                    )
                    DebugLog.i(
                        TAG,
                        "override service start accepted chat=${chatId.value} " +
                            "assistantMessageId=${assistantMessageId.value}",
                    )
                } catch (e: ForegroundServiceStartNotAllowedException) {
                    DebugLog.e(TAG, "Foreground service start was rejected for chat=${chatId.value}", e)
                    emit(MessageGenerationState.Failed(e, ModelType.DEFAULT))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    DebugLog.e(TAG, "Failed to start ChatInferenceService for chat=${chatId.value}", e)
                    emit(MessageGenerationState.Failed(e, ModelType.DEFAULT))
                } catch (e: Throwable) {
                    DebugLog.e(
                        TAG,
                        "Failed to start ChatInferenceService for chat=${chatId.value} due to system error",
                        e,
                    )
                    emit(MessageGenerationState.Failed(RuntimeException(e), ModelType.DEFAULT))
                }
            }

        override fun stop() {
            serviceStarter.stopInference()
        }
    }
