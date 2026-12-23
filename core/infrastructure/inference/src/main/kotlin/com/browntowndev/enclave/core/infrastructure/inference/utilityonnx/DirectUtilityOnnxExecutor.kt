package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import ai.onnxruntime.OrtEnvironment
import com.browntowndev.enclave.core.infrastructure.inference.titlegen.Lfm2BpeTokenizer
import com.browntowndev.enclave.core.infrastructure.inference.titlegen.TitleGenAssetConfig
import com.browntowndev.enclave.core.infrastructure.inference.titlegen.TitleGenerationInputs
import com.browntowndev.enclave.core.infrastructure.inference.titlegen.createSession
import com.browntowndev.enclave.core.infrastructure.inference.titlegen.runTitleGeneration
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import java.io.File

internal data class UtilityOnnxExecutionOutcome(
    val text: String?,
    val warning: String?,
)

/**
 * Synchronous ONNX Runtime executor invoked inside the isolated `:utility_onnx` service process
 * (and in JVM tests via `InProcessUtilityOnnxBackend`).
 *
 * Expects [UtilityOnnxGenerationRequest.userMessage] to be pre-truncated by [Lfm2UtilityOnnxRunner]
 * and returns raw decoded output without re-truncating or trimming.
 */
internal class DirectUtilityOnnxExecutor {
    private val lock = Any()
    private val configCache = mutableMapOf<String, TitleGenAssetConfig>()
    private var cachedTokenizerPath: String? = null
    private var cachedTokenizerLastModified: Long = -1L
    private var cachedTokenizer: Lfm2BpeTokenizer? = null

    fun execute(
        request: UtilityOnnxGenerationRequest,
        isCancelled: () -> Boolean = { false },
    ): UtilityOnnxExecutionOutcome {
        if (request.userMessage.isBlank() || isCancelled()) {
            return UtilityOnnxExecutionOutcome(text = null, warning = null)
        }
        return synchronized(lock) {
            try {
                val config = configCache.getOrPut(request.configJson) { TitleGenAssetConfig.parse(request.configJson) }
                val tokenizer = getTokenizerLocked(request.tokenizerPath)
                val collector = CollectingLocalLoggingPort()
                val environment = OrtEnvironment.getEnvironment()
                val session = createSession(environment = environment, modelPath = request.graphPath)
                val generation =
                    try {
                        runTitleGeneration(
                            inputs =
                                TitleGenerationInputs(
                                    session = session,
                                    tokenizer = tokenizer,
                                    config = config,
                                ),
                            userMessage = request.userMessage,
                            loggingPort = collector,
                            isCancelled = isCancelled,
                        )
                    } finally {
                        session.close()
                    }
                val text = if (isCancelled()) null else generation.rawDecode
                val warning =
                    collector.joinedWarnings()
                        ?: if (!isCancelled() && generation.rawDecode.isNullOrBlank() && generation.failureDetail != null) {
                            "Utility ONNX ${generation.failureStage ?: "run"}: ${generation.failureDetail}"
                        } else {
                            null
                        }
                UtilityOnnxExecutionOutcome(text = text, warning = warning)
            } catch (e: LinkageError) {
                UtilityOnnxExecutionOutcome(
                    text = null,
                    warning = "Utility ONNX generation failed: ${e.javaClass.simpleName}: ${e.message}",
                )
            } catch (e: Exception) {
                UtilityOnnxExecutionOutcome(
                    text = null,
                    warning = "Utility ONNX generation failed: ${e.javaClass.simpleName}: ${e.message}",
                )
            }
        }
    }

    private fun getTokenizerLocked(tokenizerPath: String): Lfm2BpeTokenizer {
        val file = File(tokenizerPath)
        val lastModified = file.lastModified()
        val existing = cachedTokenizer
        if (existing != null && cachedTokenizerPath == tokenizerPath && cachedTokenizerLastModified == lastModified) {
            return existing
        }
        return Lfm2BpeTokenizer.fromTokenizerJson(file.readText()).also { loaded ->
            cachedTokenizer = loaded
            cachedTokenizerPath = tokenizerPath
            cachedTokenizerLastModified = lastModified
        }
    }

    private class CollectingLocalLoggingPort : LocalLoggingPort {
        private val warnings = mutableListOf<String>()

        override fun debug(
            tag: String,
            message: String,
        ) = Unit

        override fun info(
            tag: String,
            message: String,
        ) = Unit

        override fun warning(
            tag: String,
            message: String,
        ) {
            warnings += "[$tag] $message"
        }

        override fun error(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            val detail = throwable?.let { " (${it.javaClass.simpleName}: ${it.message})" }.orEmpty()
            warnings += "[$tag] $message$detail"
        }

        fun joinedWarnings(): String? = warnings.takeIf { it.isNotEmpty() }?.joinToString(separator = "; ")
    }
}
