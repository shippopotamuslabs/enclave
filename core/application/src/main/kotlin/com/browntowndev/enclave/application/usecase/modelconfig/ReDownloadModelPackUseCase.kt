package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.application.port.download.DownloadWorkSchedulerPort
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.application.usecase.download.VerifyModelPackCompletenessUseCase
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import com.browntowndev.enclave.domain.model.download.DownloadRequestKind
import com.browntowndev.enclave.domain.model.download.DownloadWorkRequest
import com.browntowndev.enclave.domain.model.download.LocalInstallWorkRequest
import com.browntowndev.enclave.domain.model.download.ModelPack
import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.ModelPackMember
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.PackPresenceState
import com.browntowndev.enclave.domain.model.download.ScheduledDownload
import com.browntowndev.enclave.domain.util.suspendRunCatching
import java.util.UUID
import javax.inject.Inject

open class ReDownloadModelPackUseCase
    @Inject
    constructor(
        private val downloadWorkScheduler: DownloadWorkSchedulerPort,
        private val verifyModelPackCompleteness: VerifyModelPackCompletenessUseCase,
        private val resolveModelCatalog: ResolveModelCatalogUseCase,
        private val optionalPackDecisionPort: OptionalPackDecisionPort,
    ) {
        open suspend operator fun invoke(packId: String): Result<List<ScheduledDownload>> {
            val catalog = resolveModelCatalog().getOrElse { return Result.failure(it) }
            val pack =
                catalog.packById(packId)
                    ?: return Result.failure(IllegalArgumentException("Unknown model pack: $packId"))
            val completeness =
                verifyModelPackCompleteness(packId).getOrElse { return Result.failure(it) }
            if (completeness.isComplete) {
                return suspendRunCatching {
                    optionalPackDecisionPort.setDecision(packId, OptionalPackDecision.CHOSEN)
                    emptyList()
                }
            }

            return suspendRunCatching {
                val scheduled =
                    when (completeness.presenceState) {
                        PackPresenceState.INSTALLED -> emptyList()
                        PackPresenceState.ZIP_READY_TO_INSTALL -> enqueueLocalZipInstall(completeness, pack)
                        PackPresenceState.NEEDS_DOWNLOAD -> enqueueMissingDownload(completeness, pack)
                    }
                optionalPackDecisionPort.setDecision(packId, OptionalPackDecision.CHOSEN)
                scheduled
            }
        }

        private fun enqueueLocalZipInstall(
            completeness: ModelPackCompleteness,
            pack: ModelPack,
        ): List<ScheduledDownload> {
            val unverifiedMembers = completeness.members.filterNot { it.isVerifiedOnDisk }
            val unverifiedFileNames = unverifiedMembers.mapTo(mutableSetOf()) { it.fileName }
            val shasByFile =
                unverifiedMembers
                    .mapNotNull { memberStatus ->
                        memberStatus.sourceZipSha256?.let { sha -> memberStatus.fileName to sha }
                    }.toMap()
            val shas =
                pack.members
                    .filter { it.asset.metadata.localFileName in unverifiedFileNames }
                    .map { member ->
                        shasByFile[member.asset.metadata.localFileName] ?: member.asset.metadata.sha256
                    }.distinct()
                    .ifEmpty { unverifiedMembers.mapNotNull { it.sourceZipSha256 }.distinct() }
            if (shas.isEmpty()) {
                return enqueueMissingDownload(completeness, pack)
            }
            val sessionId = UUID.randomUUID().toString()
            downloadWorkScheduler.enqueueLocalInstall(
                LocalInstallWorkRequest(
                    downloadedShas = shas,
                    sessionId = sessionId,
                    requestKind = DownloadRequestKind.INITIALIZE_MODELS,
                    targetModelId = null,
                ),
            )
            return listOf(
                ScheduledDownload(
                    sessionId = sessionId,
                    requestKind = DownloadRequestKind.INITIALIZE_MODELS,
                ),
            )
        }

        private fun enqueueMissingDownload(
            completeness: ModelPackCompleteness,
            pack: ModelPack,
        ): List<ScheduledDownload> {
            val missingFileNames =
                completeness.members
                    .filterNot { it.isVerifiedOnDisk }
                    .map { it.fileName }
                    .toSet()

            val fileSpecs =
                pack.members
                    .filter { it.asset.metadata.localFileName in missingFileNames }
                    .distinctBy { it.asset.metadata.sha256 }
                    .map { it.toDownloadFileSpec() }

            val specsToEnqueue =
                fileSpecs.ifEmpty {
                    if (missingFileNames.isEmpty()) {
                        emptyList()
                    } else {
                        pack.members
                            .distinctBy { it.asset.metadata.sha256 }
                            .map { it.toDownloadFileSpec() }
                    }
                }

            return if (specsToEnqueue.isEmpty()) {
                emptyList()
            } else {
                enqueuePackDownload(specsToEnqueue)
            }
        }

        private fun enqueuePackDownload(fileSpecs: List<DownloadFileSpec>): List<ScheduledDownload> {
            val sessionId = UUID.randomUUID().toString()
            val request =
                DownloadWorkRequest(
                    files = fileSpecs,
                    sessionId = sessionId,
                    requestKind = DownloadRequestKind.INITIALIZE_MODELS,
                    targetModelId = null,
                    wifiOnly = true,
                )
            downloadWorkScheduler.enqueue(request)
            return listOf(
                ScheduledDownload(
                    sessionId = sessionId,
                    requestKind = DownloadRequestKind.INITIALIZE_MODELS,
                ),
            )
        }

        private fun ModelPackMember.toDownloadFileSpec(): DownloadFileSpec {
            val metadata = asset.metadata
            return metadata.toDownloadFileSpec()
        }

        private fun LocalModelMetadata.toDownloadFileSpec(): DownloadFileSpec =
            DownloadFileSpec(
                remoteFileName = remoteFileName,
                localFileName = localFileName,
                sha256 = sha256,
                sizeInBytes = sizeInBytes,
                huggingFaceModelName = huggingFaceModelName,
                huggingFacePath = huggingFacePath,
                source = source.name,
                modelFileFormat = modelFileFormat.name,
                utilityType = utilityType?.name,
            )
    }
