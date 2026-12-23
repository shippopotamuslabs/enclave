package com.browntowndev.enclave.core.infrastructure.inference.titlegen

import com.browntowndev.enclave.application.port.inference.ChatTitleGeneratorPort
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.Lfm2UtilityOnnxRunner
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityModelAssets
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityOnnxExecutionBackend
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityOnnxLoadCoordinator
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.core.logging.LoggingPort
import javax.inject.Inject
import javax.inject.Singleton

/**
 * On-device chat-title generator backed by LiquidAI/LFM2.5-350M-ONNX (q4 variant).
 *
 * Part of the utility-ONNX lane (see INFERENCE_RULES.md §7): runs on [Dispatchers.IO],
 * never acquires the inference lock, and shares [UtilityOnnxLoadCoordinator] with compaction
 * summarization so only one utility graph is loaded at a time.
 */
@Singleton
class OnnxChatTitleGenerator
    @Inject
    constructor(
        assets: UtilityModelAssets,
        utilityModelFilePort: UtilityModelFilePort,
        loadCoordinator: UtilityOnnxLoadCoordinator,
        backend: UtilityOnnxExecutionBackend,
        loggingPort: LoggingPort,
    ) : ChatTitleGeneratorPort {
        private val runner =
            Lfm2UtilityOnnxRunner(
                assets = assets,
                utilityModelFilePort = utilityModelFilePort,
                loadCoordinator = loadCoordinator,
                backend = backend,
                loggingPort = loggingPort,
                logTag = TAG,
            )

        override suspend fun generateTitle(prompt: String): String? =
            runner.generate(configAssetPath = CONFIG_ASSET_PATH, userMessage = prompt)

        private companion object {
            private const val TAG = "OnnxChatTitleGen"
            private const val CONFIG_ASSET_PATH = "models/chat_title_generator/model_config.json"
        }
    }

// ---------------------------------------------------------------------------
// Shared greedy generation — used by Lfm2UtilityOnnxRunner and diagnostics.
// ---------------------------------------------------------------------------

/** Open session, tokenizer, and asset config for one title-generation run (ENC-936 grouping). */
internal data class TitleGenerationInputs(
    val session: ai.onnxruntime.OrtSession,
    val tokenizer: Lfm2BpeTokenizer,
    val config: TitleGenAssetConfig,
)

/** Structured result returned by [runTitleGeneration]. */
internal data class GenerationDebug(
    val tokenIds: List<Int>,
    val rawDecode: String?,
    val outputShape: String?,
    val failureStage: String?,
    val failureDetail: String?,
)

/**
 * Assembles a ChatML prompt and runs greedy decoding on `inputs.session`.
 *
 * Callers must pass [userMessage] already bounded to `config.maxInputChars`.
 * Stops at [TitleGenAssetConfig.eosTokenId], [TitleGenAssetConfig.maxOutputTokens], or when [isCancelled] returns true.
 *
 * Session must already be open; the caller is responsible for closing it.
 */
internal fun runTitleGeneration(
    inputs: TitleGenerationInputs,
    userMessage: String,
    loggingPort: LocalLoggingPort,
    isCancelled: () -> Boolean = { false },
): GenerationDebug {
    val tokenizer = inputs.tokenizer
    val config = inputs.config
    val promptIds =
        buildTitlePromptIds(
            tokenizer = tokenizer,
            config = config,
            userMessage = userMessage,
        )

    val decoderContext =
        buildDecoderContext(
            session = inputs.session,
            config = config,
            loggingPort = loggingPort,
        )
    val (generatedIds, outputShape) =
        runGreedyDecoding(
            context = decoderContext,
            promptIds = promptIds,
            isCancelled = isCancelled,
        )

    if (generatedIds.isEmpty()) {
        loggingPort.warning(GENERATION_TAG, "Greedy decode produced no tokens (inputTokens=${promptIds.size})")
    }

    return buildGenerationDebug(
        tokenizer = tokenizer,
        generatedIds = generatedIds,
        outputShape = outputShape,
    )
}

private fun buildDecoderContext(
    session: ai.onnxruntime.OrtSession,
    config: TitleGenAssetConfig,
    loggingPort: LocalLoggingPort,
): DecoderContext {
    val environment = ai.onnxruntime.OrtEnvironment.getEnvironment()
    val inputInfo = session.inputInfo

    val initialConvCaches =
        createInitialConvCaches(
            environment = environment,
            inputInfo = inputInfo,
        )
    val initialKvCaches =
        createInitialKvCaches(
            environment = environment,
            inputInfo = inputInfo,
        )
    val numLogitsToKeepTensor = createNumLogitsToKeepTensor(environment)

    return DecoderContext(
        environment = environment,
        session = session,
        config = config,
        inputInfo = inputInfo,
        loggingPort = loggingPort,
        numLogitsToKeepTensor = numLogitsToKeepTensor,
        initialConvCaches = initialConvCaches,
        initialKvCaches = initialKvCaches,
    )
}

private fun buildGenerationDebug(
    tokenizer: Lfm2BpeTokenizer,
    generatedIds: List<Int>,
    outputShape: String?,
): GenerationDebug {
    val rawDecode: String? =
        if (generatedIds.isEmpty()) {
            null
        } else {
            tokenizer.decode(generatedIds)
        }

    val stage: String? =
        when {
            generatedIds.isEmpty() -> "decode"
            rawDecode.isNullOrBlank() -> "decode"
            else -> null
        }
    val detail: String? =
        when {
            generatedIds.isEmpty() -> "No tokens generated before EOS or max steps"
            rawDecode.isNullOrBlank() -> "Decoded output blank after ${generatedIds.size} tokens"
            else -> null
        }

    return GenerationDebug(
        tokenIds = generatedIds,
        rawDecode = rawDecode,
        outputShape = outputShape,
        failureStage = stage,
        failureDetail = detail,
    )
}

internal fun buildTitlePromptIds(
    tokenizer: Lfm2BpeTokenizer,
    config: TitleGenAssetConfig,
    userMessage: String,
): LongArray {
    val bosId = tokenizer.specialTokenId("<|startoftext|>")
    val imStartId = tokenizer.specialTokenId("<|im_start|>")
    val imEndId = tokenizer.specialTokenId("<|im_end|>")
    return (
        listOf(bosId.toLong(), imStartId.toLong()) +
            tokenizer.encode("user\n" + config.instruction + userMessage).map { it.toLong() } +
            listOf(imEndId.toLong()) +
            tokenizer.encode("\n").map { it.toLong() } +
            listOf(imStartId.toLong()) +
            tokenizer.encode("assistant\n").map { it.toLong() }
    ).toLongArray()
}

private fun createInitialConvCaches(
    environment: ai.onnxruntime.OrtEnvironment,
    inputInfo: Map<String, ai.onnxruntime.NodeInfo>,
): Map<String, ai.onnxruntime.OnnxTensor> =
    inputInfo
        .filterKeys { name -> name.startsWith("past_conv.") }
        .mapValues { (_, info) ->
            val shape = (info.info as ai.onnxruntime.TensorInfo).shape
            val dim1 = if (shape[1] < 0) CONV_DIM_FALLBACK else shape[1]
            val dim2 = if (shape[2] < 0) CONV_WINDOW_FALLBACK else shape[2]
            val size = (1L * dim1 * dim2).toInt()
            ai.onnxruntime.OnnxTensor.createTensor(
                environment,
                java.nio.FloatBuffer.wrap(FloatArray(size)),
                longArrayOf(1L, dim1, dim2),
            )
        }

private fun createInitialKvCaches(
    environment: ai.onnxruntime.OrtEnvironment,
    inputInfo: Map<String, ai.onnxruntime.NodeInfo>,
): Map<String, ai.onnxruntime.OnnxTensor> =
    inputInfo
        .filterKeys { name ->
            name.startsWith("past_key_values.") &&
                (name.endsWith(".key") || name.endsWith(".value"))
        }.mapValues { (_, info) ->
            val shape = (info.info as ai.onnxruntime.TensorInfo).shape
            val dim1 = if (shape[1] < 0) KV_HEADS_FALLBACK else shape[1]
            val dim3 = if (shape[3] < 0) KV_HEAD_DIM_FALLBACK else shape[3]
            ai.onnxruntime.OnnxTensor.createTensor(
                environment,
                java.nio.FloatBuffer.wrap(FloatArray(0)),
                longArrayOf(1L, dim1, 0L, dim3),
            )
        }

private fun createNumLogitsToKeepTensor(
    environment: ai.onnxruntime.OrtEnvironment,
): ai.onnxruntime.OnnxTensor =
    ai.onnxruntime.OnnxTensor.createTensor(
        environment,
        java.nio.LongBuffer.wrap(longArrayOf(1L)),
        longArrayOf(),
    )

private class DecoderContext(
    val environment: ai.onnxruntime.OrtEnvironment,
    val session: ai.onnxruntime.OrtSession,
    val config: TitleGenAssetConfig,
    val inputInfo: Map<String, ai.onnxruntime.NodeInfo>,
    val loggingPort: LocalLoggingPort,
    val numLogitsToKeepTensor: ai.onnxruntime.OnnxTensor,
    val initialConvCaches: Map<String, ai.onnxruntime.OnnxTensor>,
    val initialKvCaches: Map<String, ai.onnxruntime.OnnxTensor>,
)

private class DecodingState(
    val context: DecoderContext,
    var currentIds: LongArray,
    var totalSeqLen: Int,
    var convCaches: Map<String, ai.onnxruntime.OnnxTensor>,
    var kvCaches: Map<String, ai.onnxruntime.OnnxTensor>,
) {
    val generatedIds = ArrayList<Int>()
    var outputShape: String? = null
    var previousResult: ai.onnxruntime.OrtSession.Result? = null
}

private fun runGreedyDecoding(
    context: DecoderContext,
    promptIds: LongArray,
    isCancelled: () -> Boolean,
): Pair<List<Int>, String?> {
    val state =
        DecodingState(
            context = context,
            currentIds = promptIds,
            totalSeqLen = promptIds.size,
            convCaches = context.initialConvCaches,
            kvCaches = context.initialKvCaches,
        )
    var step = 0
    var decoding = true

    try {
        while (decoding && step < context.config.maxOutputTokens && !isCancelled()) {
            val stepResult: ai.onnxruntime.OrtSession.Result? =
                runDecoderStep(state = state, step = step)
            decoding =
                advanceDecoding(
                    state = state,
                    stepResult = stepResult,
                    step = step,
                )
            step += 1
        }
    } finally {
        state.previousResult?.close()
        context.initialConvCaches.values.forEach(ai.onnxruntime.OnnxTensor::close)
        context.initialKvCaches.values.forEach(ai.onnxruntime.OnnxTensor::close)
        context.numLogitsToKeepTensor.close()
    }
    return state.generatedIds to state.outputShape
}

private fun advanceDecoding(
    state: DecodingState,
    stepResult: ai.onnxruntime.OrtSession.Result?,
    step: Int,
): Boolean {
    if (stepResult == null) return false
    state.previousResult?.close()
    state.previousResult = stepResult

    val logitsValue: Any? = stepResult.get("logits")?.orElse(null)?.value ?: stepResult[0].value
    val logits: FloatArray? = lastStepLogits(logitsValue)
    if (logits == null) {
        state.context.loggingPort.warning(
            GENERATION_TAG,
            "Decoder output not [1, seq, vocab] float logits: ${describeLogitsShape(logitsValue)}",
        )
        return false
    }
    state.outputShape = "[1, 1, ${logits.size}]"
    if (step == 0) {
        state.context.loggingPort.debug(GENERATION_TAG, "First-step logits: ${describeLogitsHealth(logits)}")
    }
    val nextToken = argmax(logits)
    if (nextToken == state.context.config.eosTokenId) return false
    state.generatedIds += nextToken
    state.currentIds = longArrayOf(nextToken.toLong())
    state.totalSeqLen += 1
    state.convCaches =
        extractCaches(
            inputInfo = state.context.inputInfo,
            result = stepResult,
            pastPrefix = "past_conv.",
            presentPrefix = "present_conv.",
        )
    state.kvCaches =
        extractCaches(
            inputInfo = state.context.inputInfo,
            result = stepResult,
            pastPrefix = "past_key_values.",
            presentPrefix = "present.",
        )
    return true
}

internal fun createSession(
    environment: ai.onnxruntime.OrtEnvironment,
    modelPath: String,
): ai.onnxruntime.OrtSession =
    ai.onnxruntime.OrtSession.SessionOptions().use { sessionOptions ->
        sessionOptions.setOptimizationLevel(ai.onnxruntime.OrtSession.SessionOptions.OptLevel.ALL_OPT)
        environment.createSession(modelPath, sessionOptions)
    }

internal const val GENERATION_TAG = "OnnxChatTitleGen"

private const val CONV_DIM_FALLBACK = 1024L
private const val CONV_WINDOW_FALLBACK = 3L
private const val KV_HEADS_FALLBACK = 8L
private const val KV_HEAD_DIM_FALLBACK = 64L

private fun runDecoderStep(
    state: DecodingState,
    step: Int,
): ai.onnxruntime.OrtSession.Result? {
    val inputIdsTensor =
        ai.onnxruntime.OnnxTensor.createTensor(
            state.context.environment,
            java.nio.LongBuffer.wrap(state.currentIds),
            longArrayOf(1L, state.currentIds.size.toLong()),
        )
    val attentionTensor =
        ai.onnxruntime.OnnxTensor.createTensor(
            state.context.environment,
            java.nio.LongBuffer.wrap(LongArray(state.totalSeqLen) { 1L }),
            longArrayOf(1L, state.totalSeqLen.toLong()),
        )
    val stepInputs =
        mutableMapOf<String, ai.onnxruntime.OnnxTensor>().also { map ->
            map["input_ids"] = inputIdsTensor
            map["attention_mask"] = attentionTensor
            map["num_logits_to_keep"] = state.context.numLogitsToKeepTensor
            map.putAll(state.convCaches)
            map.putAll(state.kvCaches)
        }
    return try {
        state.context.session.run(stepInputs)
    } catch (e: Exception) {
        state.context.loggingPort.warning(GENERATION_TAG, "Decoder step failed (step=$step)", e)
        null
    } finally {
        inputIdsTensor.close()
        attentionTensor.close()
    }
}

private fun extractCaches(
    inputInfo: Map<String, ai.onnxruntime.NodeInfo>,
    result: ai.onnxruntime.OrtSession.Result,
    pastPrefix: String,
    presentPrefix: String,
): Map<String, ai.onnxruntime.OnnxTensor> =
    inputInfo
        .filterKeys { name -> name.startsWith(pastPrefix) }
        .mapValues { (inputName, _) ->
            val outputName = inputName.replace(pastPrefix, presentPrefix)
            result.get(outputName)?.orElse(null) as? ai.onnxruntime.OnnxTensor
                ?: error("Missing cache output: $outputName")
        }

internal fun describeLogitsHealth(logits: FloatArray): String {
    var nan = 0
    var posInf = 0
    var negInf = 0
    for (value in logits) {
        when {
            value.isNaN() -> nan++
            value == Float.POSITIVE_INFINITY -> posInf++
            value == Float.NEGATIVE_INFINITY -> negInf++
        }
    }
    val top5 =
        logits.indices
            .sortedByDescending { index -> if (logits[index].isNaN()) Float.NEGATIVE_INFINITY else logits[index] }
            .take(5)
            .joinToString { index -> "$index:${logits[index]}" }
    return "vocab=${logits.size} nan=$nan +inf=$posInf -inf=$negInf top5=[$top5]"
}

internal fun describeLogitsShape(value: Any?): String =
    when (value) {
        null -> "null"
        is Array<*> -> "Array<${describeLogitsShape(value.firstOrNull())}>(size=${value.size})"
        else -> value.javaClass.simpleName
    }

internal fun lastStepLogits(value: Any?): FloatArray? {
    val batch = value as? Array<*> ?: return null
    val steps = batch.firstOrNull() as? Array<*> ?: return null
    return steps.lastOrNull() as? FloatArray
}

internal fun argmax(row: FloatArray): Int {
    var bestIndex = 0
    var bestValue = row[0]
    for (index in 1 until row.size) {
        if (row[index] > bestValue) {
            bestValue = row[index]
            bestIndex = index
        }
    }
    return bestIndex
}
