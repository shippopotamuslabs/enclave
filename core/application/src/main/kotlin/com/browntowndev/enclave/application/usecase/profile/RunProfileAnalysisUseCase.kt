package com.browntowndev.enclave.application.usecase.profile

import com.browntowndev.enclave.application.port.profile.ProfileAnalysisRunnerPort
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import javax.inject.Inject

/** Application entry point for profile corpus analysis runs (ENC-523). */
class RunProfileAnalysisUseCase
    @Inject
    constructor(
        private val runner: ProfileAnalysisRunnerPort,
    ) {
        suspend operator fun invoke(
            corpusRunId: String,
            configId: ApiModelConfigurationId,
            onProgress: suspend (current: Int, total: Int) -> Unit = { _, _ -> },
        ) = runner.runAnalysis(corpusRunId, configId, onProgress)
    }
