package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeByokVaultPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ByokVaultCredentialUseCasesTest {
    @Test
    fun `enroll saves a metadata-only local row with no key material`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val useCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository)

            val result = useCase(ApiProvider.OPENAI, "Main", "sk-device-key")

            assertEquals("cred-1", result.id)
            assertEquals(
                listOf(Triple(ApiProvider.OPENAI, "Main", "sk-device-key")),
                vaultPort.enrollCalls,
            )
            val saved = repository.saveCredentialsCalls.single()
            assertEquals("", saved.apiKey)
            assertEquals(
                ByokVaultCredentialMarker.aliasFor("cred-1"),
                saved.credentials.credentialAlias,
            )
            assertNull(saved.credentials.encryptedApiKey)
        }

    @Test
    fun `delete removes server credential then local metadata row`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val localRow =
                ApiCredentials(
                    id = ApiCredentialsId("local-9"),
                    displayName = "Main",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = ByokVaultCredentialMarker.aliasFor("cred-1"),
                    encryptedApiKey = null,
                )
            repository.saveCredentials(localRow, "")
            val useCase = DeleteByokVaultCredentialUseCaseImpl(vaultPort, repository)

            useCase("cred-1")

            assertEquals(listOf("cred-1"), vaultPort.deleteCalls)
            assertTrue(repository.deleteCredentialsCalls.contains(ApiCredentialsId("local-9")))
        }
}
