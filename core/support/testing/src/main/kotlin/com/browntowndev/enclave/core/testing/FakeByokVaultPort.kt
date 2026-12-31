package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.ByokVaultPort
import com.browntowndev.enclave.application.port.inference.CacBackupCredential
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.inference.ApiProvider

/** Fake [ByokVaultPort] (ENC-1159): records calls, returns canned metadata. */
class FakeByokVaultPort(
    var enrolled: ByokVaultCredential =
        ByokVaultCredential(
            id = "cred-1",
            provider = ApiProvider.OPENAI,
            label = "Main",
            createdAtMs = 42L,
        ),
) : ByokVaultPort {
    val enrollCalls = mutableListOf<Triple<ApiProvider, String, String>>()
    val enrollByServerIdCalls = mutableListOf<Triple<String, String, String>>()
    val enrollSupersedesCalls = mutableListOf<String?>()
    val enrollByServerIdSupersedesCalls = mutableListOf<String?>()
    var enrolledByServerId: String = "cred-server-1"
    val deleteCalls = mutableListOf<String>()
    var enrollFailure: Throwable? = null
    var deleteFailure: Throwable? = null
    var cacBackup: CacBackupCredential? = null
    var fetchCacBackupFailure: Throwable? = null
    var fetchCacBackupCallCount: Int = 0
        private set
    val deleteAllCacCalls = mutableListOf<String?>()
    var deleteAllCacFailure: Throwable? = null
    var fetchCacBackupHook: (suspend () -> Unit)? = null

    override suspend fun enroll(
        provider: ApiProvider,
        label: String,
        apiKey: String,
        supersedesCredentialId: String?,
    ): ByokVaultCredential {
        enrollCalls += Triple(provider, label, apiKey)
        enrollSupersedesCalls += supersedesCredentialId
        enrollFailure?.let { throw it }
        return enrolled
    }

    override suspend fun enrollWithServerProviderId(
        serverProviderId: String,
        label: String,
        apiKey: String,
        supersedesCredentialId: String?,
    ): String {
        enrollByServerIdCalls += Triple(serverProviderId, label, apiKey)
        enrollByServerIdSupersedesCalls += supersedesCredentialId
        enrollFailure?.let { throw it }
        return enrolledByServerId
    }

    override suspend fun delete(vaultCredentialId: String) {
        deleteCalls += vaultCredentialId
        deleteFailure?.let { throw it }
    }

    override suspend fun fetchCacBackup(): CacBackupCredential? {
        fetchCacBackupCallCount++
        fetchCacBackupHook?.invoke()
        fetchCacBackupFailure?.let { throw it }
        return cacBackup
    }

    override suspend fun deleteAllCacBackups(exceptCredentialId: String?) {
        deleteAllCacCalls += exceptCredentialId
        deleteAllCacFailure?.let { throw it }
    }
}
