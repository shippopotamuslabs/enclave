package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.ByokVaultPort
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
    var listResult: List<ByokVaultCredential> = emptyList(),
) : ByokVaultPort {
    val enrollCalls = mutableListOf<Triple<ApiProvider, String, String>>()
    val deleteCalls = mutableListOf<String>()
    var enrollFailure: Throwable? = null
    var deleteFailure: Throwable? = null

    override suspend fun enroll(
        provider: ApiProvider,
        label: String,
        apiKey: String,
    ): ByokVaultCredential {
        enrollCalls += Triple(provider, label, apiKey)
        enrollFailure?.let { throw it }
        return enrolled
    }

    override suspend fun list(): List<ByokVaultCredential> = listResult.ifEmpty { listOf(enrolled) }

    override suspend fun delete(vaultCredentialId: String) {
        deleteCalls += vaultCredentialId
        deleteFailure?.let { throw it }
    }
}
