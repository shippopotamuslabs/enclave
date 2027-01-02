package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SaveByokCredentialUseCaseTest {
    @Test
    fun `blank key saves locally through the local save even signed out`() =
        runTest {
            val enroll = RecordingEnrollUseCase()
            val repository = FakeApiModelPort()
            val saveLocal = RecordingSaveLocalUseCase()
            val useCase = SaveByokCredentialUseCaseImpl(enroll, saveLocal, repository)

            val outcome =
                useCase(
                    credentials = credentials(provider = ApiProvider.ANTHROPIC),
                    apiKey = "",
                    isSignedIn = false,
                )

            val saved = outcome as SaveByokCredentialOutcome.SavedLocally
            assertEquals(ApiCredentialsId("local-1"), saved.localCredentialsId)
            assertEquals(1, saveLocal.calls.size)
            assertEquals("", saveLocal.calls.single().second)
            assertTrue(enroll.calls.isEmpty())
        }

    @Test
    fun `signed-out typed key is blocked with no save of any kind`() =
        runTest {
            val enroll = RecordingEnrollUseCase()
            val repository = FakeApiModelPort()
            val saveLocal = RecordingSaveLocalUseCase()
            val useCase = SaveByokCredentialUseCaseImpl(enroll, saveLocal, repository)

            val outcome =
                useCase(
                    credentials = credentials(),
                    apiKey = "sk-typed",
                    isSignedIn = false,
                )

            val blocked = outcome as SaveByokCredentialOutcome.Blocked
            assertEquals(VaultBlockedReason.AUTH_UNAUTHENTICATED, blocked.reason.reasonCode)
            assertEquals("Sign in to store your provider key in your vault.", blocked.reason.message)
            assertEquals(VaultRowShape.NEW_CREDENTIAL, blocked.reason.rowShape)
            assertTrue(enroll.calls.isEmpty())
            assertTrue(saveLocal.calls.isEmpty())
        }

    @Test
    fun `signed-in unsupported provider typed key is blocked with no save of any kind`() =
        runTest {
            val enroll = RecordingEnrollUseCase()
            val repository = FakeApiModelPort()
            val saveLocal = RecordingSaveLocalUseCase()
            val useCase = SaveByokCredentialUseCaseImpl(enroll, saveLocal, repository)

            val outcome =
                useCase(
                    credentials = credentials(provider = ApiProvider.ANTHROPIC),
                    apiKey = "sk-ant",
                    isSignedIn = true,
                )

            val blocked = outcome as SaveByokCredentialOutcome.Blocked
            assertEquals(VaultBlockedReason.PROVIDER_UNSUPPORTED, blocked.reason.reasonCode)
            assertEquals(
                "Anthropic cloud chat is not available through Enclave functions yet.",
                blocked.reason.message,
            )
            assertTrue(enroll.calls.isEmpty())
            assertTrue(saveLocal.calls.isEmpty())
        }

    @Test
    fun `signed-out typed key over a vaulted row reports the vaulted row shape`() =
        runTest {
            val useCase =
                SaveByokCredentialUseCaseImpl(
                    RecordingEnrollUseCase(),
                    RecordingSaveLocalUseCase(),
                    FakeApiModelPort(),
                )

            val outcome =
                useCase(
                    credentials =
                        credentials(
                            id = "local-9",
                            alias = ByokVaultCredentialMarker.aliasFor("cred-old"),
                        ),
                    apiKey = "sk-typed",
                    isSignedIn = false,
                )

            val blocked = outcome as SaveByokCredentialOutcome.Blocked
            assertEquals(VaultRowShape.VAULTED_CREDENTIAL, blocked.reason.rowShape)
        }

    @Test
    fun `signed-out typed key over a legacy row reports the legacy row shape`() =
        runTest {
            val useCase =
                SaveByokCredentialUseCaseImpl(
                    RecordingEnrollUseCase(),
                    RecordingSaveLocalUseCase(),
                    FakeApiModelPort(),
                )

            val outcome =
                useCase(
                    credentials = credentials(id = "local-9", alias = "api-local-9"),
                    apiKey = "sk-typed",
                    isSignedIn = false,
                )

            val blocked = outcome as SaveByokCredentialOutcome.Blocked
            assertEquals(VaultRowShape.LEGACY_DEVICE_CREDENTIAL, blocked.reason.rowShape)
        }

    @Test
    fun `eligible typed key enrolls and resolves the new row id by vaulted alias`() =
        runTest {
            val metadata =
                ByokVaultCredential(
                    id = "cred-1",
                    provider = ApiProvider.OPENAI,
                    label = "Main",
                    createdAtMs = 42L,
                )
            val enroll = RecordingEnrollUseCase(result = metadata)
            val repository = FakeApiModelPort()
            repository.seedCredentials(
                listOf(
                    ApiCredentials(
                        id = ApiCredentialsId("local-7"),
                        displayName = "Main",
                        provider = ApiProvider.OPENAI,
                        credentialAlias = ByokVaultCredentialMarker.aliasFor("cred-1"),
                        encryptedApiKey = null,
                    ),
                ),
            )
            val saveLocal = RecordingSaveLocalUseCase()
            val useCase = SaveByokCredentialUseCaseImpl(enroll, saveLocal, repository)

            val outcome =
                useCase(
                    credentials = credentials(alias = "openai"),
                    apiKey = "sk-typed",
                    isSignedIn = true,
                )

            val enrolled = outcome as SaveByokCredentialOutcome.Enrolled
            assertEquals(metadata, enrolled.metadata)
            assertEquals(ApiCredentialsId("local-7"), enrolled.localCredentialsId)
            assertTrue(saveLocal.calls.isEmpty())
            val args = enroll.calls.single()
            assertEquals(ApiProvider.OPENAI, args.provider)
            assertEquals("Main", args.label)
            assertEquals("sk-typed", args.apiKey)
            assertEquals(null, args.existingCredentialsId)
            assertEquals(null, args.baseUrl)
            assertEquals("openai", args.previousCredentialAlias)
        }

    @Test
    fun `typed key over a legacy row enrolls with the existing id passed through`() =
        runTest {
            val enroll = RecordingEnrollUseCase()
            val saveLocal = RecordingSaveLocalUseCase()
            val useCase =
                SaveByokCredentialUseCaseImpl(enroll, saveLocal, FakeApiModelPort())

            val outcome =
                useCase(
                    credentials = credentials(id = "local-9", alias = "api-local-9"),
                    apiKey = "sk-new",
                    isSignedIn = true,
                )

            val enrolled = outcome as SaveByokCredentialOutcome.Enrolled
            assertEquals(ApiCredentialsId("local-9"), enrolled.localCredentialsId)
            val args = enroll.calls.single()
            assertEquals(ApiCredentialsId("local-9"), args.existingCredentialsId)
            assertEquals("api-local-9", args.previousCredentialAlias)
            assertEquals(null, args.baseUrl)
            assertTrue(saveLocal.calls.isEmpty())
        }

    @Test
    fun `signed-in custom base URL typed key is blocked with no enroll and no local save`() =
        runTest {
            val enroll = RecordingEnrollUseCase()
            val repository = FakeApiModelPort()
            val saveLocal = RecordingSaveLocalUseCase()
            val useCase = SaveByokCredentialUseCaseImpl(enroll, saveLocal, repository)

            val outcome =
                useCase(
                    credentials = credentials(baseUrl = "https://opencode.example/v1"),
                    apiKey = "sk-typed",
                    isSignedIn = true,
                )

            val blocked = outcome as SaveByokCredentialOutcome.Blocked
            assertEquals(VaultBlockedReason.CUSTOM_BASE_URL_UNSUPPORTED, blocked.reason.reasonCode)
            assertEquals(
                "Custom base URLs aren't supported for vault-stored OpenAI credentials. " +
                    "Clear the Base URL field to store the key in your vault.",
                blocked.reason.message,
            )
            assertEquals(VaultRowShape.NEW_CREDENTIAL, blocked.reason.rowShape)
            assertTrue(enroll.calls.isEmpty())
            assertTrue(saveLocal.calls.isEmpty())
        }

    @Test
    fun `signed-out custom base URL typed key reports the auth block first`() =
        runTest {
            val enroll = RecordingEnrollUseCase()
            val useCase =
                SaveByokCredentialUseCaseImpl(enroll, RecordingSaveLocalUseCase(), FakeApiModelPort())

            val outcome =
                useCase(
                    credentials = credentials(baseUrl = "https://opencode.example/v1"),
                    apiKey = "sk-typed",
                    isSignedIn = false,
                )

            val blocked = outcome as SaveByokCredentialOutcome.Blocked
            assertEquals(VaultBlockedReason.AUTH_UNAUTHENTICATED, blocked.reason.reasonCode)
            assertTrue(enroll.calls.isEmpty())
        }

    @Test
    fun `signed-in default base URL typed key still enrolls`() =
        runTest {
            val enroll = RecordingEnrollUseCase()
            val repository = seededEnrolledRepository()
            val useCase =
                SaveByokCredentialUseCaseImpl(enroll, RecordingSaveLocalUseCase(), repository)

            val outcome =
                useCase(
                    credentials =
                        credentials(
                            provider = ApiProvider.OPENROUTER,
                            baseUrl = ApiProvider.OPENROUTER.defaultBaseUrl(),
                        ),
                    apiKey = "sk-typed",
                    isSignedIn = true,
                )

            assertTrue(outcome is SaveByokCredentialOutcome.Enrolled)
            assertEquals(1, enroll.calls.size)
        }

    @Test
    fun `signed-in ZAI coding preset typed key still enrolls`() =
        runTest {
            val enroll = RecordingEnrollUseCase()
            val repository = seededEnrolledRepository()
            val useCase =
                SaveByokCredentialUseCaseImpl(enroll, RecordingSaveLocalUseCase(), repository)

            val outcome =
                useCase(
                    credentials =
                        credentials(
                            provider = ApiProvider.ZAI,
                            baseUrl = com.browntowndev.enclave.domain.model.inference.ZaiEndpoint.CODING.baseUrl,
                        ),
                    apiKey = "sk-typed",
                    isSignedIn = true,
                )

            assertTrue(outcome is SaveByokCredentialOutcome.Enrolled)
            assertEquals(1, enroll.calls.size)
        }

    @Test
    fun `enroll persistence failure propagates unchanged`() =
        runTest {
            val cause = IllegalStateException("db boom")
            val failure = VaultEnrollPersistenceException(cause)
            val enroll = RecordingEnrollUseCase(failure = failure)
            val useCase =
                SaveByokCredentialUseCaseImpl(enroll, RecordingSaveLocalUseCase(), FakeApiModelPort())

            val thrown =
                runCatching {
                    useCase(
                        credentials = credentials(),
                        apiKey = "sk-typed",
                        isSignedIn = true,
                    )
                }.exceptionOrNull()

            assertSame(failure, thrown)
        }

    @Test
    fun `missing enrolled row after enroll fails`() =
        runTest {
            val enroll = RecordingEnrollUseCase()
            val useCase =
                SaveByokCredentialUseCaseImpl(enroll, RecordingSaveLocalUseCase(), FakeApiModelPort())

            val thrown =
                runCatching {
                    useCase(
                        credentials = credentials(),
                        apiKey = "sk-typed",
                        isSignedIn = true,
                    )
                }.exceptionOrNull()

            assertTrue(thrown is IllegalStateException, "$thrown")
            assertEquals("Enrolled vault credential row not found", thrown?.message)
        }


    private fun seededEnrolledRepository(): FakeApiModelPort =
        FakeApiModelPort().apply {
            seedCredentials(
                listOf(
                    ApiCredentials(
                        id = ApiCredentialsId("local-7"),
                        displayName = "Main",
                        provider = ApiProvider.OPENAI,
                        credentialAlias = ByokVaultCredentialMarker.aliasFor("cred-1"),
                        encryptedApiKey = null,
                    ),
                ),
            )
        }

    private fun credentials(
        id: String = "",
        provider: ApiProvider = ApiProvider.OPENAI,
        alias: String = "openai",
        baseUrl: String? = null,
    ) =
        ApiCredentials(
            id = ApiCredentialsId(id),
            displayName = "Main",
            provider = provider,
            baseUrl = baseUrl,
            credentialAlias = alias,
        )

    private class RecordingEnrollUseCase(
        var result: ByokVaultCredential =
            ByokVaultCredential(
                id = "cred-1",
                provider = ApiProvider.OPENAI,
                label = "Main",
                createdAtMs = 42L,
            ),
        var failure: Throwable? = null,
    ) : EnrollByokVaultCredentialUseCase {
        data class Args(
            val provider: ApiProvider,
            val label: String,
            val apiKey: String,
            val existingCredentialsId: ApiCredentialsId?,
            val baseUrl: String?,
            val previousCredentialAlias: String?,
        )

        val calls = mutableListOf<Args>()

        override suspend fun invoke(
            provider: ApiProvider,
            label: String,
            apiKey: String,
            existingCredentialsId: ApiCredentialsId?,
            baseUrl: String?,
            previousCredentialAlias: String?,
        ): ByokVaultCredential {
            calls += Args(provider, label, apiKey, existingCredentialsId, baseUrl, previousCredentialAlias)
            failure?.let { throw it }
            return result
        }
    }

    private class RecordingSaveLocalUseCase : SaveApiCredentialsUseCase {
        val calls = mutableListOf<Pair<ApiCredentials, String>>()

        override suspend fun invoke(
            credentials: ApiCredentials,
            apiKey: String,
            sourceCredentialAlias: String?,
        ): ApiCredentialsId {
            calls += credentials to apiKey
            return ApiCredentialsId("local-1")
        }
    }
}
