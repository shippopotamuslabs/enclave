package com.browntowndev.enclave.feature.chat

/**
 * Chat operation names reported to more than one site in this module
 * (ENC-841). Values are telemetry contract keys and must stay identical
 * to the literals they replace.
 */
internal object ChatOperationNames {
    const val IMAGE_PREPARE = "chat.images.prepare"
    const val CAC_SESSION_START = "chat.cac.session.start"
    const val CAC_ENVIRONMENT_BIND = "chat.cac.environment.bind"
    const val CAC_REPOSITORIES_LOAD = "chat.cac.repositories.load"
}
