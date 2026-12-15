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

    /**
     * Sole owner of utility-ONNX input/output normalization across the IPC boundary:
     * truncates [userMessage] to `max_input_chars` before dispatch and trims/filters
     * blank output after [UtilityOnnxExecutionBackend.generate] returns.
     */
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
                    val request =
                        UtilityOnnxGenerationRequest(
                            graphPath = artifacts.graphPath,
                            tokenizerPath = artifacts.tokenizerPath,
                            configJson = cachedConfig.rawJson,
                            userMessage = userMessage.take(cachedConfig.parsed.maxInputChars),
                            timeoutMs = computeUtilityOnnxTimeoutMs(cachedConfig.parsed),
                        )
                    backend.generate(request)?.trim()?.takeIf { it.isNotBlank() }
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

private const val BASE_TIMEOUT_MS = 30_000L
private const val MS_PER_OUTPUT_TOKEN = 250L
private const val MS_PER_THOUSAND_INPUT_CHARS = 1_500L
private const val CHARS_PER_THOUSAND = 1_000
private const val MIN_TIMEOUT_MS = 30_000L
private const val MAX_TIMEOUT_MS = 300_000L

/**
 * Derives an IPC timeout budget from the utility workload's configured input and output bounds
 * (ENC-870): ~37.5s for short title generation vs. ~4.4 min for 28k-char / 768-token compaction.
 */
internal fun computeUtilityOnnxTimeoutMs(config: TitleGenAssetConfig): Long {
    val estimated =
        BASE_TIMEOUT_MS +
            config.maxOutputTokens.coerceAtLeast(1) * MS_PER_OUTPUT_TOKEN +
            (config.maxInputChars.coerceAtLeast(0) / CHARS_PER_THOUSAND) * MS_PER_THOUSAND_INPUT_CHARS
    return estimated.coerceIn(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS)
}
