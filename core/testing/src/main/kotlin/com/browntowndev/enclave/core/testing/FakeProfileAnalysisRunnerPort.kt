package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.profile.ProfileAnalysisRunnerPort
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId

/** Configurable [ProfileAnalysisRunnerPort] fake (ENC-523). */
class FakeProfileAnalysisRunnerPort : ProfileAnalysisRunnerPort {
    var failure: Throwable? = null
    val runCalls = mutableListOf<Pair<String, ApiModelConfigurationId>>()

    override suspend fun runAnalysis(
        corpusRunId: String,
        configId: ApiModelConfigurationId,
        onProgress: suspend (current: Int, total: Int) -> Unit,
    ) {
        runCalls += corpusRunId to configId
        onProgress(1, 1)
        failure?.let { throw it }
    }
}
