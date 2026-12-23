@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (DocumentSnapshot), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.FakeLiveVoiceProviderDao
import com.browntowndev.enclave.core.infrastructure.data.FakeTtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.testFirestoreSyncDaos
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Characterization for the field-identical TTS / live-voice provider sync
 * handlers (ENC-942 dedupe): pins the shared Firestore mapping (keys,
 * defaults, encrypted-field handling) and the upsertLocal merge rule —
 * an incoming doc that is not newer than the local row writes nothing but
 * still reports [UpsertLocalOutcome.Applied].
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class VoiceProviderSyncHandlersCharacterizationTest {
    private val ttsEntity =
        TtsProviderEntity(
            id = "tts-1",
            displayName = "My Voice",
            provider = ApiProvider.ANTHROPIC,
            voiceName = "nova",
            modelName = "tts-1",
            baseUrl = "https://example.test/tts",
            credentialAlias = "alias-tts",
            updatedAt = 42L,
            deleted = false,
        )

    private val liveVoiceEntity =
        LiveVoiceProviderEntity(
            id = "lv-1",
            displayName = "My Voice",
            provider = ApiProvider.ANTHROPIC,
            voiceName = "nova",
            modelName = "tts-1",
            baseUrl = "https://example.test/tts",
            credentialAlias = "alias-tts",
            updatedAt = 42L,
            deleted = false,
        )

    @Test
    fun `toFirestore emits the shared voice-provider field set on both handlers`() =
        runTest {
            val ttsPayload = TtsProviderSyncHandler(testSyncContext()).toFirestore(ttsEntity)
            val livePayload =
                LiveVoiceProviderSyncHandler(testSyncContext()).toFirestore(liveVoiceEntity)

            val expectedKeys =
                setOf(
                    "display_name",
                    "provider",
                    "voice_name",
                    "model_name",
                    "base_url",
                    "credential_alias",
                    "updated_at",
                    "deleted",
                )
            assertEquals(expectedKeys, ttsPayload.keys)
            assertEquals(expectedKeys, livePayload.keys)
            assertEquals(ttsPayload, livePayload)

            // FakeLocalDataEncryptionService envelopes plaintext as prefix+value
            // (see CryptoAtRestEncryptionService.ENVELOPE_PREFIX).
            assertEquals("PCENC:v1:aes-gcm:My Voice", ttsPayload["display_name"])
            assertEquals("ANTHROPIC", ttsPayload["provider"])
            assertEquals("PCENC:v1:aes-gcm:nova", ttsPayload["voice_name"])
            assertEquals("PCENC:v1:aes-gcm:tts-1", ttsPayload["model_name"])
            assertEquals("PCENC:v1:aes-gcm:https://example.test/tts", ttsPayload["base_url"])
            // credentialAlias travels unencrypted.
            assertEquals("alias-tts", ttsPayload["credential_alias"])
            assertEquals(42L, ttsPayload["updated_at"])
            assertEquals(false, ttsPayload["deleted"])
        }

    @Test
    fun `toFirestore keeps absent model and base url as null values`() =
        runTest {
            val sparse = ttsEntity.copy(modelName = null, baseUrl = null)
            val payload = TtsProviderSyncHandler(testSyncContext()).toFirestore(sparse)
            assertTrue(payload.containsKey("model_name"))
            assertNull(payload["model_name"])
            assertTrue(payload.containsKey("base_url"))
            assertNull(payload["base_url"])
        }

    @Test
    fun `fromFirestore reads the shared fields on both handlers`() {
        val data =
            mapOf<String, Any?>(
                "display_name" to "PCENC:v1:aes-gcm:My Voice",
                "provider" to "OPENAI",
                "voice_name" to "PCENC:v1:aes-gcm:nova",
                "model_name" to "PCENC:v1:aes-gcm:tts-1",
                "base_url" to "PCENC:v1:aes-gcm:https://example.test/tts",
                "credential_alias" to "alias-tts",
                "updated_at" to 42L,
                "deleted" to true,
            )

        val tts =
            TtsProviderSyncHandler(testSyncContext())
                .fromFirestore(mockDocument("tts-1", "tts_providers", data))
        assertEquals(
            ttsEntity.copy(
                id = "tts-1",
                displayName = "PCENC:v1:aes-gcm:My Voice",
                provider = ApiProvider.OPENAI,
                voiceName = "PCENC:v1:aes-gcm:nova",
                modelName = "PCENC:v1:aes-gcm:tts-1",
                baseUrl = "PCENC:v1:aes-gcm:https://example.test/tts",
                deleted = true,
            ),
            tts,
        )

        val liveVoice =
            LiveVoiceProviderSyncHandler(testSyncContext())
                .fromFirestore(mockDocument("lv-1", "live_voice_providers", data))
        assertEquals(
            liveVoiceEntity.copy(
                id = "lv-1",
                displayName = "PCENC:v1:aes-gcm:My Voice",
                provider = ApiProvider.OPENAI,
                voiceName = "PCENC:v1:aes-gcm:nova",
                modelName = "PCENC:v1:aes-gcm:tts-1",
                baseUrl = "PCENC:v1:aes-gcm:https://example.test/tts",
                deleted = true,
            ),
            liveVoice,
        )
    }

    @Test
    fun `fromFirestore defaults missing fields identically on both handlers`() {
        val empty = emptyMap<String, Any?>()

        val tts =
            TtsProviderSyncHandler(testSyncContext())
                .fromFirestore(mockDocument("tts-blank", "tts_providers", empty))
        assertEquals(
            TtsProviderEntity(
                id = "tts-blank",
                displayName = "",
                provider = ApiProvider.OPENAI,
                voiceName = "",
                modelName = null,
                baseUrl = null,
                credentialAlias = "",
                updatedAt = 0L,
                deleted = false,
            ),
            tts,
        )

        val liveVoice =
            LiveVoiceProviderSyncHandler(testSyncContext())
                .fromFirestore(mockDocument("lv-blank", "live_voice_providers", empty))
        assertEquals(
            LiveVoiceProviderEntity(
                id = "lv-blank",
                displayName = "",
                provider = ApiProvider.OPENAI,
                voiceName = "",
                modelName = null,
                baseUrl = null,
                credentialAlias = "",
                updatedAt = 0L,
                deleted = false,
            ),
            liveVoice,
        )
    }

    @Test
    fun `upsertLocal writes pendingSync cleared when no local row exists`() =
        runTest {
            val ttsDao = FakeTtsProviderDao()
            val ttsHandler =
                TtsProviderSyncHandler(
                    testSyncContext(daos = testFirestoreSyncDaos(ttsProviderDao = ttsDao)),
                )
            val outcome =
                ttsHandler.upsertLocal(
                    ttsEntity.copy(pendingSync = 2),
                    mockk<DocumentSnapshot>(relaxed = true),
                    overwrite = false,
                )
            assertEquals(UpsertLocalOutcome.Applied, outcome)
            assertEquals(ttsEntity.copy(pendingSync = 0), ttsDao.providersById[ttsEntity.id])

            val liveVoiceDao = FakeLiveVoiceProviderDao()
            val liveVoiceHandler =
                LiveVoiceProviderSyncHandler(
                    testSyncContext(daos = testFirestoreSyncDaos(liveVoiceProviderDao = liveVoiceDao)),
                )
            val liveOutcome =
                liveVoiceHandler.upsertLocal(
                    liveVoiceEntity.copy(pendingSync = 2),
                    mockk<DocumentSnapshot>(relaxed = true),
                    overwrite = false,
                )
            assertEquals(UpsertLocalOutcome.Applied, liveOutcome)
            assertEquals(
                liveVoiceEntity.copy(pendingSync = 0),
                liveVoiceDao.providersById[liveVoiceEntity.id],
            )
        }

    @Test
    fun `upsertLocal keeps the newer local row and still reports Applied`() =
        runTest {
            val ttsDao = FakeTtsProviderDao()
            val localNewer = ttsEntity.copy(displayName = "Local Newer", updatedAt = 100L)
            ttsDao.upsertTtsProvider(localNewer)
            val ttsHandler =
                TtsProviderSyncHandler(
                    testSyncContext(daos = testFirestoreSyncDaos(ttsProviderDao = ttsDao)),
                )

            val outcome =
                ttsHandler.upsertLocal(
                    ttsEntity.copy(displayName = "Remote Older", updatedAt = 50L),
                    mockk<DocumentSnapshot>(relaxed = true),
                    overwrite = false,
                )

            assertEquals(UpsertLocalOutcome.Applied, outcome)
            assertEquals(localNewer, ttsDao.providersById[ttsEntity.id])
        }

    @Test
    fun `upsertLocal applies an equally-aged remote doc`() =
        runTest {
            val liveVoiceDao = FakeLiveVoiceProviderDao()
            liveVoiceDao.upsertLiveVoiceProvider(
                liveVoiceEntity.copy(displayName = "Local", updatedAt = 42L),
            )
            val handler =
                LiveVoiceProviderSyncHandler(
                    testSyncContext(daos = testFirestoreSyncDaos(liveVoiceProviderDao = liveVoiceDao)),
                )

            val outcome =
                handler.upsertLocal(
                    liveVoiceEntity.copy(displayName = "Remote", updatedAt = 42L),
                    mockk<DocumentSnapshot>(relaxed = true),
                    overwrite = false,
                )

            assertEquals(UpsertLocalOutcome.Applied, outcome)
            assertEquals(
                liveVoiceEntity.copy(displayName = "Remote", updatedAt = 42L, pendingSync = 0),
                liveVoiceDao.providersById[liveVoiceEntity.id],
            )
        }

    private fun mockDocument(
        entityId: String,
        collection: String,
        data: Map<String, Any?>,
    ): DocumentSnapshot {
        val parent = mockk<CollectionReference>(relaxed = true)
        every { parent.id } returns collection
        val reference = mockk<DocumentReference>(relaxed = true)
        every { reference.parent } returns parent
        val doc = mockk<DocumentSnapshot>(relaxed = true)
        every { doc.id } returns entityId
        every { doc.reference } returns reference
        // Absent-field defaults first (relaxed mocks would otherwise return
        // ""/0 for these); per-field stubs below override them.
        every { doc.getString(any<String>()) } returns null
        every { doc.getLong(any<String>()) } returns null
        every { doc.getBoolean(any<String>()) } returns null
        every { doc.getBlob(any<String>()) } returns null
        data.forEach { (field, value) ->
            when (value) {
                is String -> every { doc.getString(field) } returns value
                is Long -> every { doc.getLong(field) } returns value
                is Boolean -> every { doc.getBoolean(field) } returns value
                null -> every { doc.getString(field) } returns null
            }
        }
        return doc
    }
}
