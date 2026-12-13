package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacSessionProgressStarterPort

/** In-memory [CacSessionProgressStarterPort] fake with call recording (ENC-390). */
class FakeCacSessionProgressStarterPort : CacSessionProgressStarterPort {
    val starts = mutableListOf<String>()
    val stops = mutableListOf<String>()

    override fun start(chatId: String) {
        starts += chatId
    }

    override fun stop(chatId: String) {
        stops += chatId
    }
}
