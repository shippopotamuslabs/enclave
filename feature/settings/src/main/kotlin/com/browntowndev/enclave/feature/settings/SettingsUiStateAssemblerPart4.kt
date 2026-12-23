package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.modelconfig.ModelPackSettingsRow
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.download.ModelPackRole
import com.browntowndev.enclave.domain.model.sync.SyncIndexingPhase
import com.browntowndev.enclave.domain.model.sync.SyncIndexingStatus

/** Formats domain sync/indexing status into display copy; the domain model carries no presentation strings. */
internal fun SyncIndexingStatus.toUi(): SyncIndexingStatusUi =
    when (this) {
        SyncIndexingStatus.Idle -> SyncIndexingStatusUi.Idle
        is SyncIndexingStatus.Running ->
            SyncIndexingStatusUi.Running(
                label =
                    when (phase) {
                        SyncIndexingPhase.CLOUD_SYNC ->
                            if (totalCount != null) {
                                "Syncing updates ($appliedCount/$totalCount)..."
                            } else {
                                "Syncing updates..."
                            }
                        SyncIndexingPhase.EMBEDDING_INDEXING ->
                            if (totalCount != null) {
                                "Indexing data ($appliedCount/$totalCount)..."
                            } else {
                                "Indexing models and data..."
                            }
                    },
                progressFraction = progressFraction,
            )
        is SyncIndexingStatus.Failed ->
            // Map by typed phase only: the domain reason carries raw worker
            // exception text (e.g. SQLite constraint messages), which must
            // never reach the account card (ENC-1088). The raw cause stays in
            // logs/telemetry upstream.
            SyncIndexingStatusUi.Failed(
                when (phase) {
                    SyncIndexingPhase.CLOUD_SYNC -> "Cloud sync failed"
                    SyncIndexingPhase.EMBEDDING_INDEXING -> "Data indexing failed"
                },
            )
    }

internal fun localModelsExcludingPackUtilities(
    localAssets: List<LocalModelAsset>,
    modelPackRows: List<ModelPackSettingsRow>,
): List<LocalModelAsset> {
    val packMemberUtilityIdentities =
        modelPackRows
            .flatMap { row ->
                row.pack.members
                    .filter { it.role != ModelPackRole.DIFFUSION }
                    .mapNotNull { member ->
                        member.asset.metadata.utilityType?.let { utilityType ->
                            utilityType to member.asset.metadata.sha256
                        }
                    }
            }.toSet()
    return localAssets.filter { asset ->
        val utilityType = asset.metadata.utilityType ?: return@filter true
        (utilityType to asset.metadata.sha256) !in packMemberUtilityIdentities
    }
}
