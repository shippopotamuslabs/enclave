package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.profile.ClearProfileCorpusUseCase
import com.browntowndev.enclave.application.usecase.profile.GetLatestProfileSynthesisUseCase
import com.browntowndev.enclave.application.usecase.profile.ObserveApiModelConfigurationsUseCase
import com.browntowndev.enclave.application.usecase.profile.ObserveProfileAnalysisProgressUseCase
import com.browntowndev.enclave.application.usecase.profile.PrepareProfileCorpusUseCase
import com.browntowndev.enclave.application.usecase.profile.SavePsychProfileUseCase
import com.browntowndev.enclave.application.usecase.profile.StartProfileAnalysisUseCase
import javax.inject.Inject

/**
 * Profile corpus use cases for [ProfileBuilderViewModel]. Grouped so the
 * ViewModel stays under the constructor-parameter threshold (ENC-943).
 */
class ProfileCorpusDeps
    @Inject
    constructor(
        val observeApiModelConfigurations: ObserveApiModelConfigurationsUseCase,
        val clearProfileCorpus: ClearProfileCorpusUseCase,
        val prepareProfileCorpus: PrepareProfileCorpusUseCase,
        val startProfileAnalysis: StartProfileAnalysisUseCase,
    )

/** Profile analysis/synthesis use cases for [ProfileBuilderViewModel] (ENC-943 grouping). */
class ProfileAnalysisDeps
    @Inject
    constructor(
        val observeProfileAnalysisProgress: ObserveProfileAnalysisProgressUseCase,
        val getLatestProfileSynthesis: GetLatestProfileSynthesisUseCase,
        val savePsychProfile: SavePsychProfileUseCase,
    )
