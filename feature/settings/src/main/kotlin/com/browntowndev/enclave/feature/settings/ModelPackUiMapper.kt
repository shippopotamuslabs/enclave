package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.modelconfig.ModelPackSettingsRow
import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.OptionalPackStatus
import javax.inject.Inject

class ModelPackUiMapper
    @Inject
    constructor() {
        fun map(row: ModelPackSettingsRow): ModelPackUi {
            val statusUi = row.status.toUi()
            val statusLabel =
                when (row.status) {
                    OptionalPackStatus.DECLINED -> LABEL_DECLINED
                    OptionalPackStatus.DOWNLOADED -> LABEL_DOWNLOADED
                    OptionalPackStatus.FAILED -> LABEL_FAILED
                    OptionalPackStatus.CHOSEN -> LABEL_CHOSEN
                    OptionalPackStatus.NOT_CHOSEN -> if (row.isEligible) LABEL_NOT_CHOSEN else null
                }
            return ModelPackUi(
                packId = row.pack.packId,
                displayName = row.pack.displayName,
                completenessLabel = completenessLabel(row.completeness),
                installedCount = row.completeness.installedCount,
                totalCount = row.completeness.totalCount,
                showDownloadAction = row.showDownloadAction,
                isDiffusionSoftDeleted = row.isDiffusionSoftDeleted,
                disabledReason = row.disabledReason,
                isEligible = row.isEligible,
                status = statusUi,
                statusLabel = statusLabel,
            )
        }

        fun completenessLabel(completeness: ModelPackCompleteness): String =
            "${completeness.installedCount}/${completeness.totalCount}"

        private fun OptionalPackStatus.toUi(): OptionalPackStatusUi =
            when (this) {
                OptionalPackStatus.NOT_CHOSEN -> OptionalPackStatusUi.NOT_CHOSEN
                OptionalPackStatus.DECLINED -> OptionalPackStatusUi.DECLINED
                OptionalPackStatus.CHOSEN -> OptionalPackStatusUi.CHOSEN
                OptionalPackStatus.DOWNLOADED -> OptionalPackStatusUi.DOWNLOADED
                OptionalPackStatus.FAILED -> OptionalPackStatusUi.FAILED
            }

        companion object {
            const val LABEL_DECLINED = "Declined"
            const val LABEL_DOWNLOADED = "Downloaded"
            const val LABEL_DOWNLOADING = "Downloading"
            const val LABEL_FINALIZING = "Finalizing"
            const val LABEL_FAILED = "Download failed"
            const val LABEL_CHOSEN = "Incomplete"
            const val LABEL_NOT_CHOSEN = "Not downloaded"
        }
    }
