package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineState
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.application.port.inference.InferenceFactoryPort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.usecase.chat.TurnSession
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/** Chat/prompt/step threaded through one council pipeline step (ENC-936 grouping). */
private data class PipelineStepCall(
    val chatId: String,
    val prompt: String,
    val step: PipelineStep,
)

/** Inputs threading one council pipeline run (ENC-1432 grouping). */
private data class CouncilPipelineRun(
    val chatId: String,
    val initialState: PipelineState,
    val turnSession: TurnSession?,
    val onStepProgress: suspend (step: PipelineStep, hasMoreSteps: Boolean) -> Unit,
    val onThermalCheck: suspend () -> Unit,
    val seatOverrides: Map<ModelType, ChatModelOverride>,
)

/** One completed council step notice (ENC-1432 grouping). */
private data class StepCompletedNotice(
    val chatId: String,
    val result: String,
    val currentStep: PipelineStep,
    val modelType: ModelType,
    val seatOverride: ChatModelOverride?,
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
        // ENC-1432 (LongParameterList): public use-case contract: service callers pass chat, state, session, and callbacks by name
        @Suppress("LongParameterList")
        suspend operator fun invoke(
            chatId: String,
            initialState: PipelineState,
            turnSession: TurnSession?,
            onStepProgress: suspend (
                step: PipelineStep,
                hasMoreSteps: Boolean,
            ) -> Unit = { _, _ -> },
            onThermalCheck: suspend () -> Unit = {},
            seatOverrides: Map<ModelType, ChatModelOverride> = emptyMap(),
        ): PipelineState =
            runCouncilPipelineLoop(
                CouncilPipelineRun(
                    chatId = chatId,
                    initialState = initialState,
                    turnSession = turnSession,
                    onStepProgress = onStepProgress,
                    onThermalCheck = onThermalCheck,
                    seatOverrides = seatOverrides,
                ),
            )

        private suspend fun runCouncilPipelineLoop(run: CouncilPipelineRun): PipelineState {
            var currentState = run.initialState
            var currentStep = currentState.currentStep

            @Suppress("LoopWithTooManyJumpStatements")
            while (true) {
                val prompt =
                    CouncilPipelinePromptBuilder.buildPromptForStep(currentState, activeModelProvider, run.seatOverrides)
                val modelType = CouncilPipelineStepSupport.getModelTypeForStep(currentStep)

                emitPipelineState(
                    chatId = run.chatId,
                    state = MessageGenerationState.Processing(modelType),
                    turnSession = run.turnSession,
                )

                val maxTokensOverride =
                    CouncilPipelinePromptBuilder.calculateMaxTokensForStep(currentStep, activeModelProvider)
                val result =
                    executePipelineStepSafely(
                        call =
                            PipelineStepCall(
                                chatId = run.chatId,
                                prompt = prompt,
                                step = currentStep,
                            ),
                        modelType = modelType,
                        runtime =
                            PipelineStepRuntime(
                                toolingEnabled = currentState.toolingEnabled,
                                maxTokensOverride = maxTokensOverride,
                                onThermalCheck = run.onThermalCheck,
                            ),
                        turnSession = run.turnSession,
                        seatOverride = run.seatOverrides[modelType],
                    ) ?: return currentState

                currentState = currentState.withStepOutput(currentStep, result)
                recordPipelineStateUseCase(run.chatId, currentState)

                emitStepCompleted(
                    StepCompletedNotice(
                        chatId = run.chatId,
                        result = result,
                        currentStep = currentStep,
                        modelType = modelType,
                        seatOverride = run.seatOverrides[modelType],
                    ),
                    run.turnSession,
                )

                if (currentStep == PipelineStep.FINAL) {
                    emitPipelineState(
                        chatId = run.chatId,
                        state = MessageGenerationState.Finished(modelType),
                        turnSession = run.turnSession,
                    )
                    clearPipelineStateUseCase(run.chatId)
                    return currentState
                }

                currentState = currentState.withNextStep() ?: return currentState
                currentStep = currentState.currentStep
                run.onStepProgress(currentStep, currentStep.next() != null)
            }
        }

        private suspend fun emitStepCompleted(
            notice: StepCompletedNotice,
            turnSession: TurnSession?,
        ) {
            emitPipelineState(
                chatId = notice.chatId,
                state =
                    MessageGenerationState.StepCompleted(
                        stepOutput = notice.result,
                        modelDisplayName =
                            notice.seatOverride?.displayName
                                ?: CouncilPipelineStepSupport.getModelDisplayNameForStep(
                                    notice.currentStep,
                                    activeModelProvider,
                                ),
                        modelType = notice.modelType,
                        stepType = notice.currentStep,
                    ),
                turnSession = turnSession,
            )
        }

        private suspend fun executePipelineStepSafely(
            call: PipelineStepCall,
            modelType: ModelType,
            runtime: PipelineStepRuntime,
            turnSession: TurnSession?,
            seatOverride: ChatModelOverride?,
        ): String? =
            try {
                executeStepForPipeline(
                    call = call,
                    runtime = runtime,
                    turnSession = turnSession,
                    seatOverride = seatOverride,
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
                    turnSession = turnSession,
                )
                clearPipelineStateUseCase(call.chatId)
                null
            }

        private suspend fun emitPipelineState(
            chatId: String,
            state: MessageGenerationState,
            turnSession: TurnSession?,
        ) {
            inferenceEventBus.emitPipelineState(chatId, state)
            turnSession?.applyGenerationState(state)
        }

        private suspend fun executeStepForPipeline(
            call: PipelineStepCall,
            runtime: PipelineStepRuntime,
            turnSession: TurnSession?,
            seatOverride: ChatModelOverride?,
        ): String {
            val output = StringBuilder()
            val modelType = CouncilPipelineStepSupport.getModelTypeForStep(call.step)

            val runWithService: suspend (suspend (com.browntowndev.enclave.application.port.inference.LlmInferencePort) -> Unit) -> Unit =
                when (val seat = seatOverride) {
                    null -> { block -> inferenceFactory.withInferenceService(modelType, block) }
                    is ChatModelOverride.Local -> { block ->
                        inferenceFactory.withInferenceServiceForLocalConfig(seat.configId, block)
                    }
                    is ChatModelOverride.Api -> { block ->
                        inferenceFactory.withApiServiceForConfig(seat.configId, block)
                    }
                    is ChatModelOverride.Provided -> { block ->
                        inferenceFactory.withProvidedServiceForModel(seat.configId, block)
                    }
                }
            runWithService { service ->
                val config =
                    seatOverride?.let { activeModelProvider.getActiveConfigurationByOverride(it) }
                        ?: activeModelProvider.getActiveConfiguration(modelType)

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
                        onState = { state ->
                            if (state is MessageGenerationState.GeneratingText) {
                                output.append(state.textDelta)
                            }
                            turnSession?.applyGenerationState(state)
                        },
                    )
                }
            }

            return output.toString()
        }
    }
