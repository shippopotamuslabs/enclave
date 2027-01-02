package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.OpenAiApiMode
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
            val useCase = SaveByokCredentialUseCaseImpl(enroll, saveLocal, repository, RecordingUpdateUseCase())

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
            val useCase = SaveByokCredentialUseCaseImpl(enroll, saveLocal, repository, RecordingUpdateUseCase())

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
            val useCase = SaveByokCredentialUseCaseImpl(enroll, saveLocal, repository, RecordingUpdateUseCase())

            val outcome =
                useCase(
                    credentials = credentials(provider = ApiProvider.FAL),
                    apiKey = "sk-fal",
                    isSignedIn = true,
                )

            val blocked = outcome as SaveByokCredentialOutcome.Blocked
            assertEquals(VaultBlockedReason.PROVIDER_UNSUPPORTED, blocked.reason.reasonCode)
            assertEquals(
                "fal.ai cloud chat is not available through Enclave functions yet.",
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
                    RecordingUpdateUseCase(),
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
                    RecordingUpdateUseCase(),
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
            val useCase = SaveByokCredentialUseCaseImpl(enroll, saveLocal, repository, RecordingUpdateUseCase())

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
                SaveByokCredentialUseCaseImpl(enroll, saveLocal, FakeApiModelPort(), RecordingUpdateUseCase())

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
    fun `enroll persistence failure propagates unchanged`() =
        runTest {
            val cause = IllegalStateException("db boom")
            val failure = VaultEnrollPersistenceException(cause)
            val enroll = RecordingEnrollUseCase(failure = failure)
            val useCase =
                SaveByokCredentialUseCaseImpl(enroll, RecordingSaveLocalUseCase(), FakeApiModelPort(), RecordingUpdateUseCase())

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
                SaveByokCredentialUseCaseImpl(enroll, RecordingSaveLocalUseCase(), FakeApiModelPort(), RecordingUpdateUseCase())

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

    @Test
    fun `typed key threads baseUrl and openaiApiMode into enroll`() =
        runTest {
            val enroll = RecordingEnrollUseCase()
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
            val useCase =
                SaveByokCredentialUseCaseImpl(enroll, RecordingSaveLocalUseCase(), repository, RecordingUpdateUseCase())

            useCase(
                credentials =
                    credentials(
                        baseUrl = "https://proxy.example.test/v1",
                        openaiApiMode = OpenAiApiMode.CHAT_COMPLETIONS,
                    ),
                apiKey = "sk-typed",
                isSignedIn = true,
            )

            val args = enroll.calls.single()
            assertEquals("https://proxy.example.test/v1", args.baseUrl)
            assertEquals(OpenAiApiMode.CHAT_COMPLETIONS, args.openaiApiMode)
        }

    @Test
    fun `blank key on a signed-in vaulted row updates vault metadata`() =
        runTest {
            val enroll = RecordingEnrollUseCase()
            val update =
                RecordingUpdateUseCase(
                    result =
                        ByokVaultCredential(
                            id = "cred-9",
                            provider = ApiProvider.OPENAI,
                            label = "Main",
                            createdAtMs = 42L,
                        ),
                )
            val saveLocal = RecordingSaveLocalUseCase()
            val useCase = SaveByokCredentialUseCaseImpl(enroll, saveLocal, FakeApiModelPort(), update)

            val outcome =
                useCase(
                    credentials =
                        credentials(
                            id = "local-9",
                            alias = ByokVaultCredentialMarker.aliasFor("cred-9"),
                            baseUrl = "https://proxy.example.test/v1",
                            openaiApiMode = OpenAiApiMode.RESPONSES,
                        ),
                    apiKey = "",
                    isSignedIn = true,
                )

            val updated = outcome as SaveByokCredentialOutcome.Updated
            assertEquals(ApiCredentialsId("local-9"), updated.localCredentialsId)
            assertEquals("cred-9", updated.metadata.id)
            val args = update.calls.single()
            assertEquals(ApiCredentialsId("local-9"), args.credentialsId)
            assertEquals("https://proxy.example.test/v1", args.baseUrl)
            assertEquals(OpenAiApiMode.RESPONSES, args.openaiApiMode)
            assertTrue(enroll.calls.isEmpty())
            assertTrue(saveLocal.calls.isEmpty())
        }

    @Test
    fun `blank key on a vaulted row signed out saves locally`() =
        runTest {
            val update = RecordingUpdateUseCase()
            val saveLocal = RecordingSaveLocalUseCase()
            val useCase =
                SaveByokCredentialUseCaseImpl(RecordingEnrollUseCase(), saveLocal, FakeApiModelPort(), update)

            val outcome =
                useCase(
                    credentials =
                        credentials(id = "local-9", alias = ByokVaultCredentialMarker.aliasFor("cred-9")),
                    apiKey = "",
                    isSignedIn = false,
                )

            assertTrue(outcome is SaveByokCredentialOutcome.SavedLocally)
            assertTrue(update.calls.isEmpty())
            assertEquals(1, saveLocal.calls.size)
        }

    @Test
    fun `blank key with a reusable selection saves locally without updating the vault`() =
        runTest {
            val update = RecordingUpdateUseCase()
            val saveLocal = RecordingSaveLocalUseCase()
            val useCase =
                SaveByokCredentialUseCaseImpl(RecordingEnrollUseCase(), saveLocal, FakeApiModelPort(), update)

            val outcome =
                useCase(
                    credentials =
                        credentials(id = "local-9", alias = ByokVaultCredentialMarker.aliasFor("cred-9")),
                    apiKey = "",
                    isSignedIn = true,
                    hasReusableSelection = true,
                )

            assertTrue(outcome is SaveByokCredentialOutcome.SavedLocally)
            assertTrue(update.calls.isEmpty())
            assertEquals(1, saveLocal.calls.size)
        }

    private fun credentials(
        id: String = "",
        provider: ApiProvider = ApiProvider.OPENAI,
        alias: String = "openai",
        baseUrl: String? = null,
        openaiApiMode: OpenAiApiMode? = null,
    ) = ApiCredentials(
        id = ApiCredentialsId(id),
        displayName = "Main",
        provider = provider,
        baseUrl = baseUrl,
        credentialAlias = alias,
        openaiApiMode = openaiApiMode,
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
            val openaiApiMode: OpenAiApiMode?,
        )

        val calls = mutableListOf<Args>()

        override suspend fun invoke(
            provider: ApiProvider,
            label: String,
            apiKey: String,
            existingCredentialsId: ApiCredentialsId?,
            baseUrl: String?,
            previousCredentialAlias: String?,
            openaiApiMode: OpenAiApiMode?,
        ): ByokVaultCredential {
            calls += Args(provider, label, apiKey, existingCredentialsId, baseUrl, previousCredentialAlias, openaiApiMode)
            failure?.let { throw it }
            return result
        }
    }

    private class RecordingUpdateUseCase(
        var result: ByokVaultCredential =
            ByokVaultCredential(
                id = "cred-1",
                provider = ApiProvider.OPENAI,
                label = "Main",
                createdAtMs = 42L,
            ),
    ) : UpdateByokVaultCredentialUseCase {
        data class Args(
            val credentialsId: ApiCredentialsId,
            val provider: ApiProvider,
            val label: String,
            val baseUrl: String?,
            val openaiApiMode: OpenAiApiMode?,
        )

        val calls = mutableListOf<Args>()

        override suspend fun invoke(
            credentialsId: ApiCredentialsId,
            provider: ApiProvider,
            label: String,
            baseUrl: String?,
            openaiApiMode: OpenAiApiMode?,
        ): ByokVaultCredential {
            calls += Args(credentialsId, provider, label, baseUrl, openaiApiMode)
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
