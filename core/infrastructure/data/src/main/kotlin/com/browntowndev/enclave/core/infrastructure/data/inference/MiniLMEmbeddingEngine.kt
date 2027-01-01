package com.browntowndev.enclave.core.infrastructure.data.inference

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.os.Build
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.core.infrastructure.data.tokenizer.KotlinWordPieceTokenizer
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.error.EmbeddingModelNotReadyException
import com.browntowndev.enclave.domain.model.inference.UtilityOnnxRuntimeRequirements
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.LongBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

@Singleton
class MiniLMEmbeddingEngine
    @Inject
    constructor(
        private val utilityModelFilePort: UtilityModelFilePort,
    ) : EmbeddingEnginePort {
        /** Test seam for the ABI gate; production uses `Build.SUPPORTED_ABIS`. */
        internal constructor(
            utilityModelFilePort: UtilityModelFilePort,
            supportedAbisProvider: () -> List<String>,
        ) : this(utilityModelFilePort) {
            this.supportedAbisProvider = supportedAbisProvider
        }

        private var supportedAbisProvider: () -> List<String> = { Build.SUPPORTED_ABIS.toList() }

        private companion object {
            const val EMBEDDING_DIMENSION = 384
        }

        private val mutex = Mutex()
        private var env: OrtEnvironment? = null
        private var session: OrtSession? = null
        private var tokenizer: KotlinWordPieceTokenizer? = null

        private suspend fun ensureInitialized() =
            mutex.withLock {
                if (session != null) return@withLock

                // Unsupported ABI (e.g. x86_64 emulator): fail exactly like a
                // missing model so every caller keeps its existing fallback.
                val supportedAbis = supportedAbisProvider()
                if (!UtilityOnnxRuntimeRequirements.isSupportedAbi(supportedAbis)) {
                    throw EmbeddingModelNotReadyException(
                        "Utility ONNX unsupported on this ABI $supportedAbis",
                    )
                }

                val modelPath =
                    utilityModelFilePort.resolveUtilityModelPath(UtilityType.ONNX_MODEL)
                        ?: throw EmbeddingModelNotReadyException("ONNX model path not resolved")
                val vocabPath =
                    utilityModelFilePort.resolveUtilityModelPath(UtilityType.ONNX_VOCAB)
                        ?: throw EmbeddingModelNotReadyException("ONNX vocab path not resolved")

                val modelFile = File(modelPath.raw)
                val vocabFile = File(vocabPath.raw)

                if (!modelFile.exists() || !vocabFile.exists()) {
                    throw EmbeddingModelNotReadyException(
                        "ONNX model or vocab file missing: model=${modelFile.exists()}, vocab=${vocabFile.exists()}",
                    )
                }

                env = OrtEnvironment.getEnvironment()
                session = env?.createSession(modelPath.raw, OrtSession.SessionOptions())
                tokenizer = KotlinWordPieceTokenizer(vocabFile)
            }

        override suspend fun getEmbedding(text: String): FloatArray =
            withContext(Dispatchers.Default) {
                ensureInitialized()

                val tokenization = tokenizer?.tokenize(text) ?: throw IllegalStateException("Tokenizer not initialized")
                val env = env ?: throw IllegalStateException("ONNX Environment not initialized")
                val session = session ?: throw IllegalStateException("ONNX Session not initialized")

                runInference(env = env, session = session, tokenization = tokenization)
            }

        private fun runInference(
            env: OrtEnvironment,
            session: OrtSession,
            tokenization: KotlinWordPieceTokenizer.TokenizationResult,
        ): FloatArray {
            val shape = longArrayOf(1, 256)
            val inputIdsTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(tokenization.inputIds), shape)
            val attentionMaskTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(tokenization.attentionMask), shape)
            val tokenTypeIdsTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(tokenization.tokenTypeIds), shape)

            val inputs =
                mapOf(
                    "input_ids" to inputIdsTensor,
                    "attention_mask" to attentionMaskTensor,
                    "token_type_ids" to tokenTypeIdsTensor,
                )

            return session.run(inputs).use { result ->
                val outputTensor = result.get(0) as OnnxTensor
                val pooled = meanPool(floatBuffer = outputTensor.floatBuffer, attentionMask = tokenization.attentionMask)
                l2Normalize(pooled)
            }
        }

        /** Mean pooling over the rows the attention mask marks valid. */
        private fun meanPool(
            floatBuffer: java.nio.FloatBuffer,
            attentionMask: LongArray,
        ): FloatArray {
            val sums = FloatArray(EMBEDDING_DIMENSION) { 0.0f }
            var validTokenCount = 0
            for (i in 0 until 256) {
                if (attentionMask[i] == 1L) {
                    validTokenCount++
                    for (j in 0 until EMBEDDING_DIMENSION) {
                        sums[j] += floatBuffer.get(i * EMBEDDING_DIMENSION + j)
                    }
                }
            }
            averageRows(sums, validTokenCount)
            return sums
        }

        private fun averageRows(
            sums: FloatArray,
            validTokenCount: Int,
        ) {
            if (validTokenCount > 0) {
                for (j in 0 until EMBEDDING_DIMENSION) {
                    sums[j] /= validTokenCount.toFloat()
                }
            }
        }

        /** L2 normalization in place; a zero vector stays zero. */
        private fun l2Normalize(sums: FloatArray): FloatArray {
            var normSquare = 0.0f
            for (j in 0 until EMBEDDING_DIMENSION) {
                normSquare += sums[j] * sums[j]
            }
            val norm = sqrt(normSquare)
            if (norm > 0) {
                for (j in 0 until EMBEDDING_DIMENSION) {
                    sums[j] /= norm
                }
            }
            return sums
        }

        override suspend fun close() =
            mutex.withLock {
                session?.close()
                env?.close()
                session = null
                env = null
                tokenizer = null
            }
    }
