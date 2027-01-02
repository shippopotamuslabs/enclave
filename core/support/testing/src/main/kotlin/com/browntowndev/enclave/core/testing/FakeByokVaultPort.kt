package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.ByokVaultPort
import com.browntowndev.enclave.application.port.inference.CacBackupCredential
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.OpenAiApiMode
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
    val enrollBaseUrlCalls = mutableListOf<String?>()
    val enrollModeCalls = mutableListOf<OpenAiApiMode?>()
    val enrollByServerIdCalls = mutableListOf<Triple<String, String, String>>()
    val enrollSupersedesCalls = mutableListOf<String?>()
    val enrollByServerIdSupersedesCalls = mutableListOf<String?>()
    data class UpdateCall(
        val vaultCredentialId: String,
        val label: String?,
        val baseUrl: String?,
        val openaiApiMode: OpenAiApiMode?,
        val provider: ApiProvider = ApiProvider.OPENAI,
    )
    val updateCalls = mutableListOf<UpdateCall>()
    var updated: ByokVaultCredential? = null
    var updateFailure: Throwable? = null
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
        baseUrl: String?,
        openaiApiMode: OpenAiApiMode?,
    ): ByokVaultCredential {
        enrollCalls += Triple(provider, label, apiKey)
        enrollSupersedesCalls += supersedesCredentialId
        enrollBaseUrlCalls += baseUrl
        enrollModeCalls += openaiApiMode
        enrollFailure?.let { throw it }
        return enrolled.copy(
            baseUrl = baseUrl ?: enrolled.baseUrl,
            openaiApiMode = openaiApiMode ?: enrolled.openaiApiMode,
        )
    }

    override suspend fun updateMetadata(
        vaultCredentialId: String,
        provider: ApiProvider,
        label: String?,
        baseUrl: String?,
        openaiApiMode: OpenAiApiMode?,
    ): ByokVaultCredential {
        updateCalls += UpdateCall(vaultCredentialId, label, baseUrl, openaiApiMode, provider)
        updateFailure?.let { throw it }
        return updated ?: enrolled.copy(
            id = vaultCredentialId,
            label = label ?: enrolled.label,
            baseUrl = baseUrl,
            openaiApiMode = openaiApiMode,
        )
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
