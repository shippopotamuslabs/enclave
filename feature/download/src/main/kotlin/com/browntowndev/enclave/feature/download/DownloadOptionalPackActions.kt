package com.browntowndev.enclave.feature.download

/**
 * Optional-pack user actions for [DownloadViewModel] (ENC-1412). Pack
 * state, queuing, and skip decisions live in [OptionalPackBatchCoordinator];
 * this delegate only forwards the ViewModel's action surface to it.
 */
internal class DownloadOptionalPackActions(
    private val coordinator: OptionalPackBatchCoordinator,
) {
    fun downloadOptionalPack(packId: String) = coordinator.downloadPack(packId)

    fun retryOptionalPack(packId: String) = coordinator.downloadPack(packId)

    fun requestSkipOptionalPack(packId: String) = coordinator.requestSkip(packId)

    fun setRememberSkipDecision(remember: Boolean) = coordinator.setRememberSkipDecision(remember)

    fun dismissSkipOptionalPackSheet() = coordinator.dismissSkipSheet()

    fun confirmSkipOptionalPack() = coordinator.confirmSkip()
}
