package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.application.port.download.ModelFileScannerPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.domain.model.chat.ChatModelConfigurationPolicy
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.localFileNames
import com.browntowndev.enclave.domain.model.config.requiredArtifacts
import com.browntowndev.enclave.domain.model.download.AssignedLocalPackHealth
import com.browntowndev.enclave.domain.model.download.InFeatureOptionalPackPrompt
import com.browntowndev.enclave.domain.model.download.InFeaturePackOfferPolicy
import com.browntowndev.enclave.domain.model.download.OfferCandidatePack
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.download.toDownloadFileSpec
import com.browntowndev.enclave.domain.model.download.totalArtifactSizeInBytes
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.flow.map

internal class ObserveChatPackPromptEvaluator(
    private val resolveModelCatalog: ResolveModelCatalogUseCase,
    private val localModelPort: LocalModelPort,
    private val modelFileScanner: ModelFileScannerPort,
) {
    internal suspend fun evaluateChatPrompt(inputs: ObservationInputs): InFeatureOptionalPackPrompt? {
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

    internal suspend fun resolveChatAssignedHealth(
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

    internal suspend fun resolveChatOfferCandidate(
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
        val scan =
            scanCandidateCompleteness(
                decision = decision,
                candidateAssets = candidateAssets,
            )

        // No missing flag: a scan-invalid-only-via-zip case has empty lists and
        // must stay reason-less (offer kind).
        val evidence =
            chatRepairEvidence(
                artifacts = artifacts,
                scan = scan,
                failedShas = failedShas,
            )
        val hasHashFail = evidence.hashFailedArtifactFileNames.isNotEmpty()
        if (isChosenAndComplete(decision = decision, scan = scan, hasHashFail = hasHashFail)) {
            return null
        }

        return OfferCandidatePack(
            packId = packId,
            displayName = pack?.displayName ?: candidateAsset.metadata.displayName.ifBlank { candidateAsset.metadata.localFileName },
            totalBytes = fileSpecs.sumOf { it.totalArtifactSizeInBytes() },
            fileSpecs = fileSpecs,
            localFileNamesToClean = artifacts.localFileNames(),
            failureMessage = errorMessage,
            evidence = evidence,
        )
    }

    /** Disk-scan completeness for a CHOSEN candidate; null otherwise. Hash failure does not skip the scan. */
    internal suspend fun scanCandidateCompleteness(
        decision: OptionalPackDecision,
        candidateAssets: List<LocalModelAsset>,
    ): com.browntowndev.enclave.domain.model.download.ModelScanResult? {
        if (decision != OptionalPackDecision.CHOSEN) {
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
}
