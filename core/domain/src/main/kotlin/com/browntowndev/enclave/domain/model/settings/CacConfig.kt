package com.browntowndev.enclave.domain.model.settings

/**
 * Non-secret CAC remote-coding configuration persisted in settings.
 * The MCP password is never part of this model; it lives behind
 * `CacCredentialPort` in `:core:application` (ENC-380).
 */
data class CacConfig(
    val daemonUrl: String = "",
    val defaultEnvironment: String = "",
    val defaultProject: String = "",
) {
    val isConfigured: Boolean
        get() = daemonUrl.isNotBlank()
}
