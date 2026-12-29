package com.browntowndev.enclave.core.infrastructure.inference.titlegen

import com.browntowndev.enclave.core.support.debuglog.DebugLog

// ENC-943 (LongParameterList, 11 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class DecoderContext(
    val environment: ai.onnxruntime.OrtEnvironment,
    val session: ai.onnxruntime.OrtSession,
    val config: TitleGenAssetConfig,
    val inputInfo: Map<String, ai.onnxruntime.NodeInfo>,
    val numLogitsToKeepTensor: ai.onnxruntime.OnnxTensor,
    val initialConvCaches: Map<String, ai.onnxruntime.OnnxTensor>,
    val initialKvCaches: Map<String, ai.onnxruntime.OnnxTensor>,
)

internal class DecodingState(
    val context: DecoderContext,
    var currentIds: LongArray,
    var totalSeqLen: Int,
    var convCaches: Map<String, ai.onnxruntime.OnnxTensor>,
    var kvCaches: Map<String, ai.onnxruntime.OnnxTensor>,
) {
    val generatedIds = ArrayList<Int>()
    var outputShape: String? = null
    var previousResult: ai.onnxruntime.OrtSession.Result? = null
    var stepFailed: Boolean = false
}

internal fun runGreedyDecoding(
    context: DecoderContext,
    promptIds: LongArray,
    isCancelled: () -> Boolean,
): Triple<List<Int>, String?, Boolean> {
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
    return Triple(state.generatedIds, state.outputShape, state.stepFailed)
}

internal fun advanceDecoding(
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
        state.stepFailed = true
        DebugLog.w(
            GENERATION_TAG,
            "Decoder output not [1, seq, vocab] float logits: ${describeLogitsShape(logitsValue)}",
        )
        return false
    }
    state.outputShape = "[1, 1, ${logits.size}]"
    if (step == 0) {
        DebugLog.d(GENERATION_TAG, "First-step logits: ${describeLogitsHealth(logits)}")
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

internal fun runDecoderStep(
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
        state.stepFailed = true
        DebugLog.w(GENERATION_TAG, "Decoder step failed (step=$step)", e)
        null
    } finally {
        inputIdsTensor.close()
        attentionTensor.close()
    }
}

internal fun extractCaches(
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
