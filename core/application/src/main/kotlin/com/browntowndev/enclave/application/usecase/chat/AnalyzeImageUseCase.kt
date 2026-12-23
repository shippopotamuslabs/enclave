package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.SystemPromptTemplates
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.InferenceFactoryPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Provider

/**
 * Uses [Provider] to break a Dagger/Hilt constructor-injection cycle:
 *
 * InferenceFactoryImpl → RustLoopInferenceService → ToolExecutorPort → CompositeToolExecutor
 *   → ImageInspectToolExecutor → AnalyzeImageUseCase → InferenceFactoryPort
 *   → InferenceFactoryImpl (cycle).
 *
 * The factory is only needed at invoke-time, not at construction-time,
 * so [Provider] yields the correct semantics: lazy resolution after the
 * full singleton graph is initialized.
 */
class AnalyzeImageUseCase
    @Inject
    constructor(
        private val inferenceFactoryProvider: Provider<InferenceFactoryPort>,
        private val ioDispatcher: CoroutineDispatcher,
    ) {
        companion object {
            @Suppress("MaxLineLength")
            private const val DEFAULT_PROMPT =
                "Describe this image in detail. Focus on directly observable content, " +
                    "any visible text, and details that matter for answering the user's request."
        }

        suspend operator fun invoke(
            imageUris: List<String>,
            prompt: String,
        ): Result<String> =
            withContext(ioDispatcher) {
                val effectivePrompt = buildPrompt(prompt)
                suspendRunCatching {
                    inferenceFactoryProvider.get().withInferenceService(ModelType.VISION) { service ->
                    service.setHistory(emptyList())

                    val description = StringBuilder()
                    var failure: Throwable? = null
                    service
                        .sendPrompt(
                            prompt = effectivePrompt,
                            options =
                                GenerationOptions(
                                    reasoningBudget = 0,
                                    modelType = ModelType.VISION,
                                    systemPrompt = SystemPromptTemplates.VISION,
                                    imageUris = imageUris,
                                ),
                            closeConversation = true,
                        ).collect { event ->
                            failure =
                                applyEvent(
                                    event = event,
                                    description = description,
                                    failure = failure,
                                )
                        }

                    resultOrFailure(
                        description = description,
                        failure = failure,
                    )
                    }
                }.fold(
                    onSuccess = { it },
                    onFailure = { Result.failure(it) },
                )
            }

        /**
         * Folds one vision event into the accumulated [description] and first [failure]:
         * partial text is appended, safety/error events record the failure only once,
         * and all other events are ignored (vision turns are single-shot, so retry
         * buffer resets and lifecycle noise are not surfaced).
         */
        private fun applyEvent(
            event: InferenceEvent,
            description: StringBuilder,
            failure: Throwable?,
        ): Throwable? =
            when (event) {
                is InferenceEvent.PartialResponse -> {
                    description.append(event.chunk)
                    failure
                }

                is InferenceEvent.SafetyBlocked ->
                    failure ?: IllegalStateException("Vision analysis blocked: ${event.reason}")

                is InferenceEvent.Error -> failure ?: event.cause
                else -> failure
            }

        /**
         * Maps the collected description/failure to the turn result: cancellation
         * propagates, a recorded failure wins, and blank output is an empty-description error.
         */
        private fun resultOrFailure(
            description: StringBuilder,
            failure: Throwable?,
        ): Result<String> {
            if (failure is CancellationException) {
                throw failure
            }
            if (failure != null) {
                return Result.failure(failure)
            }
            val result = description.toString().trim()
            return if (result.isBlank()) {
                Result.failure(IllegalStateException("Vision model returned an empty description"))
            } else {
                Result.success(result)
            }
        }

        private fun buildPrompt(prompt: String): String {
            val trimmedPrompt = prompt.trim()
            return if (trimmedPrompt.isBlank()) {
                DEFAULT_PROMPT
            } else {
                "$DEFAULT_PROMPT\n\nUser request: $trimmedPrompt"
            }
        }
    }
