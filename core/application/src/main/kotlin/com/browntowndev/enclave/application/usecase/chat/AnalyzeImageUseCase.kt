package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.SystemPromptTemplates
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.InferenceFactoryPort
import kotlinx.coroutines.Dispatchers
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
        ): String =
            withContext(Dispatchers.IO) {
                val effectivePrompt = buildPrompt(prompt)
                inferenceFactoryProvider.get().withInferenceService(ModelType.VISION) { service ->
                    service.setHistory(emptyList())

                    val description = StringBuilder()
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
                            when (event) {
                                is InferenceEvent.EngineLoading -> Unit
                                is InferenceEvent.Processing -> Unit
                                is InferenceEvent.PartialResponse -> description.append(event.chunk)
                                is InferenceEvent.AnswerStreamBoundary -> Unit
                                is InferenceEvent.Thinking -> Unit
                                is InferenceEvent.WebSearchResults -> Unit
                                is InferenceEvent.Artifacts -> Unit
                                is InferenceEvent.Media -> Unit
                                is InferenceEvent.CompactionApplied -> Unit
                                is InferenceEvent.PreCompact -> Unit
                                is InferenceEvent.PostCompact -> Unit
                                is InferenceEvent.ToolRepaired -> Unit
                                // Vision turns are single-shot; retry buffer reset is not surfaced.
                                is InferenceEvent.ModelApiRetryScheduled -> Unit
                                is InferenceEvent.TelemetryCaptured -> Unit
                                is InferenceEvent.Finished -> {
                                }
                                is InferenceEvent.SafetyBlocked -> {
                                    throw IllegalStateException("Vision analysis blocked: ${event.reason}")
                                }
                                is InferenceEvent.Error -> {
                                    throw event.cause
                                }
                            }
                        }

                    description.toString().trim().also { result ->
                        if (result.isBlank()) {
                            throw IllegalStateException("Vision model returned an empty description")
                        }
                    }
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
