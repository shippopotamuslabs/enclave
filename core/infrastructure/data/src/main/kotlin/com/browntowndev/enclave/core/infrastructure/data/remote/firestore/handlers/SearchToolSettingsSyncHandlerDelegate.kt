package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers
import com.browntowndev.enclave.domain.model.settings.SearchProvider

internal class SearchToolSettingsSyncHandlerDelegate {
    fun anyRequiredFieldMissing(
        searchEnabled: Boolean?,
        xSearchEnabled: Boolean?,
        searchProviderName: String?,
        updatedAt: Long?,
    ): Boolean =
        searchEnabled == null ||
            xSearchEnabled == null ||
            searchProviderName == null ||
            updatedAt == null

    fun parseProvider(name: String): SearchProvider? =
        try {
            SearchProvider.valueOf(name)
        } catch (_: IllegalArgumentException) {
            null
        }
}
