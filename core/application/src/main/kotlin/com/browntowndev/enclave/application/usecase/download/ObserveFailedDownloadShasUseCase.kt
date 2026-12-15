package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.application.port.download.ModelDownloadOrchestratorPort
import com.browntowndev.enclave.domain.model.download.FileStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Observes the lowercased SHA-256 digests of active download files currently in [FileStatus.FAILED].
 */
open class ObserveFailedDownloadShasUseCase
    @Inject
    constructor(
        private val modelDownloadOrchestrator: ModelDownloadOrchestratorPort,
    ) {
        open operator fun invoke(): Flow<Set<String>> =
            modelDownloadOrchestrator.downloadState
                .map { state ->
                    state.currentDownloads
                        .filter { it.status == FileStatus.FAILED }
                        .mapTo(mutableSetOf()) { it.sha256.lowercase() }
                }.distinctUntilChanged()
    }
