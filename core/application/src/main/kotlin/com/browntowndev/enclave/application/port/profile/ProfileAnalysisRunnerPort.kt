package com.browntowndev.enclave.application.port.profile

import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId

/**
 * Runs a profile-corpus analysis (ENC-523). The infrastructure
 * adapter owns corpus/findings persistence and the analysis loop;
 * driving workers call the application use case wrapping this port.
 */
interface ProfileAnalysisRunnerPort {
    suspend fun runAnalysis(
        corpusRunId: String,
        configId: ApiModelConfigurationId,
        onProgress: suspend (current: Int, total: Int) -> Unit = { _, _ -> },
    )
}
