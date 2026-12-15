package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelId

/**
 * Work request for finalizing/extracting already-verified local assets (e.g. a QNN pack `.zip`
 * present on disk when extracted runtime files are absent) with zero network traffic.
 */
data class LocalInstallWorkRequest(
    val downloadedShas: List<String>,
    val sessionId: String,
    val requestKind: DownloadRequestKind,
    val targetModelId: LocalModelId? = null,
)
