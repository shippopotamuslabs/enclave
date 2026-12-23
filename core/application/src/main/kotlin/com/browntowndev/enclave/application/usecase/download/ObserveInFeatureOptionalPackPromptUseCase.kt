package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.application.port.download.ModelDownloadOrchestratorPort
import com.browntowndev.enclave.application.port.download.ModelFileScannerPort
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.media.LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase
import com.browntowndev.enclave.domain.model.chat.ChatModelConfigurationPolicy
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.requiredArtifacts
import com.browntowndev.enclave.domain.model.download.AssignedLocalPackHealth
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.FeaturePackScope
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.InFeatureOptionalPackPrompt
import com.browntowndev.enclave.domain.model.download.InFeaturePackOfferPolicy
import com.browntowndev.enclave.domain.model.download.LocalImagePackIds
import com.browntowndev.enclave.domain.model.download.ModelPack
import com.browntowndev.enclave.domain.model.download.OfferCandidatePack
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.download.resolveCatalogPackId
import com.browntowndev.enclave.domain.model.download.toDownloadFileSpec
import com.browntowndev.enclave.domain.model.download.totalArtifactSizeInBytes
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.suspendRunCatching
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
        private data class OrchestratorSignal(
            val status: DownloadStatus,
            val errorMessage: String?,
            val activeShas: Set<String>,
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
                    FeaturePackScope.STUDIO -> evaluateStudioPrompt(inputs)
                    FeaturePackScope.CHAT -> evaluateChatPrompt(inputs)
                }
            }.distinctUntilChanged()
        }

        private data class ObservationInputs(
            val assignments: List<DefaultModelAssignment>,
            val decisions: Map<String, OptionalPackDecision>,
            val failedShas: Set<String>,
            val signal: OrchestratorSignal,
        )

        private data class HealthContext(
            val catalog: ParsedModelCatalog?,
            val failedShas: Set<String>,
            val errorMessage: String?,
        )

        private suspend fun evaluateStudioPrompt(inputs: ObservationInputs): InFeatureOptionalPackPrompt? {
            if (!LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED) {
                return null
            }
            val catalog = suspendRunCatching { resolveModelCatalog() }.getOrNull()?.getOrNull()
            val context =
                HealthContext(
                    catalog = catalog,
                    failedShas = inputs.failedShas.mapTo(mutableSetOf()) { it.lowercase() },
                    errorMessage = inputs.signal.errorMessage,
                )
            val imageAssignments =
                inputs.assignments.filter {
                    it.modelType == ModelType.IMAGE_GENERATION || it.modelType == ModelType.IMAGE_EDIT
                }
            val isStudioConfigured =
                imageAssignments.any { it.mediaProviderId != null || it.localConfigId != null }

            val assignedHealth = resolveStudioAssignedHealth(imageAssignments = imageAssignments, context = context)

            val offerCandidate =
                if (!isStudioConfigured && assignedHealth == null && catalog != null) {
                    resolveStudioOfferCandidate(
                        catalog = catalog,
                        decisions = inputs.decisions,
                        failedShas = context.failedShas,
                        errorMessage = context.errorMessage,
                    )
                } else {
                    null
                }

            return InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = isStudioConfigured,
                assignedLocalHealth = assignedHealth,
                offerCandidate = offerCandidate,
                decisions = inputs.decisions,
                activeDownloadShas = inputs.signal.activeShas,
            )
        }

        private suspend fun resolveStudioAssignedHealth(
            imageAssignments: List<DefaultModelAssignment>,
            context: HealthContext,
        ): AssignedLocalPackHealth? {
            val resolvedSlots =
                imageAssignments.mapNotNull { assignment ->
                    val configId = assignment.localConfigId ?: return@mapNotNull null
                    val asset = localModelPort.getAssetByConfigId(configId) ?: return@mapNotNull null
                    val packId = resolveCatalogPackId(asset, context.catalog) ?: return@mapNotNull null
                    Triple(assignment.modelType, asset, packId)
                }
            return resolvedSlots.firstNotNullOfOrNull { (_, asset, packId) ->
                val affectedSlots =
                    resolvedSlots
                        .filter { it.third == packId }
                        .map { it.first }
                        .distinct()
                studioAssignmentHealthOrNull(
                    asset = asset,
                    packId = packId,
                    affectedSlots = affectedSlots,
                    context = context,
                )
            }
        }

        private suspend fun studioAssignmentHealthOrNull(
            asset: LocalModelAsset,
            packId: String,
            affectedSlots: List<ModelType>,
            context: HealthContext,
        ): AssignedLocalPackHealth? {
            val pack = context.catalog?.packById(packId)
            val completeness = verifyModelPackCompleteness(packId).getOrNull()
            val memberAssets =
                pack?.members?.map { it.asset }?.distinctBy { it.metadata.sha256.lowercase() }
                    ?: listOf(asset)
            val memberShas =
                memberAssets
                    .flatMap { it.metadata.requiredArtifacts() }
                    .mapTo(mutableSetOf()) { it.sha256.lowercase() }
            val hasFailedSha = memberShas.any { it in context.failedShas }
            val isMissing = completeness?.let { !it.isComplete } ?: false
            if (!isMissing && !hasFailedSha) return null

            val fileSpecs = memberAssets.map { it.metadata.toDownloadFileSpec() }
            val failedFileNames =
                memberAssets
                    .flatMap { it.metadata.requiredArtifacts() }
                    .filter { it.sha256.lowercase() in context.failedShas }
                    .map { it.localFileName }
            val cleanNames =
                if (completeness != null) {
                    val unverifiedNames =
                        completeness.members
                            .filter { !it.isVerifiedOnDisk }
                            .map { it.fileName }
                    (completeness.missingFileNames + unverifiedNames + failedFileNames).distinct()
                } else {
                    memberAssets
                        .flatMap { it.metadata.requiredArtifacts().map { a -> a.localFileName } }
                        .distinct()
                }
            return AssignedLocalPackHealth(
                packId = packId,
                displayName = pack?.displayName ?: asset.metadata.displayName.ifBlank { packId },
                totalBytes = fileSpecs.sumOf { it.totalArtifactSizeInBytes() },
                affectedSlots = affectedSlots,
                fileSpecs = fileSpecs,
                localFileNamesToClean = cleanNames,
                isMissingOrCorrupt = isMissing,
                hasHashOrDownloadFailure = hasFailedSha,
                failureMessage = context.errorMessage.takeIf { hasFailedSha },
            )
        }

        private suspend fun resolveStudioOfferCandidate(
            catalog: ParsedModelCatalog,
            decisions: Map<String, OptionalPackDecision>,
            failedShas: Set<String>,
            errorMessage: String?,
        ): OfferCandidatePack? {
            val capabilities = suspendRunCatching { capabilityPort.getCapabilities() }.getOrNull() ?: return null
            val preferredOrder =
                listOf(LocalImagePackIds.SDXL, LocalImagePackIds.JUGGERNAUT, LocalImagePackIds.SD15)
            val eligiblePacks =
                catalog.packs
                    .filter { !it.isEssential && InFeaturePackOfferPolicy.isImagePackEligible(it.packId, capabilities) }
                    .sortedBy { pack ->
                        val idx = preferredOrder.indexOf(pack.packId)
                        if (idx >= 0) idx else preferredOrder.size
                    }
            val candidatePack: ModelPack = eligiblePacks.firstOrNull() ?: return null
            val assets = candidatePack.members.map { it.asset }.distinctBy { it.metadata.sha256.lowercase() }
            val fileSpecs = assets.map { it.metadata.toDownloadFileSpec() }
            val shas = assets.flatMap { it.metadata.requiredArtifacts() }.mapTo(mutableSetOf()) { it.sha256.lowercase() }
            val decision = decisions[candidatePack.packId] ?: OptionalPackDecision.NOT_CHOSEN
            val completeness =
                if (decision == OptionalPackDecision.CHOSEN) {
                    verifyModelPackCompleteness(candidatePack.packId).getOrNull()
                } else {
                    null
                }
            val hasHashFail = shas.any { it in failedShas }
            if (decision == OptionalPackDecision.CHOSEN && completeness?.isComplete == true && !hasHashFail) {
                return null
            }
            val hasPartial =
                decision == OptionalPackDecision.CHOSEN &&
                    ((completeness != null && !completeness.isComplete) || hasHashFail)
            return OfferCandidatePack(
                packId = candidatePack.packId,
                displayName = candidatePack.displayName,
                totalBytes = fileSpecs.sumOf { it.totalArtifactSizeInBytes() },
                fileSpecs = fileSpecs,
                localFileNamesToClean = assets.flatMap { it.metadata.requiredArtifacts().map { a -> a.localFileName } }.distinct(),
                hasPartialOrHashFailure = hasPartial,
                failureMessage = errorMessage.takeIf { hasHashFail },
            )
        }

        private suspend fun evaluateChatPrompt(inputs: ObservationInputs): InFeatureOptionalPackPrompt? {
            val catalog = suspendRunCatching { resolveModelCatalog() }.getOrNull()?.getOrNull()
            val context =
                HealthContext(
                    catalog = catalog,
                    failedShas = inputs.failedShas.mapTo(mutableSetOf()) { it.lowercase() },
                    errorMessage = inputs.signal.errorMessage,
                )
            val chatAssignments =
                inputs.assignments.filter { it.modelType in ChatModelConfigurationPolicy.CHAT_MODEL_TYPES }
            val isChatConfigured = ChatModelConfigurationPolicy.hasConfiguredChatModel(inputs.assignments)

            val assignedHealth =
                resolveChatAssignedHealth(
                    chatAssignments = chatAssignments,
                    context = context,
                )

            val offerCandidate =
                if (!isChatConfigured && assignedHealth == null) {
                    resolveChatOfferCandidate(
                        catalog = catalog,
                        decisions = inputs.decisions,
                        failedShas = context.failedShas,
                        errorMessage = context.errorMessage,
                    )
                } else {
                    null
                }

            return InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = isChatConfigured,
                assignedLocalHealth = assignedHealth,
                offerCandidate = offerCandidate,
                decisions = inputs.decisions,
                activeDownloadShas = inputs.signal.activeShas,
            )
        }

        private suspend fun resolveChatAssignedHealth(
            chatAssignments: List<DefaultModelAssignment>,
            context: HealthContext,
        ): AssignedLocalPackHealth? {
            val localSlots =
                chatAssignments.mapNotNull { assignment ->
                    val configId = assignment.localConfigId ?: return@mapNotNull null
                    val asset = localModelPort.getAssetByConfigId(configId) ?: return@mapNotNull null
                    assignment.modelType to asset
                }
            if (localSlots.isEmpty()) return null

            val scan =
                suspendRunCatching {
                    modelFileScanner.scanAndCreateDirIfNotExist(expectedModels = localSlots.toMap())
                }.getOrNull()

            return localSlots.firstNotNullOfOrNull { (slot, asset) ->
                chatAssignmentHealthOrNull(
                    slot = slot,
                    asset = asset,
                    localSlots = localSlots,
                    scan = scan,
                    context = context,
                )
            }
        }

        private fun chatAssignmentHealthOrNull(
            slot: ModelType,
            asset: LocalModelAsset,
            localSlots: List<Pair<ModelType, LocalModelAsset>>,
            scan: com.browntowndev.enclave.domain.model.download.ModelScanResult?,
            context: HealthContext,
        ): AssignedLocalPackHealth? {
            val sha = asset.metadata.sha256.lowercase()
            val mmprojSha = asset.metadata.mmprojSha256?.lowercase()
            val hasFailedSha = sha in context.failedShas || (mmprojSha != null && mmprojSha in context.failedShas)
            val isMissingOrCorrupt =
                scan != null &&
                    (
                        scan.missingModels.any { it.metadata.sha256.equals(sha, ignoreCase = true) } ||
                            scan.invalidModels.any { it.metadata.sha256.equals(sha, ignoreCase = true) } ||
                            asset.metadata.requiredArtifacts().any { it.localFileName in scan.partialDownloads }
                    )
            if (!isMissingOrCorrupt && !hasFailedSha) return null

            val catalogMatch =
                context.catalog?.assets?.firstOrNull { it.metadata.sha256.equals(sha, ignoreCase = true) }?.metadata
            val spec = asset.metadata.toDownloadFileSpec(catalogOverride = catalogMatch)
            val packId = InFeaturePackOfferPolicy.resolveCanonicalPackId(asset, context.catalog)
            val affectedSlots =
                localSlots
                    .filter { it.second.metadata.sha256.equals(sha, ignoreCase = true) }
                    .map { it.first }
                    .ifEmpty { listOf(slot) }
                    .distinct()
            return AssignedLocalPackHealth(
                packId = packId,
                displayName = asset.metadata.displayName.ifBlank { asset.metadata.localFileName },
                totalBytes = spec.totalArtifactSizeInBytes(),
                affectedSlots = affectedSlots,
                fileSpecs = listOf(spec),
                localFileNamesToClean = asset.metadata.requiredArtifacts().map { it.localFileName }.distinct(),
                isMissingOrCorrupt = isMissingOrCorrupt,
                hasHashOrDownloadFailure = hasFailedSha,
                failureMessage = context.errorMessage.takeIf { hasFailedSha },
            )
        }

        private suspend fun resolveChatOfferCandidate(
            catalog: ParsedModelCatalog?,
            decisions: Map<String, OptionalPackDecision>,
            failedShas: Set<String>,
            errorMessage: String?,
        ): OfferCandidatePack? {
            val catalogAssets = catalog?.assets.orEmpty()
            val candidateAsset =
                catalogAssets.firstOrNull { asset -> isChatCandidateAsset(asset) } ?: return null

            val packId = InFeaturePackOfferPolicy.resolveCanonicalPackId(candidateAsset, catalog)
            val pack = catalog?.packById(packId)
            val candidateAssets =
                pack?.members?.map { it.asset }?.distinctBy { it.metadata.sha256.lowercase() }
                    ?: listOf(candidateAsset)
            val fileSpecs = candidateAssets.map { it.metadata.toDownloadFileSpec() }
            val decision = decisions[packId] ?: OptionalPackDecision.NOT_CHOSEN
            val artifacts = candidateAssets.flatMap { it.metadata.requiredArtifacts() }
            val hasHashFail = artifacts.any { it.sha256.lowercase() in failedShas }
            val scan =
                scanCandidateCompleteness(
                    decision = decision,
                    hasHashFail = hasHashFail,
                    candidateAssets = candidateAssets,
                )
            if (isChosenAndComplete(decision = decision, scan = scan, hasHashFail = hasHashFail)) {
                return null
            }

            return OfferCandidatePack(
                packId = packId,
                displayName = pack?.displayName ?: candidateAsset.metadata.displayName.ifBlank { candidateAsset.metadata.localFileName },
                totalBytes = fileSpecs.sumOf { it.totalArtifactSizeInBytes() },
                fileSpecs = fileSpecs,
                localFileNamesToClean = artifacts.map { it.localFileName }.distinct(),
                hasPartialOrHashFailure =
                    hasPartialCandidate(
                        decision = decision,
                        hasHashFail = hasHashFail,
                        scan = scan,
                    ),
                failureMessage = errorMessage.takeIf { hasHashFail },
            )
        }

        /** Whether a catalog asset can anchor a chat optional-pack offer. */
        private fun isChatCandidateAsset(asset: LocalModelAsset): Boolean =
            !asset.metadata.requirement.isEssential &&
                asset.metadata.utilityType == null &&
                asset.configurations.any { config ->
                    config.defaultAssignments.any { it in ChatModelConfigurationPolicy.CHAT_MODEL_TYPES }
                }

        /** Disk-scan completeness for a CHOSEN candidate without hash failures; null otherwise. */
        private suspend fun scanCandidateCompleteness(
            decision: OptionalPackDecision,
            hasHashFail: Boolean,
            candidateAssets: List<LocalModelAsset>,
        ): com.browntowndev.enclave.domain.model.download.ModelScanResult? {
            if (decision != OptionalPackDecision.CHOSEN || hasHashFail) {
                return null
            }
            val expectedModels =
                (listOf(ModelType.MAIN) + ModelType.entries.filter { it != ModelType.MAIN })
                    .zip(candidateAssets)
                    .toMap()
            return suspendRunCatching {
                modelFileScanner.scanAndCreateDirIfNotExist(expectedModels = expectedModels)
            }.getOrNull()
        }

        /** Whether a CHOSEN candidate is fully valid on disk with no hash failures. */
        private fun isChosenAndComplete(
            decision: OptionalPackDecision,
            scan: com.browntowndev.enclave.domain.model.download.ModelScanResult?,
            hasHashFail: Boolean,
        ): Boolean =
            decision == OptionalPackDecision.CHOSEN && scan?.allValid == true && !hasHashFail

        /** Whether a CHOSEN candidate has partial or hash-failed downloads. */
        private fun hasPartialCandidate(
            decision: OptionalPackDecision,
            hasHashFail: Boolean,
            scan: com.browntowndev.enclave.domain.model.download.ModelScanResult?,
        ): Boolean =
            decision == OptionalPackDecision.CHOSEN &&
                (hasHashFail || (scan != null && !scan.allValid))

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
