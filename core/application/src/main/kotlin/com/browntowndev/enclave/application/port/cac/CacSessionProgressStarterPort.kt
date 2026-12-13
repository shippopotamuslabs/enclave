package com.browntowndev.enclave.application.port.cac

/**
 * Starts/stops background progress polling for a bound CAC session
 * (ENC-390): implemented beside the foreground service in
 * :feature:chat-inference-service, which owns the service lifecycle.
 * The chat coordinator drives start/stop from binding transitions through
 * application use cases; this port is the seam that keeps feature/chat
 * from depending on the service module.
 */
interface CacSessionProgressStarterPort {
    fun start(chatId: String)

    fun stop(chatId: String)
}
