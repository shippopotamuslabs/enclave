package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.core.infrastructure.data.security.PrefixLocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceLockedException
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.application.port.repository.ActiveStudioGeneration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class ActiveStudioGenerationPersistenceEncryptionTest {
    @Test
    fun persistStoresCiphertextAndLoadReturnsPrompt() =
        runTest {
            val dataStore = InMemoryPreferencesDataStore()
            val persistence =
                ActiveStudioGenerationPersistence(
                    dataStore = dataStore,
                    localEncryption = PrefixLocalDataEncryptionService(),
                )
            val generation = sample(prompt = "draw the private vault")

            persistence.persist(generation)

            val stored = dataStore.data.first()[activeGenerationKey]
            assertTrue(stored?.startsWith("PCENC:v1:aes-gcm:") == true)
            assertFalse(stored!!.contains("draw the private vault"))
            assertEquals("draw the private vault", persistence.load()?.prompt)
        }

    @Test
    fun loadOfLegacyPlaintextWhileLockedThrows() =
        runTest {
            val plaintext = ActiveStudioGenerationCodec.encode(sample(prompt = "legacy prompt"))
            val dataStore =
                InMemoryPreferencesDataStore(
                    preferencesOf(activeGenerationKey to plaintext),
                )
            val persistence =
                ActiveStudioGenerationPersistence(
                    dataStore = dataStore,
                    localEncryption = PrefixLocalDataEncryptionService(unlocked = false),
                )

            val thrown =
                try {
                    persistence.load()
                    null
                } catch (error: Throwable) {
                    error
                }
            assertTrue(thrown is SensitivePersistenceLockedException)
            assertFalse(thrown?.message.orEmpty().contains("legacy prompt"))
        }

    @Test
    fun loadRewritesLegacyPlaintextOnceTheVaultIsUnlocked() =
        runTest {
            val plaintext = ActiveStudioGenerationCodec.encode(sample(prompt = "legacy prompt"))
            val dataStore =
                InMemoryPreferencesDataStore(
                    preferencesOf(activeGenerationKey to plaintext),
                )
            val persistence =
                ActiveStudioGenerationPersistence(
                    dataStore = dataStore,
                    localEncryption = PrefixLocalDataEncryptionService(),
                )

            assertEquals("legacy prompt", persistence.load()?.prompt)
            val stored = dataStore.data.first()[activeGenerationKey]
            assertTrue(stored?.startsWith("PCENC:v1:aes-gcm:") == true)
            assertFalse(stored!!.contains("legacy prompt"))
        }

    @Test
    fun persistWhileLockedThrowsSensitivePersistenceLockedException() =
        runTest {
            val persistence =
                ActiveStudioGenerationPersistence(
                    dataStore = InMemoryPreferencesDataStore(),
                    localEncryption = PrefixLocalDataEncryptionService(unlocked = false),
                )

            val thrown =
                try {
                    persistence.persist(sample(prompt = "secret prompt"))
                    null
                } catch (error: Throwable) {
                    error
                }

            assertTrue(thrown is SensitivePersistenceLockedException)
            assertFalse(thrown?.message.orEmpty().contains("secret prompt"))
        }

    @Test
    fun loadOfMalformedEnvelopeReturnsNull() =
        runTest {
            val dataStore =
                InMemoryPreferencesDataStore(
                    preferencesOf(activeGenerationKey to "PCENC:v1:aes-gcm:%%%"),
                )
            val persistence =
                ActiveStudioGenerationPersistence(
                    dataStore = dataStore,
                    localEncryption = PrefixLocalDataEncryptionService(),
                )

            assertNull(persistence.load())
        }

    private fun sample(prompt: String) =
        ActiveStudioGeneration(
            id = "gen-1",
            prompt = prompt,
            mediaType = MediaCapability.IMAGE,
            settings = ImageGenerationSettings(),
        )

    private companion object {
        val activeGenerationKey = stringPreferencesKey("studio_active_generation")
    }
}
