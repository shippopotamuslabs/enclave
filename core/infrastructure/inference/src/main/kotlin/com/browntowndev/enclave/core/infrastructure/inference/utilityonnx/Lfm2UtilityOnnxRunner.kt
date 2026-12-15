package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.core.infrastructure.inference.titlegen.TitleGenAssetConfig
import com.browntowndev.enclave.core.logging.LoggingPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class Lfm2UtilityOnnxRunner(
    private val assets: UtilityModelAssets,
    private val utilityModelFilePort: UtilityModelFilePort,
    private val loadCoordinator: UtilityOnnxLoadCoordinator,
    private val backend: UtilityOnnxExecutionBackend,
    private val loggingPort: LoggingPort,
    private val logTag: String,
) {
    private val cacheMutex = Mutex()
    private val configCache = mutableMapOf<String, CachedConfig>()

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
                    val cachedConfig = getConfig(configAssetPath)
                    val truncatedMessage = userMessage.take(cachedConfig.parsed.maxInputChars)
                    backend
                        .generate(
                            graphPath = artifacts.graphPath,
                            tokenizerPath = artifacts.tokenizerPath,
                            configJson = cachedConfig.rawJson,
                            userMessage = truncatedMessage,
                        )?.trim()
                        ?.takeIf { it.isNotBlank() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LinkageError) {
                    // Broken utility lane (e.g. native library failed to load, ENC-870):
                    // degrade silently like any other failure, never fail the chat turn.
                    degrade(e)
                } catch (e: Exception) {
                    degrade(e)
                }
            }
        }

    private fun degrade(e: Throwable): String? {
        loggingPort.warning(logTag, "Utility ONNX generation failed", e)
        return null
    }

    private suspend fun getConfig(configAssetPath: String): CachedConfig =
        configCache[configAssetPath]
            ?: cacheMutex.withLock {
                configCache[configAssetPath]
                    ?: run {
                        val rawJson = assets.readText(configAssetPath)
                        CachedConfig(
                            rawJson = rawJson,
                            parsed = TitleGenAssetConfig.parse(rawJson),
                        ).also { configCache[configAssetPath] = it }
                    }
            }

    private data class CachedConfig(
        val rawJson: String,
        val parsed: TitleGenAssetConfig,
    )
}
