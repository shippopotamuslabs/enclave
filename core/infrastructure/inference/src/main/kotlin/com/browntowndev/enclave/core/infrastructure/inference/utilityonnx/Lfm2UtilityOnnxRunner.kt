package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import ai.onnxruntime.OrtEnvironment
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.core.infrastructure.inference.titlegen.Lfm2BpeTokenizer
import com.browntowndev.enclave.core.infrastructure.inference.titlegen.TitleGenAssetConfig
import com.browntowndev.enclave.core.infrastructure.inference.titlegen.createSession
import com.browntowndev.enclave.core.infrastructure.inference.titlegen.runTitleGeneration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

internal class Lfm2UtilityOnnxRunner(
    private val assets: UtilityModelAssets,
    private val utilityModelFilePort: UtilityModelFilePort,
    private val loadCoordinator: UtilityOnnxLoadCoordinator,
    private val loggingPort: LoggingPort,
    private val logTag: String,
) {
    private val cacheMutex = Mutex()

    @Volatile
    private var cachedTokenizer: Lfm2BpeTokenizer? = null

    private val configCache = mutableMapOf<String, TitleGenAssetConfig>()

    suspend fun isModelInstalled(): Boolean = resolveLfm2UtilityArtifacts(utilityModelFilePort) != null

    suspend fun generate(
        configAssetPath: String,
        userMessage: String,
    ): String? =
        withContext(Dispatchers.IO) {
            if (userMessage.isBlank()) return@withContext null
            loadCoordinator.withExclusiveLoad {
                try {
                    val artifacts = resolveLfm2UtilityArtifacts(utilityModelFilePort) ?: return@withExclusiveLoad null
                    val config = getConfig(configAssetPath)
                    val tokenizer = getTokenizer(artifacts.tokenizerPath)
                    val environment = OrtEnvironment.getEnvironment()
                    val session = createSession(environment = environment, modelPath = artifacts.graphPath)
                    try {
                        val result =
                            runTitleGeneration(
                                session = session,
                                tokenizer = tokenizer,
                                config = config,
                                userMessage = userMessage,
                                loggingPort = loggingPort,
                            )
                        result.rawDecode?.trim()?.takeIf { it.isNotBlank() }
                    } finally {
                        session.close()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LinkageError) {
                    // Broken utility lane (e.g. native library failed to load, ENC-870):
                    // degrade silently like any other failure, never fail the chat turn.
                    loggingPort.warning(logTag, "Utility ONNX generation failed", e)
                    null
                } catch (e: Exception) {
                    loggingPort.warning(logTag, "Utility ONNX generation failed", e)
                    null
                }
            }
        }

    private suspend fun getConfig(configAssetPath: String): TitleGenAssetConfig =
        configCache[configAssetPath]
            ?: cacheMutex.withLock {
                configCache[configAssetPath]
                    ?: TitleGenAssetConfig.parse(assets.readText(configAssetPath))
                        .also { configCache[configAssetPath] = it }
            }

    private suspend fun getTokenizer(tokenizerPath: String): Lfm2BpeTokenizer =
        cachedTokenizer ?: cacheMutex.withLock {
            cachedTokenizer ?: Lfm2BpeTokenizer.fromTokenizerJson(File(tokenizerPath).readText())
                .also { cachedTokenizer = it }
        }
}
