package com.browntowndev.enclave.core.infrastructure.inference.llama

import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.GenerationEvent
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.LlamaModelConfig
import com.browntowndev.enclave.application.port.inference.LlamaEnginePort
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import com.browntowndev.enclave.domain.model.chat.ChatMessage as DomainChatMessage

/**
 * JNI-backed implementation of LlamaEnginePort.
 * Uses JNI to interact with native llama.cpp library.
 *
 * IMPORTANT: llama.cpp is NOT thread-safe. All llama operations must run on a single thread.
 * We use a dedicated single-thread executor to ensure thread safety.
 */
@Singleton
@Suppress("TooManyFunctions")
open class JniLlamaEngine
    @Inject
    constructor(
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        private val loggingPort: LoggingPort,
    ) : LlamaEnginePort {
        companion object {
            private const val TAG = "JniLlamaEngine"
            private const val UNLOAD_TIMEOUT_SECONDS = 30L
            private const val GENERATION_IDLE_TIMEOUT_MS = 10_000L
            private const val GENERATION_IDLE_POLL_MS = 25L
            private const val LIBRARY_LLAMA_JNI = "llama-jni"

            private var libraryLoadFailure: Throwable? = null

            private val libraryLoadLogged = AtomicBoolean(false)

            init {
                // Single NEON build for every device (ENC-629). Catch Throwable
                // so JVM unit tests (no native library on the classpath) can
                // still instantiate the engine. The outcome is logged once by
                // the first instance (ENC-777): companion init has no port.
                try {
                    System.loadLibrary(LIBRARY_LLAMA_JNI)
                } catch (e: Throwable) {
                    libraryLoadFailure = e
                }
            }
        }

        init {
            if (libraryLoadLogged.compareAndSet(false, true)) {
                val failure = libraryLoadFailure
                if (failure != null) {
                    loggingPort.error(TAG, "Failed to load llama-jni library: $LIBRARY_LLAMA_JNI", failure)
                } else {
                    loggingPort.info(TAG, "Loaded llama-jni library: $LIBRARY_LLAMA_JNI")
                }
            }
        }

        private val llamaExecutor =
            Executors.newSingleThreadExecutor { r ->
                Thread(r, "llama-thread").apply { isDaemon = true }
            }

        internal val modelLifecycle =
            LlamaModelLifecycle(
                getContextSize = { getContextSizeForCompression() },
                getContextUsage = { getContextUsageForCompression() },
                compressContext = { seqId, factor -> nativeCompressContext(seqId, factor) },
                getState = { nativeGetState() },
                setState = { nativeSetState(it) },
                loggingPort = loggingPort,
            )

        // `generating` ownership (ENC-648): set true only by the CAS at generation
        // start; cleared only by (a) the finally block of the executor-submitted
        // generation task on the llama thread, after startCompletion returns or
        // throws, or (b) unloadInternal after nativeUnloadModel. The RejectedExecution
        // catch in the generate flows is the no-task-submitted case of (a). Callbacks,
        // stopGeneration, awaitClose and timeout/error catches never clear it, so a
        // new generation / reset / unload cannot race the still-unwinding native
        // task. Because (a) runs after startCompletion returns, any history append
        // made by onGenerationComplete (invoked from within startCompletion on the
        // llama thread) happens-before the flag clears, which awaitGenerationIdle
        // relies on. Some native error paths ThrowNew and return without invoking
        // onComplete/onError, so callback-only clearing would leak the flag.
        private val generating = AtomicBoolean(false)

        private val historyLock = Any()
        private val history = mutableListOf<ChatMessage>()

        internal fun historySnapshot(): List<ChatMessage> = synchronized(historyLock) { history.toList() }

        private fun appendHistory(message: ChatMessage) {
            synchronized(historyLock) { history += message }
        }

        private fun replaceHistory(messages: List<ChatMessage>) {
            synchronized(historyLock) {
                history.clear()
                history.addAll(messages)
            }
        }

        /**
         * Signals native stop directly on the calling thread. Safe cross-thread:
         * nativeStopCompletion (llama-jni.cpp ~L1617) only flips the `g_generating`
         * atomic, which the startCompletion token loop checks every token; per the
         * comment at startCompletion (~L704) it must NOT take `g_mutex`. It must
         * therefore never be submitted to the single-threaded [llamaExecutor], where
         * it would queue behind the running completion. The catch keeps callers safe
         * when the native library is unavailable (JVM unit tests).
         */
        private fun signalStopSafely(reason: String) {
            try {
                stopNativeCompletion()
            } catch (t: Throwable) {
                loggingPort.warning(TAG, "Failed to signal native stop ($reason): ${t.message}")
            }
        }

        private suspend fun awaitGenerationIdle(reason: String) {
            if (!generating.get()) return
            signalStopSafely(reason)
            var waitedMs = 0L
            while (generating.get()) {
                if (waitedMs >= GENERATION_IDLE_TIMEOUT_MS) {
                    loggingPort.warning(
                        TAG,
                        "Timed out waiting for generation idle ($reason) after ${waitedMs}ms; " +
                            "native task may still be unwinding and will clear generating when it ends",
                    )
                    return
                }
                delay(GENERATION_IDLE_POLL_MS)
                waitedMs += GENERATION_IDLE_POLL_MS
            }
        }

        override suspend fun initialize(config: LlamaModelConfig) =
            withContext(ioDispatcher) {
                loggingPort.info(TAG, "Initializing llama model: ${config.modelPath}")
                @Suppress("MaxLineLength")
                loggingPort.info(
                    TAG,
                    "  contextWindow=${config.sampling.contextWindow}, maxTokens=${config.sampling.maxTokens}, batchSize=${config.sampling.batchSize}",
                )

                if (modelLifecycle.loaded.get()) {
                    loggingPort.info(TAG, "Unloading previous model")
                    awaitGenerationIdle("initialize")
                    unloadInternal()
                }

                val startTime = System.currentTimeMillis()
                val future =
                    llamaExecutor.submit<Boolean> {
                        nativeLoadModel(
                            modelPath = config.modelPath,
                            mmprojPath = config.mmprojPath,
                            contextSize = config.sampling.contextWindow,
                            batchSize = config.sampling.batchSize,
                        )
                    }
                val ok: Boolean = future.get()
                val loadTime = System.currentTimeMillis() - startTime
                loggingPort.info(TAG, "Model loaded in ${loadTime}ms, success=$ok")
                check(ok) { "Failed to load GGUF model: ${config.modelPath}" }

                modelLifecycle.currentConfig = config
                modelLifecycle.loaded.set(true)
                replaceHistory(listOf(ChatMessage(ChatRole.SYSTEM, config.systemPrompt)))
            }

        override suspend fun startConversation(systemPrompt: String?) =
            withContext(ioDispatcher) {
                check(modelLifecycle.loaded.get()) { "Engine not initialized" }

                val prompt =
                    systemPrompt ?: modelLifecycle.currentConfig?.systemPrompt
                        ?: "You are a helpful assistant."

                replaceHistory(listOf(ChatMessage(ChatRole.SYSTEM, prompt)))
            }

        override suspend fun appendMessage(message: DomainChatMessage) =
            withContext(ioDispatcher) {
                check(modelLifecycle.loaded.get()) { "Engine not initialized" }
                appendHistory(
                    ChatMessage(
                        role = ChatRole.fromDomainRole(message.role),
                        content = message.content,
                    ),
                )
            }

        override suspend fun setHistory(messages: List<DomainChatMessage>) =
            withContext(ioDispatcher) {
                check(modelLifecycle.loaded.get()) { "Engine not initialized" }
                val systemPrompt =
                    modelLifecycle.currentConfig?.systemPrompt ?: "You are a helpful assistant."
                val newHistory = mutableListOf(ChatMessage(ChatRole.SYSTEM, systemPrompt))
                messages.forEach { domainMsg ->
                    newHistory +=
                        ChatMessage(
                            role = ChatRole.fromDomainRole(domainMsg.role),
                            content = domainMsg.content,
                        )
                }
                replaceHistory(newHistory)
            }

        override fun generate(): Flow<GenerationEvent> =
            callbackFlow {
                loggingPort.info(TAG, "Starting generation...")
                check(modelLifecycle.loaded.get()) { "Engine not initialized" }
                check(generating.compareAndSet(false, true)) { "Generation already in progress" }

                val cfg = requireNotNull(modelLifecycle.currentConfig) { "Missing config" }
                val params = LlamaGenerationOptionsMapper.resolveFromSampling(cfg.sampling)
                val (roles, contents) =
                    LlamaGenerationSession.buildNativeMessages(historySnapshot())
                loggingPort.info(
                    TAG,
                    @Suppress("MaxLineLength")
                    "Generation config: temp=${params.temperature}, topK=${params.topK}, topP=${params.topP}, maxTokens=${params.maxTokens}",
                )
                loggingPort.info(TAG, "Starting completion with reasoning_budget=${params.reasoningBudget}")
                loggingPort.info(TAG, "Penalties: freq=${params.penaltyFreq}, present=${params.penaltyPresent}")
                loggingPort.info(TAG, "Generation timeout: ${params.timeoutSeconds} seconds")

                val callback =
                    LlamaGenerationSession.createTokenCallback(
                        loggingPort = loggingPort,
                        emit = { event ->
                            trySend(event).also { result ->
                                if (result.isFailure) {
                                    loggingPort.warning(TAG, "Dropped generation event (${event::class.simpleName}): $result")
                                }
                            }
                        },
                        onGenerationComplete = { promptTokens, generatedTokens, fullText ->
                            modelLifecycle.recordGenerationComplete(promptTokens, generatedTokens)
                            modelLifecycle.checkAndCompressContext()
                            appendHistory(ChatMessage(ChatRole.ASSISTANT, fullText))
                        },
                        onTerminal = {
                            close()
                        },
                    )

                try {
                    val future =
                        llamaExecutor.submit<Unit> {
                            try {
                                startCompletion(
                                    roles = roles,
                                    contents = contents,
                                    imagePaths = emptyArray(),
                                    temperature = params.temperature,
                                    topK = params.topK,
                                    topP = params.topP,
                                    minP = params.minP,
                                    maxTokens = params.maxTokens,
                                    repeatPenalty = cfg.sampling.repeatPenalty,
                                    penaltyFreq = params.penaltyFreq,
                                    penaltyPresent = params.penaltyPresent,
                                    reasoningBudget = params.reasoningBudget,
                                    continuation = false,
                                    prevMessageCount = 0,
                                    callback = callback,
                                )
                            } finally {
                                generating.set(false)
                            }
                        }
                    future.get(params.timeoutSeconds, TimeUnit.SECONDS)
                } catch (e: TimeoutException) {
                    signalStopSafely("generate timeout/error")
                    loggingPort.warning(
                        TAG,
                        "Generation timed out; native task may still be unwinding and " +
                            "will clear generating in its finally block when it ends",
                    )
                    loggingPort.error(TAG, "Error during generation", e)
                    trySend(GenerationEvent.Error(e))
                    close(e)
                } catch (e: RejectedExecutionException) {
                    signalStopSafely("generate timeout/error")
                    generating.set(false)
                    loggingPort.error(TAG, "Error during generation", e)
                    trySend(GenerationEvent.Error(e))
                    close(e)
                } catch (e: Exception) {
                    signalStopSafely("generate timeout/error")
                    loggingPort.error(TAG, "Error during generation", e)
                    trySend(GenerationEvent.Error(e))
                    close(e)
                }

                awaitClose {
                    signalStopSafely("generate awaitClose")
                }
            }.buffer(Channel.UNLIMITED).flowOn(Dispatchers.IO)

        override fun generateWithOptions(
            options: GenerationOptions,
            continuation: Boolean,
            prevMessageCount: Int,
        ): Flow<GenerationEvent> =
            callbackFlow {
                loggingPort.info(TAG, "Starting generation with options: reasoningBudget=${options.reasoningBudget}")
                check(modelLifecycle.loaded.get()) { "Engine not initialized" }
                check(generating.compareAndSet(false, true)) { "Generation already in progress" }

                val cfg = requireNotNull(modelLifecycle.currentConfig) { "Missing config" }
                val params = LlamaGenerationOptionsMapper.resolveFromOptions(options, cfg)
                val (roles, contents) =
                    LlamaGenerationSession.buildNativeMessages(
                        history = historySnapshot(),
                        systemPromptOverride = options.systemPrompt,
                        mediaMarkerCount = options.imageUris.size,
                    )

                @Suppress("MaxLineLength")
                loggingPort.info(
                    TAG,
                    "Generation with options: reasoningBudget=${params.reasoningBudget}, penaltyFreq=${params.penaltyFreq}, penaltyPresent=${params.penaltyPresent}, timeout=${params.timeoutSeconds}, temp=${params.temperature}",
                )

                val callback =
                    LlamaGenerationSession.createTokenCallback(
                        loggingPort = loggingPort,
                        emit = { event ->
                            trySend(event).also { result ->
                                if (result.isFailure) {
                                    loggingPort.warning(TAG, "Dropped generation event (${event::class.simpleName}): $result")
                                }
                            }
                        },
                        onGenerationComplete = { promptTokens, generatedTokens, fullText ->
                            modelLifecycle.recordGenerationComplete(promptTokens, generatedTokens)
                            modelLifecycle.checkAndCompressContext()
                            appendHistory(ChatMessage(ChatRole.ASSISTANT, fullText))
                        },
                        onTerminal = {
                            close()
                        },
                    )

                try {
                    val future =
                        llamaExecutor.submit<Unit> {
                            try {
                                startCompletion(
                                    roles = roles,
                                    contents = contents,
                                    imagePaths = options.imageUris.toTypedArray(),
                                    temperature = params.temperature,
                                    topK = params.topK,
                                    topP = params.topP,
                                    minP = params.minP,
                                    maxTokens = params.maxTokens,
                                    repeatPenalty = cfg.sampling.repeatPenalty,
                                    penaltyFreq = params.penaltyFreq,
                                    penaltyPresent = params.penaltyPresent,
                                    reasoningBudget = params.reasoningBudget,
                                    continuation = continuation,
                                    prevMessageCount = prevMessageCount,
                                    callback = callback,
                                )
                            } finally {
                                generating.set(false)
                            }
                        }
                    future.get(params.timeoutSeconds, TimeUnit.SECONDS)
                } catch (e: TimeoutException) {
                    signalStopSafely("generate timeout/error")
                    loggingPort.warning(
                        TAG,
                        "Generation timed out; native task may still be unwinding and " +
                            "will clear generating in its finally block when it ends",
                    )
                    loggingPort.error(TAG, "Error during generation", e)
                    trySend(GenerationEvent.Error(e))
                    close(e)
                } catch (e: RejectedExecutionException) {
                    signalStopSafely("generate timeout/error")
                    generating.set(false)
                    loggingPort.error(TAG, "Error during generation", e)
                    trySend(GenerationEvent.Error(e))
                    close(e)
                } catch (e: Exception) {
                    signalStopSafely("generate timeout/error")
                    loggingPort.error(TAG, "Error during generation", e)
                    trySend(GenerationEvent.Error(e))
                    close(e)
                }

                awaitClose {
                    signalStopSafely("generate awaitClose")
                }
            }.buffer(Channel.UNLIMITED).flowOn(Dispatchers.IO)

        override suspend fun stopGeneration() =
            withContext(ioDispatcher) {
                // Signal only: the submitted generation task clears generating in
                // its finally block when the native loop actually unwinds.
                if (generating.get()) {
                    signalStopSafely("stopGeneration")
                }
            }

        override suspend fun resetConversation(systemPrompt: String?) =
            withContext(ioDispatcher) {
                check(modelLifecycle.loaded.get()) { "Engine not initialized" }
                awaitGenerationIdle("resetConversation")
                replaceHistory(
                    listOf(
                        ChatMessage(
                            ChatRole.SYSTEM,
                            systemPrompt
                                ?: modelLifecycle.currentConfig?.systemPrompt
                                ?: "You are a helpful assistant.",
                        ),
                    ),
                )
                llamaExecutor
                    .submit<Unit> {
                        clearNativeKvCache()
                    }.get(10, TimeUnit.SECONDS)
            }

        override suspend fun unload(): Unit =
            withContext(ioDispatcher) {
                awaitGenerationIdle("unload")

                llamaExecutor
                    .submit {
                        unloadInternal()
                        Unit
                    }.get(UNLOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            }

        override fun isLoaded(): Boolean = modelLifecycle.loaded.get()

        override suspend fun contextUsage(): Int = withContext(ioDispatcher) { modelLifecycle.readContextUsage() }

        private fun unloadInternal() {
            signalStopSafely("unloadInternal")
            unloadNativeModel()
            synchronized(historyLock) { history.clear() }
            modelLifecycle.clearAfterUnload()
            generating.set(false)
        }

        internal open fun getContextSizeForCompression(): Int = nativeGetContextSize()

        internal open fun getContextUsageForCompression(): Int = nativeGetContextUsage()

        internal fun applyCompressionForContext(factor: Int): Boolean = modelLifecycle.applyCompression(factor)

        private external fun nativeLoadModel(
            modelPath: String,
            mmprojPath: String?,
            contextSize: Int,
            batchSize: Int,
        ): Boolean

        private external fun nativeUnloadModel()

        private external fun nativeClearKvCache()

        @Suppress("LongParameterList")
        internal open fun startCompletion(
            roles: Array<String>,
            contents: Array<String>,
            imagePaths: Array<String>,
            temperature: Float,
            topK: Int,
            topP: Float,
            minP: Float,
            maxTokens: Int,
            repeatPenalty: Float,
            penaltyFreq: Float,
            penaltyPresent: Float,
            reasoningBudget: Int,
            callback: NativeTokenCallback,
            continuation: Boolean = false,
            prevMessageCount: Int = 0,
        ) {
            nativeStartCompletion(
                roles,
                contents,
                imagePaths,
                temperature,
                topK,
                topP,
                minP,
                maxTokens,
                repeatPenalty,
                penaltyFreq,
                penaltyPresent,
                reasoningBudget,
                continuation,
                prevMessageCount,
                callback,
            )
        }

        internal open fun stopNativeCompletion() {
            nativeStopCompletion()
        }

        internal open fun clearNativeKvCache() {
            nativeClearKvCache()
        }

        internal open fun unloadNativeModel() {
            nativeUnloadModel()
        }

        @Suppress("LongParameterList")
        private external fun nativeStartCompletion(
            roles: Array<String>,
            contents: Array<String>,
            imagePaths: Array<String>,
            temperature: Float,
            topK: Int,
            topP: Float,
            minP: Float,
            maxTokens: Int,
            repeatPenalty: Float,
            penaltyFreq: Float,
            penaltyPresent: Float,
            reasoningBudget: Int,
            continuation: Boolean,
            prevMessageCount: Int,
            callback: NativeTokenCallback,
        )

        private external fun nativeStopCompletion()

        private external fun nativeGetContextSize(): Int

        private external fun nativeGetContextUsage(): Int

        private external fun nativeCompressContext(
            seqId: Int,
            factor: Int,
        ): Boolean

        @Suppress("UnusedPrivateMember")
        private external fun nativeGetStateSize(): Int

        private external fun nativeGetState(): ByteArray?

        private external fun nativeSetState(state: ByteArray): Boolean
    }

/**
 * Callback interface for native token streaming.
 */
interface NativeTokenCallback {
    fun onToken(token: String)

    fun onComplete(
        promptTokens: Int,
        generatedTokens: Int,
        prefixReusedTokens: Int,
    )

    fun onError(message: String)
}
