package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import ai.onnxruntime.OrtEnvironment
import com.browntowndev.enclave.core.infrastructure.inference.titlegen.Lfm2BpeTokenizer
import com.browntowndev.enclave.core.infrastructure.inference.titlegen.TitleGenAssetConfig
import com.browntowndev.enclave.core.infrastructure.inference.titlegen.createSession
import com.browntowndev.enclave.core.infrastructure.inference.titlegen.runTitleGeneration
import com.browntowndev.enclave.core.logging.LoggingPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Executes LFM2 utility-ONNX text generation (title generation or compaction summarization)
 * on behalf of [Lfm2UtilityOnnxRunner].
 */
fun interface UtilityOnnxExecutionBackend {
    suspend fun generate(
        graphPath: String,
        tokenizerPath: String,
        configJson: String,
        userMessage: String,
    ): String?
}

internal data class UtilityOnnxExecutionOutcome(
    val text: String?,
    val warning: String?,
)

/**
 * Synchronous ONNX Runtime executor invoked inside the isolated `:utility_onnx` service process
 * (and in JVM tests via [InProcessUtilityOnnxBackend]).
 */
internal class DirectUtilityOnnxExecutor {
    private val lock = Any()
    private val configCache = mutableMapOf<String, TitleGenAssetConfig>()
    private var cachedTokenizerPath: String? = null
    private var cachedTokenizerLastModified: Long = -1L
    private var cachedTokenizer: Lfm2BpeTokenizer? = null

    fun execute(
        graphPath: String,
        tokenizerPath: String,
        configJson: String,
        userMessage: String,
    ): UtilityOnnxExecutionOutcome {
        if (userMessage.isBlank()) {
            return UtilityOnnxExecutionOutcome(text = null, warning = null)
        }
        return synchronized(lock) {
            try {
                val config = configCache.getOrPut(configJson) { TitleGenAssetConfig.parse(configJson) }
                val tokenizer = getTokenizerLocked(tokenizerPath)
                val collector = CollectingLoggingPort()
                val environment = OrtEnvironment.getEnvironment()
                val session = createSession(environment = environment, modelPath = graphPath)
                val generation =
                    try {
                        runTitleGeneration(
                            session = session,
                            tokenizer = tokenizer,
                            config = config,
                            userMessage = userMessage,
                            loggingPort = collector,
                        )
                    } finally {
                        session.close()
                    }
                val text = generation.rawDecode?.trim()?.takeIf { it.isNotBlank() }
                val warning =
                    collector.joinedWarnings()
                        ?: if (text == null && generation.failureDetail != null) {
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

    private class CollectingLoggingPort : LoggingPort {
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

        override fun warning(
            tag: String,
            message: String,
            throwable: Throwable,
        ) {
            warnings += "[$tag] $message (${throwable.javaClass.simpleName}: ${throwable.message})"
        }

        override fun error(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            warnings +=
                if (throwable != null) {
                    "[$tag] $message (${throwable.javaClass.simpleName}: ${throwable.message})"
                } else {
                    "[$tag] $message"
                }
        }

        override fun recordExceptionalFailure(
            tag: String,
            message: String,
            throwable: Throwable,
        ) {
            error(tag, message, throwable)
        }

        fun joinedWarnings(): String? = warnings.takeIf { it.isNotEmpty() }?.joinToString(separator = "; ")
    }
}

internal class InProcessUtilityOnnxBackend(
    private val loggingPort: LoggingPort,
    private val logTag: String,
) : UtilityOnnxExecutionBackend {
    private val executor = DirectUtilityOnnxExecutor()

    override suspend fun generate(
        graphPath: String,
        tokenizerPath: String,
        configJson: String,
        userMessage: String,
    ): String? =
        withContext(Dispatchers.IO) {
            val outcome =
                executor.execute(
                    graphPath = graphPath,
                    tokenizerPath = tokenizerPath,
                    configJson = configJson,
                    userMessage = userMessage,
                )
            if (outcome.warning != null) {
                loggingPort.warning(logTag, outcome.warning)
            }
            outcome.text
        }
}
