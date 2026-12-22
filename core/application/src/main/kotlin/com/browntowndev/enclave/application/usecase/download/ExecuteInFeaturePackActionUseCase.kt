package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.application.port.download.DownloadWorkSchedulerPort
import com.browntowndev.enclave.application.port.download.ModelFileScannerPort
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.usecase.byok.ClearDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ReDownloadModelPackUseCase
import com.browntowndev.enclave.domain.model.download.DownloadRequestKind
import com.browntowndev.enclave.domain.model.download.DownloadWorkRequest
import com.browntowndev.enclave.domain.model.download.InFeatureOptionalPackPrompt
import com.browntowndev.enclave.domain.model.download.LocalImagePackIds
import com.browntowndev.enclave.domain.model.download.ModelFileName
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.util.suspendRunCatching
import java.util.UUID
import javax.inject.Inject

/**
 * Executes user actions on an in-feature optional-pack offer or repair prompt
 * without escalating back to the startup gate (ENC-862).
 */
open class ExecuteInFeaturePackActionUseCase
    @Inject
    constructor(
        private val optionalPackDecisionPort: OptionalPackDecisionPort,
        private val modelFileScanner: ModelFileScannerPort,
        private val downloadWorkScheduler: DownloadWorkSchedulerPort,
        private val clearDefaultModel: ClearDefaultModelUseCase,
        private val reDownloadModelPack: ReDownloadModelPackUseCase,
    ) {
        open suspend fun startDownload(prompt: InFeatureOptionalPackPrompt): Result<Unit> =
            suspendRunCatching {
                optionalPackDecisionPort.setDecision(prompt.packId, OptionalPackDecision.CHOSEN)
                if (prompt.packId in CATALOG_IMAGE_PACK_IDS) {
                    reDownloadModelPack(prompt.packId).getOrThrow()
                } else {
                    downloadWorkScheduler.enqueue(
                        DownloadWorkRequest(
                            files = prompt.fileSpecs,
                            sessionId = UUID.randomUUID().toString(),
                            requestKind = DownloadRequestKind.INITIALIZE_MODELS,
                            targetModelId = null,
                            wifiOnly = true,
                        ),
                    )
                }
            }

        open suspend fun declineOffer(packId: String): Result<Unit> =
            suspendRunCatching {
                optionalPackDecisionPort.setDecision(packId, OptionalPackDecision.DECLINED)
            }

        open suspend fun repairPack(prompt: InFeatureOptionalPackPrompt): Result<Unit> =
            suspendRunCatching {
                prompt.localFileNamesToClean.forEach { fileName ->
                    modelFileScanner.deleteModelFileByLocalFileName(ModelFileName(fileName))
                }
                downloadWorkScheduler.cleanupTempFiles()
                startDownload(prompt).getOrThrow()
            }

        open suspend fun unassignBrokenPack(prompt: InFeatureOptionalPackPrompt): Result<Unit> =
            suspendRunCatching {
                prompt.affectedSlots.distinct().forEach { slot ->
                    clearDefaultModel(slot)
                }
                optionalPackDecisionPort.setDecision(prompt.packId, OptionalPackDecision.DECLINED)
            }

        private companion object {
            private val CATALOG_IMAGE_PACK_IDS =
                setOf(
                    LocalImagePackIds.SD15,
                    LocalImagePackIds.SDXL,
                    LocalImagePackIds.JUGGERNAUT,
                )
        }
    }
