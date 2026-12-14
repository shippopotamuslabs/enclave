package com.browntowndev.enclave.core.infrastructure.inference.titlegen

import ai.onnxruntime.OrtEnvironment
import android.content.Context
import android.util.Log
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.application.usecase.chat.ChatTitleSanitizer
import com.browntowndev.enclave.domain.util.suspendRunCatching
import java.io.File
import java.security.MessageDigest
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
    ): Report {
        // encoder = graph file (model_q4.onnx), decoder = external weights file (model_q4.onnx_data)
        val encoderPath = utilityModelFilePort.resolveUtilityModelPath(UtilityType.TITLE_GENERATOR_ENCODER)
        val decoderPath = utilityModelFilePort.resolveUtilityModelPath(UtilityType.TITLE_GENERATOR_DECODER)
        val tokenizerPath = utilityModelFilePort.resolveUtilityModelPath(UtilityType.TITLE_GENERATOR_TOKENIZER)
        val encoderFile = encoderPath?.let(::File)
        val encoderSize = encoderFile?.takeIf { it.exists() }?.length()
        val encoderShaPrefix = encoderFile?.takeIf { it.exists() }?.let { sha256Prefix(it) }

        val unresolved =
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
        if (unresolved != null) return unresolved

        val resolvedEncoderPath = requireNotNull(encoderPath)
        val resolvedDecoderPath = requireNotNull(decoderPath)
        val resolvedTokenizerPath = requireNotNull(tokenizerPath)

        return try {
            val config =
                TitleGenAssetConfig.parse(
                    context.assets
                        .open(CONFIG_ASSET_PATH)
                        .bufferedReader()
                        .use { it.readText() },
                )
            val tokenizer = Lfm2BpeTokenizer.fromTokenizerJson(File(resolvedTokenizerPath).readText())

            val preflight =
                when {
                    config.instruction.isBlank() ->
                        baseReport(
                            userPrompt = userPrompt,
                            encoderPath = resolvedEncoderPath,
                            decoderPath = resolvedDecoderPath,
                            tokenizerPath = resolvedTokenizerPath,
                            encoderSize = encoderSize,
                            encoderShaPrefix = encoderShaPrefix,
                            config = config,
                            portGenerateTitle = portGenerateTitle,
                            stage = "config",
                            detail = "Bundled instruction is blank",
                        )
                    else -> null
                }
            if (preflight != null) return preflight

            val environment = OrtEnvironment.getEnvironment()
            val session = createSession(environment = environment, modelPath = resolvedEncoderPath)
            session.use { openSession ->
                val generation =
                    runTitleGeneration(
                        loggingPort = LogcatLoggingPort,
                        session = openSession,
                        tokenizer = tokenizer,
                        config = config,
                        userMessage = userPrompt,
                    )
                val sanitized = ChatTitleSanitizer.sanitize(generation.rawDecode)
                val portTitle = portGenerateTitle(userPrompt)

                // Compute approximate input token count from the assembled prompt.
                val bosId = tokenizer.specialTokenId("<|startoftext|>")
                val imStartId = tokenizer.specialTokenId("<|im_start|>")
                val imEndId = tokenizer.specialTokenId("<|im_end|>")
                val truncated = userPrompt.take(config.maxInputChars)
                val promptIds: LongArray =
                    (
                        listOf(bosId.toLong(), imStartId.toLong()) +
                            tokenizer.encode("user\n" + config.instruction + truncated).map { it.toLong() } +
                            listOf(imEndId.toLong()) +
                            tokenizer.encode("\n").map { it.toLong() } +
                            listOf(imStartId.toLong()) +
                            tokenizer.encode("assistant\n").map { it.toLong() }
                    ).toLongArray()

                Report(
                    userPrompt = userPrompt,
                    encoderPath = resolvedEncoderPath,
                    decoderPath = resolvedDecoderPath,
                    tokenizerPath = resolvedTokenizerPath,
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
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogcatLoggingPort.warning(LOG_TAG, "Harness run failed", e)
            Report(
                userPrompt = userPrompt,
                encoderPath = resolvedEncoderPath,
                decoderPath = resolvedDecoderPath,
                tokenizerPath = resolvedTokenizerPath,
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
                failureDetail = "${e.javaClass.simpleName}: ${e.message}",
            )
        }
    }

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

    private fun sha256Prefix(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString(separator = "") { byte ->
            "%02x".format(byte)
        }.take(16)
    }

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
            "${file.name}:${file.length()}b:${sha256Prefix(file)}"
        }
    }

    private const val CONFIG_ASSET_PATH = "models/chat_title_generator/model_config.json"
}

/**
 * Harness-only [LoggingPort] that forwards straight to logcat (ENC-777).
 * The title-gen harness runs from debug/instrumentation entry points with no
 * Hilt graph, so there is no injected port to use; this bridge is the
 * harness's bootstrap adapter and the reason this file is excluded from
 * ForbiddenDirectAndroidLog in config/detekt/detekt.yml.
 */
internal object LogcatLoggingPort : LoggingPort {
    override fun debug(
        tag: String,
        message: String,
    ) {
        Log.d(tag, message)
    }

    override fun info(
        tag: String,
        message: String,
    ) {
        Log.i(tag, message)
    }

    override fun warning(
        tag: String,
        message: String,
    ) {
        Log.w(tag, message)
    }

    override fun warning(
        tag: String,
        message: String,
        throwable: Throwable,
    ) {
        Log.w(tag, message, throwable)
    }

    override fun error(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        Log.e(tag, message, throwable)
    }

    override fun recordExceptionalFailure(
        tag: String,
        message: String,
        throwable: Throwable,
    ) {
        Log.e(tag, message, throwable)
    }
}
