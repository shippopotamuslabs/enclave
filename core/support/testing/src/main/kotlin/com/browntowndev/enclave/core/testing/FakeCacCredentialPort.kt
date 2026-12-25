package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.security.CacCredentialPort

/** In-memory [CacCredentialPort] fake with call recording (ENC-380). */
class FakeCacCredentialPort : CacCredentialPort {
    var storedPassword: String? = null
        private set

    var saveCallCount: Int = 0
        private set

    var clearCallCount: Int = 0
        private set

    var wipeCallCount: Int = 0
        private set

    var getCallCount: Int = 0
        private set

    override suspend fun getCacMcpPassword(): String? {
        getCallCount++
        return storedPassword?.takeIf { it.isNotBlank() }
    }

    override suspend fun saveCacMcpPassword(password: String) {
        saveCallCount++
        storedPassword = password.trim().takeIf { it.isNotBlank() }
    }

    override suspend fun clearCacMcpPassword() {
        clearCallCount++
        storedPassword = null
    }

    override suspend fun wipeCacMcpPassword() {
        wipeCallCount++
        storedPassword = null
    }
}
