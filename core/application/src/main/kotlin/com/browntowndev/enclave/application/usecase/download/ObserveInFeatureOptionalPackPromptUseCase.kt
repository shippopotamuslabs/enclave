package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.application.port.download.ModelDownloadOrchestratorPort
import com.browntowndev.enclave.application.port.download.ModelFileScannerPort
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.FeaturePackScope
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.InFeatureOptionalPackPrompt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import javax.inject.Inject

/**
 * Observes whether Chat or Studio should show an inline optional-pack download offer or
 * repair card (ENC-862, ENC-855 rules 2 & 3).
 */
@OptIn(ExperimentalCoroutinesApi::class)
open class ObserveInFeatureOptionalPackPromptUseCase
    // ENC-943 (LongParameterList, 9 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val resolveModelCatalog: ResolveModelCatalogUseCase,
        private val getDefaultModels: GetDefaultModelsUseCase,
        private val localModelPort: LocalModelPort,
        private val modelFileScanner: ModelFileScannerPort,
        private val verifyModelPackCompleteness: VerifyModelPackCompletenessUseCase,
        private val capabilityPort: LocalImageGenerationCapabilityPort,
        private val optionalPackDecisionPort: OptionalPackDecisionPort,
        private val observeFailedDownloadShas: ObserveFailedDownloadShasUseCase,
        private val modelDownloadOrchestrator: ModelDownloadOrchestratorPort,
    ) {

        private val studioEvaluator =
            ObserveStudioPackPromptEvaluator(
                resolveModelCatalog = resolveModelCatalog,
                localModelPort = localModelPort,
                verifyModelPackCompleteness = verifyModelPackCompleteness,
                capabilityPort = capabilityPort,
            )
        private val chatEvaluator =
            ObserveChatPackPromptEvaluator(
                resolveModelCatalog = resolveModelCatalog,
                localModelPort = localModelPort,
                modelFileScanner = modelFileScanner,
            )

        open operator fun invoke(scope: FeaturePackScope): Flow<InFeatureOptionalPackPrompt?> {
            val orchestratorSignals =
                modelDownloadOrchestrator.downloadState
                    .map { state ->
                        val activeShas =
                            if (state.status in ACTIVE_DOWNLOAD_STATUSES) {
                                state.currentDownloads
                                    .filter { it.status != FileStatus.FAILED }
                                    .mapTo(mutableSetOf()) { it.sha256.lowercase() }
                            } else {
                                emptySet()
                            }
                        OrchestratorSignal(
                            status = state.status,
                            errorMessage = state.errorMessage,
                            activeShas = activeShas,
                        )
                    }.distinctUntilChanged()

            return combine(
                getDefaultModels(),
                optionalPackDecisionPort.observeDecisions(),
                observeFailedDownloadShas(),
                orchestratorSignals,
            ) { assignments, decisions, failedShas, signal ->
                ObservationInputs(assignments, decisions, failedShas, signal)
            }.mapLatest { inputs ->
                when (scope) {
                    FeaturePackScope.STUDIO -> studioEvaluator.evaluateStudioPrompt(inputs)
                    FeaturePackScope.CHAT -> chatEvaluator.evaluateChatPrompt(inputs)
                }
            }.distinctUntilChanged()
        }

        private companion object {
            private val ACTIVE_DOWNLOAD_STATUSES =
                setOf(
                    DownloadStatus.CHECKING,
                    DownloadStatus.DOWNLOADING,
                    DownloadStatus.FINALIZING,
                    DownloadStatus.WIFI_BLOCKED,
                    DownloadStatus.PAUSED,
                )
        }
    }
