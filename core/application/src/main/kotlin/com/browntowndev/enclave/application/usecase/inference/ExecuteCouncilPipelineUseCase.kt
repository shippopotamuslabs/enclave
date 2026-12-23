package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineState
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.application.port.inference.InferenceFactoryPort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.usecase.chat.ChatGenerationProgressSession
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/** Chat/prompt/step threaded through one council pipeline step (ENC-936 grouping). */
private data class PipelineStepCall(
    val chatId: String,
    val prompt: String,
    val step: PipelineStep,
)

/** Tooling/token/thermal inputs for one council pipeline step (ENC-936 grouping). */
private class PipelineStepRuntime(
    val toolingEnabled: Boolean,
    val maxTokensOverride: Int?,
    val onThermalCheck: suspend () -> Unit,
)

/**
 * Executes a council pipeline to completion (ENC-526): builds each
 * step prompt, runs it through the inference factory, persists state
 * via pipeline-state use cases, and emits progress states. Thermal
 * and notification mechanics stay in the driving service via
 * callbacks. Returns the final pipeline state.
 */
class ExecuteCouncilPipelineUseCase
    @Inject
    constructor(
        private val inferenceFactory: InferenceFactoryPort,
        private val activeModelProvider: ActiveModelProviderPort,
        private val inferenceEventBus: InferenceEventBus,
        private val recordPipelineStateUseCase: RecordPipelineStateUseCase,
        private val clearPipelineStateUseCase: ClearPipelineStateUseCase,
    ) {
        suspend operator fun invoke(
            chatId: String,
            initialState: PipelineState,
            persistenceSession: ChatGenerationProgressSession?,
            onStepProgress: suspend (
                step: PipelineStep,
                hasMoreSteps: Boolean,
            ) -> Unit = { _, _ -> },
            onThermalCheck: suspend () -> Unit = {},
        ): PipelineState =
            runCouncilPipelineLoop(
                chatId = chatId,
                initialState = initialState,
                persistenceSession = persistenceSession,
                onStepProgress = onStepProgress,
                onThermalCheck = onThermalCheck,
            )

        private suspend fun runCouncilPipelineLoop(
            chatId: String,
            initialState: PipelineState,
            persistenceSession: ChatGenerationProgressSession?,
            onStepProgress: suspend (
                step: PipelineStep,
                hasMoreSteps: Boolean,
            ) -> Unit,
            onThermalCheck: suspend () -> Unit,
        ): PipelineState {
            var currentState = initialState
            var currentStep = currentState.currentStep

            @Suppress("LoopWithTooManyJumpStatements")
            while (true) {
                val prompt = CouncilPipelinePromptBuilder.buildPromptForStep(currentState, activeModelProvider)
                val modelType = CouncilPipelineStepSupport.getModelTypeForStep(currentStep)

                emitPipelineState(
                    chatId = chatId,
                    state = MessageGenerationState.Processing(modelType),
                    persistenceSession = persistenceSession,
                )

                val maxTokensOverride =
                    CouncilPipelinePromptBuilder.calculateMaxTokensForStep(currentStep, activeModelProvider)
                val result =
                    executePipelineStepSafely(
                        call =
                            PipelineStepCall(
                                chatId = chatId,
                                prompt = prompt,
                                step = currentStep,
                            ),
                        modelType = modelType,
                        runtime =
                            PipelineStepRuntime(
                                toolingEnabled = currentState.toolingEnabled,
                                maxTokensOverride = maxTokensOverride,
                                onThermalCheck = onThermalCheck,
                            ),
                        persistenceSession = persistenceSession,
                    ) ?: return currentState

                currentState = currentState.withStepOutput(currentStep, result)
                recordPipelineStateUseCase(chatId, currentState)

                emitStepCompleted(
                    chatId = chatId,
                    result = result,
                    currentStep = currentStep,
                    modelType = modelType,
                    persistenceSession = persistenceSession,
                )

                if (currentStep == PipelineStep.FINAL) {
                    emitPipelineState(
                        chatId = chatId,
                        state = MessageGenerationState.Finished(modelType),
                        persistenceSession = persistenceSession,
                    )
                    clearPipelineStateUseCase(chatId)
                    return currentState
                }

                currentState = currentState.withNextStep() ?: return currentState
                currentStep = currentState.currentStep
                onStepProgress(currentStep, currentStep.next() != null)
            }
        }

        private suspend fun emitStepCompleted(
            chatId: String,
            result: String,
            currentStep: PipelineStep,
            modelType: ModelType,
            persistenceSession: ChatGenerationProgressSession?,
        ) {
            emitPipelineState(
                chatId = chatId,
                state =
                    MessageGenerationState.StepCompleted(
                        stepOutput = result,
                        modelDisplayName =
                            CouncilPipelineStepSupport.getModelDisplayNameForStep(
                                currentStep,
                                activeModelProvider,
                            ),
                        modelType = modelType,
                        stepType = currentStep,
                    ),
                persistenceSession = persistenceSession,
            )
        }

        private suspend fun executePipelineStepSafely(
            call: PipelineStepCall,
            modelType: ModelType,
            runtime: PipelineStepRuntime,
            persistenceSession: ChatGenerationProgressSession?,
        ): String? =
            try {
                executeStepForPipeline(
                    call = call,
                    runtime = runtime,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The factory fails explicitly when a slot has no
                // resolvable model (ENC-790) instead of returning a
                // NoOp service: degrade through the same Failed
                // envelope as other inference failures, clear the
                // persisted pipeline state, and stop the run.
                emitPipelineState(
                    chatId = call.chatId,
                    state = MessageGenerationState.Failed(e, modelType),
                    persistenceSession = persistenceSession,
                )
                clearPipelineStateUseCase(call.chatId)
                null
            }

        private suspend fun emitPipelineState(
            chatId: String,
            state: MessageGenerationState,
            persistenceSession: ChatGenerationProgressSession?,
        ) {
            inferenceEventBus.emitPipelineState(chatId, state)
            persistenceSession?.applyState(state)
        }

        private suspend fun executeStepForPipeline(
            call: PipelineStepCall,
            runtime: PipelineStepRuntime,
        ): String {
            val output = StringBuilder()
            val modelType = CouncilPipelineStepSupport.getModelTypeForStep(call.step)

            inferenceFactory.withInferenceService(modelType) { service ->
                val config = activeModelProvider.getActiveConfiguration(modelType)

                val currentMaxTokens = config?.maxTokens ?: 1024
                val finalMaxTokens =
                    if (runtime.maxTokensOverride != null) {
                        kotlin.math.min(runtime.maxTokensOverride, currentMaxTokens)
                    } else {
                        currentMaxTokens
                    }

                val options =
                    GenerationOptions(
                        reasoningBudget = if (config?.thinkingEnabled == true) 1024 else 0,
                        modelType = modelType,
                        maxTokens = finalMaxTokens,
                        toolingEnabled = runtime.toolingEnabled,
                        activeTools =
                            if (runtime.toolingEnabled) {
                                listOf(ToolDefinition.ATTACHED_IMAGE_INSPECT)
                            } else {
                                emptyList()
                            },
                        chatId = ChatId(call.chatId),
                    )

                service.sendPrompt(call.prompt, options = options, closeConversation = true).collect { event ->
                    runtime.onThermalCheck()
                    CouncilPipelineInferenceEventMapper.handlePipelineInferenceEvent(
                        event = event,
                        chatId = call.chatId,
                        step = call.step,
                        inferenceEventBus = inferenceEventBus,
                        onPartialChunk = { chunk ->
                            output.append(chunk)
                        },
                    )
                }
            }

            return output.toString()
        }
    }
