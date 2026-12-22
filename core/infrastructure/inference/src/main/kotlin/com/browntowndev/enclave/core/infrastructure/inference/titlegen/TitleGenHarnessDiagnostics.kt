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

/** Asset paths + encoder metadata for one harness run; null paths mark the unresolved stage (ENC-936 grouping). */
private data class HarnessAssetPaths(
    val encoderPath: String?,
    val decoderPath: String?,
    val tokenizerPath: String?,
    val encoderSize: Long?,
    val encoderShaPrefix: String?,
) {
    /**
     * Validates all three paths are non-null and returns this holder for the resolved stage.
     * Applies the same three requireNotNull checks (encoder, decoder, tokenizer order) that
     * previously built the resolved holder, at the same call point in run().
     */
    fun resolved(): HarnessAssetPaths {
        requireNotNull(encoderPath)
        requireNotNull(decoderPath)
        requireNotNull(tokenizerPath)
        return this
    }
}

private data class HarnessFailure(
    val stage: String,
    val detail: String,
)

private class HarnessGenerationOutcome(
    val generation: GenerationDebug,
    val sanitized: String?,
    val portTitle: String?,
    val promptIds: LongArray,
)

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
        val encoderFile = encoderPath?.let { File(it.raw) }
        val encoderSize = encoderFile?.takeIf { it.exists() }?.length()
        val encoderShaPrefix = encoderFile?.takeIf { it.exists() }?.let { it.shortSha256Hex() }

        val assetPaths =
            HarnessAssetPaths(
                encoderPath = encoderPath?.raw,
                decoderPath = decoderPath?.raw,
                tokenizerPath = tokenizerPath?.raw,
                encoderSize = encoderSize,
                encoderShaPrefix = encoderShaPrefix,
            )
        val unresolved =
            resolveUnresolvedReport(
                context = context,
                userPrompt = userPrompt,
                assets = assetPaths,
                portGenerateTitle = portGenerateTitle,
            )
        if (unresolved != null) return unresolved

        val resolvedAssets = assetPaths.resolved()

        return try {
            runHarnessGeneration(
                context = context,
                userPrompt = userPrompt,
                assets = resolvedAssets,
                portGenerateTitle = portGenerateTitle,
                loggingPort = loggingPort,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loggingPort.warning(LOG_TAG, "Harness run failed", e)
            exceptionReport(
                userPrompt = userPrompt,
                assets = resolvedAssets,
                exception = e,
                portGenerateTitle = portGenerateTitle,
            )
        }
    }

    private suspend fun resolveUnresolvedReport(
        context: Context,
        userPrompt: String,
        assets: HarnessAssetPaths,
        portGenerateTitle: suspend (String) -> String?,
    ): Report? =
        when {
            assets.encoderPath == null ->
                unresolvedReport(
                    userPrompt = userPrompt,
                    assets = assets,
                    portGenerateTitle = portGenerateTitle,
                    failure =
                        HarnessFailure(
                            stage = "resolve_encoder_path",
                            detail =
                                "TITLE_GENERATOR_ENCODER path is null (missing file or checksum mismatch). " +
                                    describeTitleAssetsOnDisk(context),
                        ),
                )
            assets.decoderPath == null ->
                unresolvedReport(
                    userPrompt = userPrompt,
                    assets = assets,
                    portGenerateTitle = portGenerateTitle,
                    failure =
                        HarnessFailure(
                            stage = "resolve_decoder_path",
                            detail = "TITLE_GENERATOR_DECODER path is null (missing file or checksum mismatch)",
                        ),
                )
            assets.tokenizerPath == null ->
                unresolvedReport(
                    userPrompt = userPrompt,
                    assets = assets,
                    portGenerateTitle = portGenerateTitle,
                    failure =
                        HarnessFailure(
                            stage = "resolve_tokenizer_path",
                            detail = "TITLE_GENERATOR_TOKENIZER path is null (missing file or checksum mismatch)",
                        ),
                )
            else -> null
        }

    private suspend fun runHarnessGeneration(
        context: Context,
        userPrompt: String,
        assets: HarnessAssetPaths,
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
        val encoderPath = requireNotNull(assets.encoderPath)
        val tokenizerPath = requireNotNull(assets.tokenizerPath)
        val tokenizer = Lfm2BpeTokenizer.fromTokenizerJson(File(tokenizerPath).readText())

        val preflight =
            blankInstructionReport(
                userPrompt = userPrompt,
                assets = assets,
                config = config,
                portGenerateTitle = portGenerateTitle,
            )
        if (preflight != null) return preflight

        val environment = OrtEnvironment.getEnvironment()
        val session = createSession(environment = environment, modelPath = encoderPath)
        return session.use { openSession ->
            val generation =
                runTitleGeneration(
                    inputs =
                        TitleGenerationInputs(
                            session = openSession,
                            tokenizer = tokenizer,
                            config = config,
                        ),
                    userMessage = userPrompt.take(config.maxInputChars),
                    loggingPort = loggingPort,
                )
            val sanitized = ChatTitleSanitizer.sanitize(generation.rawDecode)
            val portTitle = portGenerateTitle(userPrompt)

            // Compute approximate input token count from the assembled prompt.
            val promptIds =
                buildTitlePromptIds(
                    tokenizer = tokenizer,
                    config = config,
                    userMessage = userPrompt.take(config.maxInputChars),
                )

            generationReport(
                userPrompt = userPrompt,
                assets = assets,
                config = config,
                outcome =
                    HarnessGenerationOutcome(
                        generation = generation,
                        sanitized = sanitized,
                        portTitle = portTitle,
                        promptIds = promptIds,
                    ),
            )
        }
    }

    private fun generationReport(
        userPrompt: String,
        assets: HarnessAssetPaths,
        config: TitleGenAssetConfig,
        outcome: HarnessGenerationOutcome,
    ): Report =
        Report(
            userPrompt = userPrompt,
            encoderPath = assets.encoderPath,
            decoderPath = assets.decoderPath,
            tokenizerPath = assets.tokenizerPath,
            modelSizeBytes = assets.encoderSize,
            modelSha256Prefix = assets.encoderShaPrefix,
            configPrefix = config.instruction,
            inputTokenCount = outcome.promptIds.size,
            inputTailTokenIds = outcome.promptIds.takeLast(12).toList(),
            onnxOutputShape = outcome.generation.outputShape,
            generatedTokenIds = outcome.generation.tokenIds,
            rawDecode = outcome.generation.rawDecode,
            sanitizedTitle = outcome.sanitized,
            portGenerateTitle = outcome.portTitle,
            failureStage = outcome.generation.failureStage,
            failureDetail = outcome.generation.failureDetail,
        )

    private suspend fun blankInstructionReport(
        userPrompt: String,
        assets: HarnessAssetPaths,
        config: TitleGenAssetConfig,
        portGenerateTitle: suspend (String) -> String?,
    ): Report? =
        when {
            config.instruction.isBlank() ->
                baseReport(
                    userPrompt = userPrompt,
                    assets = assets,
                    config = config,
                    portGenerateTitle = portGenerateTitle,
                    failure = HarnessFailure(stage = "config", detail = "Bundled instruction is blank"),
                )
            else -> null
        }

    private suspend fun exceptionReport(
        userPrompt: String,
        assets: HarnessAssetPaths,
        exception: Exception,
        portGenerateTitle: suspend (String) -> String?,
    ): Report =
        Report(
            userPrompt = userPrompt,
            encoderPath = assets.encoderPath,
            decoderPath = assets.decoderPath,
            tokenizerPath = assets.tokenizerPath,
            modelSizeBytes = assets.encoderSize,
            modelSha256Prefix = assets.encoderShaPrefix,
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
        assets: HarnessAssetPaths,
        portGenerateTitle: suspend (String) -> String?,
        failure: HarnessFailure,
    ): Report =
        Report(
            userPrompt = userPrompt,
            encoderPath = assets.encoderPath,
            decoderPath = assets.decoderPath,
            tokenizerPath = assets.tokenizerPath,
            modelSizeBytes = assets.encoderSize,
            modelSha256Prefix = assets.encoderShaPrefix,
            configPrefix = "",
            inputTokenCount = -1,
            inputTailTokenIds = emptyList(),
            onnxOutputShape = null,
            generatedTokenIds = emptyList(),
            rawDecode = null,
            sanitizedTitle = null,
            portGenerateTitle = suspendRunCatching { portGenerateTitle(userPrompt) }.getOrNull(),
            failureStage = failure.stage,
            failureDetail = failure.detail,
        )

    private suspend fun baseReport(
        userPrompt: String,
        assets: HarnessAssetPaths,
        config: TitleGenAssetConfig,
        portGenerateTitle: suspend (String) -> String?,
        failure: HarnessFailure,
    ): Report =
        Report(
            userPrompt = userPrompt,
            encoderPath = assets.encoderPath,
            decoderPath = assets.decoderPath,
            tokenizerPath = assets.tokenizerPath,
            modelSizeBytes = assets.encoderSize,
            modelSha256Prefix = assets.encoderShaPrefix,
            configPrefix = config.instruction,
            inputTokenCount = -1,
            inputTailTokenIds = emptyList(),
            onnxOutputShape = null,
            generatedTokenIds = emptyList(),
            rawDecode = null,
            sanitizedTitle = null,
            portGenerateTitle = suspendRunCatching { portGenerateTitle(userPrompt) }.getOrNull(),
            failureStage = failure.stage,
            failureDetail = failure.detail,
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
