package com.browntowndev.enclave.core.infrastructure.inference.compaction

import com.browntowndev.enclave.application.port.inference.CompactionSummarizerPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.Lfm2UtilityOnnxRunner
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityModelAssets
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityOnnxExecutionBackend
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityOnnxLoadCoordinator
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OnnxCompactionSummarizer
    @Inject
    constructor(
        assets: UtilityModelAssets,
        utilityModelFilePort: UtilityModelFilePort,
        loadCoordinator: UtilityOnnxLoadCoordinator,
        backend: UtilityOnnxExecutionBackend,
        loggingPort: LoggingPort,
    ) : CompactionSummarizerPort {
        private val runner =
            Lfm2UtilityOnnxRunner(
                assets = assets,
                utilityModelFilePort = utilityModelFilePort,
                loadCoordinator = loadCoordinator,
                backend = backend,
                loggingPort = loggingPort,
                logTag = TAG,
            )

        override suspend fun isModelInstalled(): Boolean = runner.isModelInstalled()

        override suspend fun summarize(prompt: String): String? =
            runner.generate(configAssetPath = CONFIG_ASSET_PATH, userMessage = prompt)

        private companion object {
            private const val TAG = "OnnxCompactionSum"
            private const val CONFIG_ASSET_PATH = "models/compaction_summarizer/model_config.json"
        }
    }
