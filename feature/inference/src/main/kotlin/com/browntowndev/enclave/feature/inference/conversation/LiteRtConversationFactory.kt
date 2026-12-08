package com.browntowndev.enclave.feature.inference.conversation

import com.browntowndev.enclave.domain.port.inference.LoggingPort
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Capabilities
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import kotlinx.coroutines.CancellationException
import java.io.File
import java.util.concurrent.CancellationException as JavaCancellationException

internal typealias LiteRtEngineCreator = (
    modelPath: String,
    backend: Backend,
    visionBackend: Backend?,
    contextWindow: Int,
    cacheDir: String?,
) -> Engine

internal class LiteRtConversationFactory(
    private val externalFilesDir: () -> File?,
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

    fun supportsSpeculativeDecoding(modelPath: String): Boolean {
        var capabilities: Capabilities? = null
        return try {
            capabilities = Capabilities(modelPath)
            capabilities.hasSpeculativeDecodingSupport()
        } catch (t: Throwable) {
            loggingPort.debug(
                TAG,
                "Unable to read LiteRT speculative decoding capabilities for $modelPath\n${t.stackTraceToString()}",
            )
            false
        } finally {
            try {
                capabilities?.close()
            } catch (t: Throwable) {
                loggingPort.debug(TAG, "Failed to close LiteRT capabilities for $modelPath\n${t.stackTraceToString()}")
            }
        }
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
            externalFilesDir()?.absolutePath
        } else {
            null
        }

    companion object {
        private const val TAG = "ConversationManager"
    }
}

internal fun resolveModelPath(
    externalFilesDir: File?,
    filename: String,
): String {
    val modelsDir = File(externalFilesDir, "models")
    return File(modelsDir, filename).absolutePath
}
