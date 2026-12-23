package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.LlmCapability
import com.google.ai.edge.litertlm.ModelInfo
import java.io.File
import java.util.concurrent.CancellationException as JavaCancellationException
import kotlinx.coroutines.CancellationException

internal typealias LiteRtEngineCreator = (
    modelPath: String,
    backend: Backend,
    visionBackend: Backend?,
    contextWindow: Int,
    cacheDir: String?,
) -> Engine

internal class LiteRtConversationFactory(
    private val externalFilesDirectory: ExternalFilesDirectoryPort,
    private val cache: ConversationSignatureCache,
    private val loggingPort: LoggingPort,
    private val memoryDiagnostics: MemoryDiagnostics,
    private val engineCreator: LiteRtEngineCreator,
) {
    fun ensureEngineInitialized(
        modelPath: String,
        contextWindow: Int,
        isMultimodal: Boolean,
    ) {
        if (cache.engine != null) return
        val cacheDir = cacheDirFor(modelPath)
        initializeEngine(modelPath, contextWindow, cacheDir, isMultimodal)
    }

    @OptIn(ExperimentalApi::class)
    fun initializeEngine(
        modelPath: String,
        contextWindow: Int,
        cacheDir: String?,
        isMultimodal: Boolean,
    ) {
        val backend = Backend.GPU()
        val visionBackend = if (isMultimodal) Backend.GPU() else null
        var candidate: Engine? = null

        try {
            val speculativeDecodingEnabled = supportsSpeculativeDecoding(modelPath)
            ExperimentalFlags.enableSpeculativeDecoding = speculativeDecodingEnabled
            ExperimentalFlags.enableBenchmark = true
            loggingPort.debug(
                TAG,
                "Initializing LiteRT text engine with GPU backend, contextWindow=$contextWindow " +
                    "speculativeDecodingEnabled=$speculativeDecodingEnabled benchmarkEnabled=true " +
                    "memoryBeforeInit=${memoryDiagnostics.snapshot()}",
            )

            candidate =
                engineCreator(
                    modelPath,
                    backend,
                    visionBackend,
                    contextWindow,
                    cacheDir,
                )

            candidate.initialize()

            cache.engine = candidate
            cache.activeBackendIsNpu = false

            loggingPort.debug(
                TAG,
                "LiteRT text engine initialized successfully with GPU backend " +
                    "(isNpu=${cache.activeBackendIsNpu}, speculativeDecodingEnabled=$speculativeDecodingEnabled) " +
                    "memoryAfterInit=${memoryDiagnostics.snapshot()}",
            )
        } catch (e: CancellationException) {
            abortEngineInitialization(candidate, e)
        } catch (e: JavaCancellationException) {
            abortEngineInitialization(candidate, e)
        } catch (t: Throwable) {
            loggingPort.warning(
                TAG,
                "LiteRT GPU backend failed during initialize() memoryAfterFailure=${memoryDiagnostics.snapshot()}",
                t,
            )
            closeCandidate(candidate, "error cleanup")
            throw IllegalStateException("Failed to initialize LiteRT text engine with GPU backend", t)
        } finally {
            ExperimentalFlags.enableSpeculativeDecoding = false
            ExperimentalFlags.enableBenchmark = false
        }
    }

    private fun abortEngineInitialization(
        candidate: Engine?,
        cause: Throwable,
    ): Nothing {
        loggingPort.info(TAG, "LiteRT GPU engine initialization cancelled by user")
        closeCandidate(candidate, "cancellation cleanup")
        throw cause
    }

    private fun closeCandidate(
        candidate: Engine?,
        reason: String,
    ) {
        try {
            candidate?.close()
        } catch (t: Throwable) {
            loggingPort.warning(TAG, "Failed to close engine during $reason", t)
        }
    }

    fun supportsSpeculativeDecoding(modelPath: String): Boolean =
        try {
            ModelInfo.from(modelPath).use { info ->
                (info as? LlmCapability)?.hasSpeculativeDecodingSupport() ?: false
            }
        } catch (t: Throwable) {
            loggingPort.debug(
                TAG,
                "Unable to read LiteRT speculative decoding capabilities for $modelPath\n${t.stackTraceToString()}",
            )
            false
        }

    fun closeConversation() {
        loggingPort.debug(TAG, "Closing LiteRT conversation memoryBeforeClose=${memoryDiagnostics.snapshot()}")
        cache.conversation?.close()
        cache.conversation = null
        cache.conversationPort = null
        cache.currentSignature = null
        cache.clearTransientToolResults()
        loggingPort.debug(TAG, "Closed LiteRT conversation memoryAfterClose=${memoryDiagnostics.snapshot()}")
    }

    fun closeEngine() {
        loggingPort.debug(TAG, "Closing LiteRT engine memoryBeforeClose=${memoryDiagnostics.snapshot()}")
        closeConversation()
        cache.engine?.close()
        cache.engine = null
        cache.resetAfterEngineClose()
        loggingPort.debug(TAG, "Closed LiteRT engine memoryAfterClose=${memoryDiagnostics.snapshot()}")
    }

    private fun cacheDirFor(modelPath: String): String? =
        if (modelPath.startsWith("/data/local/tmp")) {
            externalFilesDirectory.externalFilesDir()?.raw
        } else {
            null
        }

    companion object {
        private const val TAG = "ConversationManagerPort"
    }
}

internal fun resolveModelPath(
    externalFilesDirPath: String?,
    filename: String,
): String {
    val modelsDir = File(externalFilesDirPath, "models")
    return File(modelsDir, filename).absolutePath
}
