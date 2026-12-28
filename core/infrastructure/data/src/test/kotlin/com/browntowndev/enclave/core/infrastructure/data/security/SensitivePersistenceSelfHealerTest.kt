package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.core.infrastructure.data.security.DecryptFailedException
import com.browntowndev.enclave.core.infrastructure.data.security.MalformedEnvelopeException
import com.browntowndev.enclave.core.infrastructure.data.security.MalformedEnvelopeReason
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SensitivePersistenceSelfHealerTest {

    @Test
    fun repairString_plaintextAndUnlocked_returnsEncryptedEnvelopeAndSanitizedWarning() =
        withRecordingDebugLog { logging ->
            val healer = SensitivePersistenceSelfHealer(FakeLocalDataEncryptionService())

            val result = healer.repairString(messageContentRef, "msg-1", "secret text")

            assertEquals(SensitiveRepairAction.REPAIRED, result.action)
            assertEquals("PCENC:v1:aes-gcm:secret text", result.value)
            val message = logging.warningCalls.last().second
            assertTrue(message.contains("MessageEntity"))
            assertTrue(message.contains("content"))
            assertFalse(message.contains("secret text"))
            assertFalse(message.contains("PCENC:"))
        }

    @Test
    fun repairString_lockedVault_defersAndLeavesValueUnchanged() =
        withRecordingDebugLog { logging ->
            val healer = SensitivePersistenceSelfHealer(LockedLocalDataEncryptionService())

            val result = healer.repairString(messageContentRef, "msg-1", "secret text")

            assertEquals(SensitiveRepairAction.DEFERRED_LOCKED, result.action)
            assertEquals("secret text", result.value)
            assertTrue(logging.warningCalls.any { (_, message) -> message.contains("DEFERRED_LOCKED") })
        }

    @Test
    fun decryptForRead_plaintextLocked_throwsAndDoesNotReturnPlaintext() =
        withRecordingDebugLog { logging ->
            val healer = SensitivePersistenceSelfHealer(LockedLocalDataEncryptionService())
            val secret = "imported-corpus-plaintext"

            val thrown =
                assertThrows(SensitivePersistenceLockedException::class.java) {
                    healer.decryptForRead(messageContentRef, "msg-1", secret)
                }

            assertEquals("Vault locked", thrown.message)
            assertFalse(thrown.message.orEmpty().contains(secret))
            assertTrue(logging.warningCalls.any { (_, message) -> message.contains("DEFERRED_LOCKED") })
            assertFalse(logging.warningCalls.any { (_, message) -> message.contains(secret) })
        }

    @Test
    fun decryptForRead_plaintextLockedOnDataStoreBoundary_throws() {
        val healer = SensitivePersistenceSelfHealer(LockedLocalDataEncryptionService())
        val dataStoreRef = SensitiveFieldRef("StudioGeneration", "prompt", PersistenceBoundary.DATASTORE)

        assertThrows(SensitivePersistenceLockedException::class.java) {
            healer.decryptForRead(dataStoreRef, "gen-1", "draw the vault")
        }
    }

    @Test
    fun decryptForRead_encryptedValueLocked_throwsInsteadOfDecrypting() {
        val healer = SensitivePersistenceSelfHealer(LockedLocalDataEncryptionService())

        assertThrows(SensitivePersistenceLockedException::class.java) {
            healer.decryptForRead(messageContentRef, "msg-1", "PCENC:v1:aes-gcm:ciphertext")
        }
    }

    @Test
    fun decryptForRead_nullWhileLocked_returnsNull() {
        val healer = SensitivePersistenceSelfHealer(LockedLocalDataEncryptionService())

        assertNull(healer.decryptForRead(messageContentRef, "msg-1", null))
    }

    @Test
    fun decryptForRead_plaintextUnlocked_queuesRoomReadRepairAndReturnsPlaintext() {
        val healer = SensitivePersistenceSelfHealer(FakeLocalDataEncryptionService())
        val repairs = mutableListOf<SensitiveRoomReadRepair>()
        val result = healer.decryptForRead(messageContentRef, "msg-1", "hello", readRepairs = repairs)
        assertEquals("hello", result)
        assertEquals(1, repairs.size)
        assertEquals("PCENC:v1:aes-gcm:hello", repairs.single().encryptedValue)
        assertEquals("msg-1", repairs.single().entityId)
        assertEquals("content", repairs.single().ref.field)
    }

    @Test
    fun decryptForRead_invalidCiphertext_returnsNullAndLogsMetadataOnly() =
        withRecordingDebugLog { logging ->
            val healer = SensitivePersistenceSelfHealer(ThrowingDecryptEncryptionService())

            val result = healer.decryptForRead(messageContentRef, "msg-1", "PCENC:v1:aes-gcm:not-valid")

            assertNull(result)
            val message = logging.warningCalls.last().second
            assertTrue(message.contains("REJECTED_INVALID_CIPHERTEXT"))
            assertFalse(message.contains("not-valid"))
        }

    @Test
    fun decryptForRead_plaintextValue_vaultUnlocked_returnsPlaintext() {
        val healer = SensitivePersistenceSelfHealer(FakeLocalDataEncryptionService())
        val result =
            healer.decryptForRead(
                SensitiveFieldRef("MessageEntity", "content", PersistenceBoundary.ROOM),
                "m1",
                "hello",
            )
        assertEquals("hello", result)
    }

    @Test
    fun decryptForRead_malformedEnvelope_emitsRejectedMalformedEnvelopeAction() =
        withRecordingDebugLog { logging ->
            val healer = SensitivePersistenceSelfHealer(MalformedThrowingEncryptionService())

            val result =
                healer.decryptForRead(
                    SensitiveFieldRef("MessageEntity", "content", PersistenceBoundary.ROOM),
                    "m1",
                    "PCENC:v1:aes-gcm:@@@@",
                )

            assertNull(result)
            assertTrue(
                logging.warningCalls
                    .last()
                    .second
                    .contains("REJECTED_MALFORMED_ENVELOPE"),
            )
        }

    @Test
    fun decryptForRead_decryptFailed_emitsRejectedInvalidCiphertextAction() =
        withRecordingDebugLog { logging ->
            val healer = SensitivePersistenceSelfHealer(DecryptFailedThrowingEncryptionService())

            val result =
                healer.decryptForRead(
                    SensitiveFieldRef("MessageEntity", "content", PersistenceBoundary.ROOM),
                    "m1",
                    "PCENC:v1:aes-gcm:unused",
                )

            assertNull(result)
            assertTrue(
                logging.warningCalls
                    .last()
                    .second
                    .contains("REJECTED_INVALID_CIPHERTEXT"),
            )
        }

    private companion object {
        private val messageContentRef = SensitiveFieldRef("MessageEntity", "content", PersistenceBoundary.ROOM)
    }

    private class FakeLocalDataEncryptionService : LocalDataEncryptionService {
        override fun encryptString(plaintext: String): String = "PCENC:v1:aes-gcm:$plaintext"

        override fun encryptString(
            plaintext: String,
            aad: ByteArray,
        ): String = "PCENC:v1:aes-gcm:$plaintext"

        override fun decryptString(stored: String): String = stored.removePrefix("PCENC:v1:aes-gcm:")

        override fun decryptString(
            stored: String,
            aad: ByteArray,
        ): String = stored.removePrefix("PCENC:v1:aes-gcm:")

        override fun isEncrypted(stored: String): Boolean = stored.startsWith("PCENC:v1:aes-gcm:")
    }

    private class LockedLocalDataEncryptionService : LocalDataEncryptionService {
        override fun encryptString(plaintext: String): String = error("locked")

        override fun encryptString(
            plaintext: String,
            aad: ByteArray,
        ): String = error("locked")

        override fun decryptString(stored: String): String = error("locked")

        override fun decryptString(
            stored: String,
            aad: ByteArray,
        ): String = error("locked")

        override fun isEncrypted(stored: String): Boolean = stored.startsWith("PCENC:v1:aes-gcm:")

        override fun isUnlocked(): Boolean = false
    }

    private class ThrowingDecryptEncryptionService : LocalDataEncryptionService {
        override fun encryptString(plaintext: String): String = "PCENC:v1:aes-gcm:$plaintext"

        override fun encryptString(
            plaintext: String,
            aad: ByteArray,
        ): String = "PCENC:v1:aes-gcm:$plaintext"

        override fun decryptString(stored: String): String = throw IllegalArgumentException("bad ciphertext")

        override fun decryptString(
            stored: String,
            aad: ByteArray,
        ): String = throw IllegalArgumentException("bad ciphertext")

        override fun isEncrypted(stored: String): Boolean = stored.startsWith("PCENC:v1:aes-gcm:")
    }

    private class MalformedThrowingEncryptionService : LocalDataEncryptionService {
        override fun encryptString(plaintext: String): String = "PCENC:v1:aes-gcm:$plaintext"

        override fun encryptString(
            plaintext: String,
            aad: ByteArray,
        ): String = "PCENC:v1:aes-gcm:$plaintext"

        override fun decryptString(stored: String): String = throw MalformedEnvelopeException(MalformedEnvelopeReason.INVALID_BASE64)

        override fun decryptString(
            stored: String,
            aad: ByteArray,
        ): String = throw MalformedEnvelopeException(MalformedEnvelopeReason.INVALID_BASE64)

        override fun isEncrypted(stored: String): Boolean = stored.startsWith("PCENC:v1:aes-gcm:")
    }

    private class DecryptFailedThrowingEncryptionService : LocalDataEncryptionService {
        override fun encryptString(plaintext: String): String = "PCENC:v1:aes-gcm:$plaintext"

        override fun encryptString(
            plaintext: String,
            aad: ByteArray,
        ): String = "PCENC:v1:aes-gcm:$plaintext"

        override fun decryptString(stored: String): String = throw DecryptFailedException("tag mismatch", null)

        override fun decryptString(
            stored: String,
            aad: ByteArray,
        ): String = throw DecryptFailedException("tag mismatch", null)

        override fun isEncrypted(stored: String): Boolean = stored.startsWith("PCENC:v1:aes-gcm:")
    }

    private class AadRecordingDecryptEncryptionService : LocalDataEncryptionService {
        var lastDecryptAad: ByteArray? = null

        override fun encryptString(plaintext: String): String = "PCENC:v1:aes-gcm:$plaintext"

        override fun encryptString(
            plaintext: String,
            aad: ByteArray,
        ): String = "PCENC:v1:aes-gcm:$plaintext"

        override fun decryptString(stored: String): String = stored.removePrefix("PCENC:v1:aes-gcm:")

        override fun decryptString(
            stored: String,
            aad: ByteArray,
        ): String {
            lastDecryptAad = aad
            return stored.removePrefix("PCENC:v1:aes-gcm:")
        }

        override fun isEncrypted(stored: String): Boolean = stored.startsWith("PCENC:v1:aes-gcm:")
    }

    // T8: decryptForRead passes entityId-based AAD to LocalDataEncryptionService
    @Test
    fun decryptForRead_encryptedValue_passesEntityScopedAadToDecryptService() {
        val aadFake = AadRecordingDecryptEncryptionService()
        val healer = SensitivePersistenceSelfHealer(aadFake)
        val stored = "PCENC:v1:aes-gcm:body"

        healer.decryptForRead(
            SensitiveFieldRef("MessageEntity", "content", PersistenceBoundary.ROOM),
            "msg-99",
            stored,
        )

        val aadUtf8 = aadFake.lastDecryptAad?.toString(Charsets.UTF_8)
        assertEquals("MessageEntity|content|msg-99", aadUtf8)
    }

    // T8 happy path: decryptForRead with matching AAD returns decrypted value
    @Test
    fun decryptForRead_encryptedValueMatchingAad_returnsDecryptedContent() {
        val aadFake = AadRecordingDecryptEncryptionService()
        val healer = SensitivePersistenceSelfHealer(aadFake)
        val stored = "PCENC:v1:aes-gcm:body"

        val result =
            healer.decryptForRead(
                SensitiveFieldRef("MessageEntity", "content", PersistenceBoundary.ROOM),
                "msg-99",
                stored,
            )

        assertEquals("body", result)
    }
}
