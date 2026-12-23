package com.browntowndev.enclave.core.infrastructure.inference.titlegen

import ai.onnxruntime.OrtEnvironment
import android.content.Context
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.core.infrastructure.inference.shortSha256Hex
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.util.ChatTitleSanitizer
import com.browntowndev.enclave.domain.util.suspendRunCatching
import java.io.File
import kotlinx.coroutines.CancellationException

/**
 * On-device diagnostic runner for the chat title generator lane.
 *
 * Used by instrumentation tests and adb-driven harness loops; logs a structured report under
 * [LOG_TAG] so failures can be diagnosed without manual log copy/paste.
 */
object TitleGenHarnessDiagnostics {
    const val LOG_TAG = "TitleGenHarness"

    data class Report(
        val userPrompt: String,
        val encoderPath: String?,
        val decoderPath: String?,
        val tokenizerPath: String?,
        val modelSizeBytes: Long?,
        val modelSha256Prefix: String?,
        val configPrefix: String,
        val inputTokenCount: Int,
        val inputTailTokenIds: List<Long>,
        val onnxOutputShape: String?,
        val generatedTokenIds: List<Int>,
        val rawDecode: String?,
        val sanitizedTitle: String?,
        val portGenerateTitle: String?,
        val failureStage: String?,
        val failureDetail: String?,
    ) {
        fun toLogString(): String =
            buildString {
                appendLine("=== TitleGen harness report ===")
                appendLine("prompt=${userPrompt.quote()}")
                appendLine("encoderPath=${encoderPath ?: "UNRESOLVED"}")
                appendLine("decoderPath=${decoderPath ?: "UNRESOLVED"}")
                appendLine("tokenizerPath=${tokenizerPath ?: "UNRESOLVED"}")
                appendLine("encoderSizeBytes=${modelSizeBytes ?: "n/a"}")
                appendLine("encoderSha256Prefix=${modelSha256Prefix ?: "n/a"}")
                appendLine("configPrefix=${configPrefix.quote()}")
                appendLine("inputTokenCount=$inputTokenCount")
                appendLine("inputTailTokenIds=$inputTailTokenIds")
                appendLine("onnxOutputShape=${onnxOutputShape ?: "n/a"}")
                appendLine("generatedTokenIds=$generatedTokenIds")
                appendLine("rawDecode=${rawDecode.quote()}")
                appendLine("sanitizedTitle=${sanitizedTitle.quote()}")
                appendLine("portGenerateTitle=${portGenerateTitle.quote()}")
                appendLine("failureStage=${failureStage ?: "none"}")
                appendLine("failureDetail=${failureDetail ?: "none"}")
                appendLine("=== end harness report ===")
            }

        private fun String?.quote(): String = if (this == null) "null" else "'$this'"
    }

    suspend fun run(
        context: Context,
        utilityModelFilePort: UtilityModelFilePort,
        userPrompt: String,
        portGenerateTitle: suspend (String) -> String?,
        loggingPort: LoggingPort,
    ): Report {
        // encoder = graph file (model_q4.onnx), decoder = external weights file (model_q4.onnx_data)
        val encoderPath = utilityModelFilePort.resolveUtilityModelPath(UtilityType.TITLE_GENERATOR_ENCODER)
        val decoderPath = utilityModelFilePort.resolveUtilityModelPath(UtilityType.TITLE_GENERATOR_DECODER)
        val tokenizerPath = utilityModelFilePort.resolveUtilityModelPath(UtilityType.TITLE_GENERATOR_TOKENIZER)
        val encoderFile = encoderPath?.let(::File)
        val encoderSize = encoderFile?.takeIf { it.exists() }?.length()
        val encoderShaPrefix = encoderFile?.takeIf { it.exists() }?.let { it.shortSha256Hex() }

        val unresolved =
            resolveUnresolvedReport(
                context = context,
                userPrompt = userPrompt,
                encoderPath = encoderPath,
                decoderPath = decoderPath,
                tokenizerPath = tokenizerPath,
                encoderSize = encoderSize,
                encoderShaPrefix = encoderShaPrefix,
                portGenerateTitle = portGenerateTitle,
            )
        if (unresolved != null) return unresolved

        val resolvedEncoderPath = requireNotNull(encoderPath)
        val resolvedDecoderPath = requireNotNull(decoderPath)
        val resolvedTokenizerPath = requireNotNull(tokenizerPath)

        return try {
            runHarnessGeneration(
                context = context,
                userPrompt = userPrompt,
                encoderPath = resolvedEncoderPath,
                decoderPath = resolvedDecoderPath,
                tokenizerPath = resolvedTokenizerPath,
                encoderSize = encoderSize,
                encoderShaPrefix = encoderShaPrefix,
                portGenerateTitle = portGenerateTitle,
                loggingPort = loggingPort,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loggingPort.warning(LOG_TAG, "Harness run failed", e)
            exceptionReport(
                userPrompt = userPrompt,
                encoderPath = resolvedEncoderPath,
                decoderPath = resolvedDecoderPath,
                tokenizerPath = resolvedTokenizerPath,
                encoderSize = encoderSize,
                encoderShaPrefix = encoderShaPrefix,
                exception = e,
                portGenerateTitle = portGenerateTitle,
            )
        }
    }

    private suspend fun resolveUnresolvedReport(
        context: Context,
        userPrompt: String,
        encoderPath: String?,
        decoderPath: String?,
        tokenizerPath: String?,
        encoderSize: Long?,
        encoderShaPrefix: String?,
        portGenerateTitle: suspend (String) -> String?,
    ): Report? =
        when {
            encoderPath == null ->
                unresolvedReport(
                    userPrompt = userPrompt,
                    decoderPath = decoderPath,
                    tokenizerPath = tokenizerPath,
                    portGenerateTitle = portGenerateTitle,
                    stage = "resolve_encoder_path",
                    detail =
                        "TITLE_GENERATOR_ENCODER path is null (missing file or checksum mismatch). " +
                            describeTitleAssetsOnDisk(context),
                )
            decoderPath == null ->
                unresolvedReport(
                    userPrompt = userPrompt,
                    encoderPath = encoderPath,
                    tokenizerPath = tokenizerPath,
                    encoderSize = encoderSize,
                    encoderShaPrefix = encoderShaPrefix,
                    portGenerateTitle = portGenerateTitle,
                    stage = "resolve_decoder_path",
                    detail = "TITLE_GENERATOR_DECODER path is null (missing file or checksum mismatch)",
                )
            tokenizerPath == null ->
                unresolvedReport(
                    userPrompt = userPrompt,
                    encoderPath = encoderPath,
                    decoderPath = decoderPath,
                    encoderSize = encoderSize,
                    encoderShaPrefix = encoderShaPrefix,
                    portGenerateTitle = portGenerateTitle,
                    stage = "resolve_tokenizer_path",
                    detail = "TITLE_GENERATOR_TOKENIZER path is null (missing file or checksum mismatch)",
                )
            else -> null
        }

    private suspend fun runHarnessGeneration(
        context: Context,
        userPrompt: String,
        encoderPath: String,
        decoderPath: String,
        tokenizerPath: String,
        encoderSize: Long?,
        encoderShaPrefix: String?,
        portGenerateTitle: suspend (String) -> String?,
        loggingPort: LoggingPort,
    ): Report {
        val config =
            TitleGenAssetConfig.parse(
                context.assets
                    .open(CONFIG_ASSET_PATH)
                    .bufferedReader()
                    .use { it.readText() },
            )
        val tokenizer = Lfm2BpeTokenizer.fromTokenizerJson(File(tokenizerPath).readText())

        val preflight =
            blankInstructionReport(
                userPrompt = userPrompt,
                encoderPath = encoderPath,
                decoderPath = decoderPath,
                tokenizerPath = tokenizerPath,
                encoderSize = encoderSize,
                encoderShaPrefix = encoderShaPrefix,
                config = config,
                portGenerateTitle = portGenerateTitle,
            )
        if (preflight != null) return preflight

        val environment = OrtEnvironment.getEnvironment()
        val session = createSession(environment = environment, modelPath = encoderPath)
        return session.use { openSession ->
            val generation =
                runTitleGeneration(
                    session = openSession,
                    tokenizer = tokenizer,
                    config = config,
                    userMessage = userPrompt.take(config.maxInputChars),
                    loggingPort = loggingPort,
                )
            val sanitized = ChatTitleSanitizer.sanitize(generation.rawDecode)
            val portTitle = portGenerateTitle(userPrompt)

            // Compute approximate input token count from the assembled prompt.
            val promptIds =
                assembleDiagnosticPromptIds(
                    tokenizer = tokenizer,
                    config = config,
                    userPrompt = userPrompt,
                )

            generationReport(
                userPrompt = userPrompt,
                encoderPath = encoderPath,
                decoderPath = decoderPath,
                tokenizerPath = tokenizerPath,
                encoderSize = encoderSize,
                encoderShaPrefix = encoderShaPrefix,
                config = config,
                generation = generation,
                sanitized = sanitized,
                portTitle = portTitle,
                promptIds = promptIds,
            )
        }
    }

    private fun generationReport(
        userPrompt: String,
        encoderPath: String,
        decoderPath: String,
        tokenizerPath: String,
        encoderSize: Long?,
        encoderShaPrefix: String?,
        config: TitleGenAssetConfig,
        generation: GenerationDebug,
        sanitized: String?,
        portTitle: String?,
        promptIds: LongArray,
    ): Report =
        Report(
            userPrompt = userPrompt,
            encoderPath = encoderPath,
            decoderPath = decoderPath,
            tokenizerPath = tokenizerPath,
            modelSizeBytes = encoderSize,
            modelSha256Prefix = encoderShaPrefix,
            configPrefix = config.instruction,
            inputTokenCount = promptIds.size,
            inputTailTokenIds = promptIds.takeLast(12).toList(),
            onnxOutputShape = generation.outputShape,
            generatedTokenIds = generation.tokenIds,
            rawDecode = generation.rawDecode,
            sanitizedTitle = sanitized,
            portGenerateTitle = portTitle,
            failureStage = generation.failureStage,
            failureDetail = generation.failureDetail,
        )

    private suspend fun blankInstructionReport(
        userPrompt: String,
        encoderPath: String,
        decoderPath: String,
        tokenizerPath: String,
        encoderSize: Long?,
        encoderShaPrefix: String?,
        config: TitleGenAssetConfig,
        portGenerateTitle: suspend (String) -> String?,
    ): Report? =
        when {
            config.instruction.isBlank() ->
                baseReport(
                    userPrompt = userPrompt,
                    encoderPath = encoderPath,
                    decoderPath = decoderPath,
                    tokenizerPath = tokenizerPath,
                    encoderSize = encoderSize,
                    encoderShaPrefix = encoderShaPrefix,
                    config = config,
                    portGenerateTitle = portGenerateTitle,
                    stage = "config",
                    detail = "Bundled instruction is blank",
                )
            else -> null
        }

    private fun assembleDiagnosticPromptIds(
        tokenizer: Lfm2BpeTokenizer,
        config: TitleGenAssetConfig,
        userPrompt: String,
    ): LongArray {
        val bosId = tokenizer.specialTokenId("<|startoftext|>")
        val imStartId = tokenizer.specialTokenId("<|im_start|>")
        val imEndId = tokenizer.specialTokenId("<|im_end|>")
        val truncated = userPrompt.take(config.maxInputChars)
        return (
            listOf(bosId.toLong(), imStartId.toLong()) +
                tokenizer.encode("user\n" + config.instruction + truncated).map { it.toLong() } +
                listOf(imEndId.toLong()) +
                tokenizer.encode("\n").map { it.toLong() } +
                listOf(imStartId.toLong()) +
                tokenizer.encode("assistant\n").map { it.toLong() }
        ).toLongArray()
    }

    private suspend fun exceptionReport(
        userPrompt: String,
        encoderPath: String,
        decoderPath: String,
        tokenizerPath: String,
        encoderSize: Long?,
        encoderShaPrefix: String?,
        exception: Exception,
        portGenerateTitle: suspend (String) -> String?,
    ): Report =
        Report(
            userPrompt = userPrompt,
            encoderPath = encoderPath,
            decoderPath = decoderPath,
            tokenizerPath = tokenizerPath,
            modelSizeBytes = encoderSize,
            modelSha256Prefix = encoderShaPrefix,
            configPrefix = "",
            inputTokenCount = -1,
            inputTailTokenIds = emptyList(),
            onnxOutputShape = null,
            generatedTokenIds = emptyList(),
            rawDecode = null,
            sanitizedTitle = null,
            portGenerateTitle = suspendRunCatching { portGenerateTitle(userPrompt) }.getOrNull(),
            failureStage = "exception",
            failureDetail = "${exception.javaClass.simpleName}: ${exception.message}",
        )

    private suspend fun unresolvedReport(
        userPrompt: String,
        encoderPath: String? = null,
        decoderPath: String? = null,
        tokenizerPath: String? = null,
        encoderSize: Long? = null,
        encoderShaPrefix: String? = null,
        portGenerateTitle: suspend (String) -> String?,
        stage: String,
        detail: String,
    ): Report =
        Report(
            userPrompt = userPrompt,
            encoderPath = encoderPath,
            decoderPath = decoderPath,
            tokenizerPath = tokenizerPath,
            modelSizeBytes = encoderSize,
            modelSha256Prefix = encoderShaPrefix,
            configPrefix = "",
            inputTokenCount = -1,
            inputTailTokenIds = emptyList(),
            onnxOutputShape = null,
            generatedTokenIds = emptyList(),
            rawDecode = null,
            sanitizedTitle = null,
            portGenerateTitle = suspendRunCatching { portGenerateTitle(userPrompt) }.getOrNull(),
            failureStage = stage,
            failureDetail = detail,
        )

    private suspend fun baseReport(
        userPrompt: String,
        encoderPath: String,
        decoderPath: String,
        tokenizerPath: String,
        encoderSize: Long?,
        encoderShaPrefix: String?,
        config: TitleGenAssetConfig,
        portGenerateTitle: suspend (String) -> String?,
        stage: String,
        detail: String,
    ): Report =
        Report(
            userPrompt = userPrompt,
            encoderPath = encoderPath,
            decoderPath = decoderPath,
            tokenizerPath = tokenizerPath,
            modelSizeBytes = encoderSize,
            modelSha256Prefix = encoderShaPrefix,
            configPrefix = config.instruction,
            inputTokenCount = -1,
            inputTailTokenIds = emptyList(),
            onnxOutputShape = null,
            generatedTokenIds = emptyList(),
            rawDecode = null,
            sanitizedTitle = null,
            portGenerateTitle = suspendRunCatching { portGenerateTitle(userPrompt) }.getOrNull(),
            failureStage = stage,
            failureDetail = detail,
        )

    private fun describeTitleAssetsOnDisk(context: Context): String {
        val modelsDir = File(context.getExternalFilesDir(null), ModelConfig.MODELS_DIR)
        if (!modelsDir.exists()) {
            return "modelsDir missing at ${modelsDir.absolutePath}"
        }
        val titleFiles =
            modelsDir
                .listFiles()
                ?.filter { file ->
                    file.name == "tokenizer.json" ||
                        file.name == "model_q4.onnx" ||
                        file.name == "model_q4.onnx_data"
                }
                ?.sortedBy { it.name }
                .orEmpty()
        if (titleFiles.isEmpty()) {
            return "no title-generator files under ${modelsDir.absolutePath}"
        }
        return titleFiles.joinToString(prefix = "onDisk=[", postfix = "]") { file ->
            "${file.name}:${file.length()}b:${file.shortSha256Hex()}"
        }
    }

    private const val CONFIG_ASSET_PATH = "models/chat_title_generator/model_config.json"
}
