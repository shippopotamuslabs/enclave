package com.browntowndev.enclave.domain.model.settings

/**
 * Non-secret CAC remote-coding defaults persisted in settings.
 * The gateway endpoint is a build-time constant, not a stored URL.
 */
data class CacConfig(
    val defaultEnvironment: String = "",
    val defaultProject: String = "",
)
