package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelId

/**
 * Scheduler request model containing all information needed to execute a download
 * and/or local extraction of already-present verified archives.
 *
 * Rules:
 * - [targetModelId] must be null for [DownloadRequestKind.INITIALIZE_MODELS]
 * - [targetModelId] must be non-null for [DownloadRequestKind.RESTORE_SOFT_DELETED_MODEL]
 * - When [files] is empty and [localInstallShas] is non-empty, [isLocalOnly] is true and
 *   scheduling bypasses [ModelDownloadWorker] to run local installation only.
 */
data class DownloadWorkRequest(
    val files: List<DownloadFileSpec> = emptyList(),
    val sessionId: String,
    val requestKind: DownloadRequestKind,
    val targetModelId: LocalModelId? = null,
    val wifiOnly: Boolean = true,
    val localInstallShas: List<String> = emptyList(),
) {
    val isLocalOnly: Boolean
        get() = files.isEmpty() && localInstallShas.isNotEmpty()
}
