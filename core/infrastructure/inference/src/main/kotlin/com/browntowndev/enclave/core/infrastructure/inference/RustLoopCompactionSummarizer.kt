package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort
import com.browntowndev.enclave.application.port.inference.CompactionSummarizerPort
import com.browntowndev.enclave.application.port.inference.InferenceFactoryPort
import com.browntowndev.enclave.application.usecase.chat.RollingSummarizer
import com.browntowndev.enclave.application.usecase.inference.ResolveCompactionSummaryModelUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.inference.AgentSummaryRequest
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.UtilityOnnxRuntimeRequirements
import kotlinx.coroutines.CancellationException
import javax.inject.Provider

private const val TAG = "RustLoopInferenceService"

/**
 * Compaction-summary lanes for [RustLoopInferenceService]: the on-device
 * utility-ONNX summarizer capability check, the utility lane, the hosted
 * summary lane, and the skipped lane. Owns all lane selection.
 * Extracted verbatim from RustLoopInferenceService (ENC-795).
 */
// ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class RustLoopCompactionSummarizer(
    private val provider: String,
    private val modelType: ModelType,
    private val loggingPort: LoggingPort,
    private val compactionSummarizer: CompactionSummarizerPort,
    private val deviceMemoryProbe: DeviceMemoryProbePort,
    private val inferenceFactoryProvider: Provider<InferenceFactoryPort>,
    private val rollingSummarizer: RollingSummarizer,
    private val resolveCompactionSummaryModel: ResolveCompactionSummaryModelUseCase,
) {
    suspend fun resolveUtilitySummarizerCapability(): Boolean =
        provider == "LLAMA" &&
            compactionSummarizer.isModelInstalled() &&
            deviceMemoryProbe.hasHeadroom(
                UtilityOnnxRuntimeRequirements.requiredHeadroomBytes(chatModelLoaded = true),
            )

    suspend fun summarizeCompaction(
        messages: List<ChatMessage>,
        prompt: String,
        request: AgentSummaryRequest,
    ): String? =
        when {
            resolveUtilitySummarizerCapability() -> {
                loggingPort.debug(
                    TAG,
                    "compaction_summary lane=utility_onnx messageCount=${messages.size} " +
                        "trigger=${request.trigger.name}",
                )
                compactionSummarizer.summarize(prompt)
            }
            provider != "LLAMA" ->
                runHostedCompactionSummary(
                    messages = messages,
                    request = request,
                )
            else -> {
                loggingPort.debug(
                    TAG,
                    "compaction_summary lane=skipped provider=$provider " +
                        "messageCount=${messages.size} trigger=${request.trigger.name}",
                )
                null
            }
        }

    suspend fun runHostedCompactionSummary(
        messages: List<ChatMessage>,
        request: AgentSummaryRequest,
    ): String? {
        val summaryModelType =
            resolveCompactionSummaryModel.invoke(
                activeTurnModelType = modelType,
                messagesToSummarize = messages,
            )
        loggingPort.debug(
            TAG,
            "compaction_summary lane=hosted provider=$provider activeTurn=$modelType " +
                "selectedModel=$summaryModelType messageCount=${messages.size} " +
                "trigger=${request.trigger.name}",
        )
        return try {
            inferenceFactoryProvider.get().withInferenceService(summaryModelType) { summaryService ->
                rollingSummarizer.summarizeAgentRequest(
                    messages = messages,
                    service = summaryService,
                    instruction = request.instruction,
                    focusInstruction = request.focusInstruction,
                    historyRef = request.historyRef,
                    stateLedger = request.stateLedger,
                    trigger = request.trigger,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: InferenceModelNotConfiguredException) {
            // The summary slot may have no resolvable model (the factory now
            // fails explicitly instead of returning a NoOp service). Compaction
            // degrades to no summary — the same outcome as the skipped lane —
            // instead of failing the whole turn across the agent-loop bridge.
            // Genuine summarizer failures propagate so they stay visible.
            loggingPort.warning(
                TAG,
                "compaction_summary lane=hosted_failed selectedModel=$summaryModelType trigger=${request.trigger.name}",
                e,
            )
            null
        }
    }
}
