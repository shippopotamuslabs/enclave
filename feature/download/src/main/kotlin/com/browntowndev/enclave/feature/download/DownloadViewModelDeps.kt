package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.application.port.download.ModelDownloadOrchestratorPort
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.download.ObserveOptionalPackDecisionsUseCase
import com.browntowndev.enclave.application.usecase.download.ParseDownloadProgressUseCase
import com.browntowndev.enclave.application.usecase.download.SetOptionalPackDecisionUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import javax.inject.Inject

/**
 * Download orchestration dependencies for [DownloadViewModel]. Grouped so
 * the @AssistedInject constructor (with its four assisted arguments) stays
 * under the LongParameterList threshold (ENC-943).
 */
class DownloadOrchestratorDeps
    @Inject
    constructor(
        val modelDownloadOrchestrator: ModelDownloadOrchestratorPort,
        val observeDownloadWork: ObserveDownloadWorkUseCase,
        val parseDownloadProgress: ParseDownloadProgressUseCase,
    )

/** Optional-pack and infrastructure dependencies for [DownloadViewModel] (ENC-943 grouping). */
class DownloadOptionalPackDeps
    @Inject
    constructor(
        val observeOptionalPackDecisions: ObserveOptionalPackDecisionsUseCase,
        val setOptionalPackDecision: SetOptionalPackDecisionUseCase,
        val errorHandler: ViewModelErrorHandler,
        val loggingPort: LoggingPort,
    )
