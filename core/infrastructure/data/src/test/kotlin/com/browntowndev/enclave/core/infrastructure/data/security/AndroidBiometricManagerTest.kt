package com.browntowndev.enclave.core.infrastructure.data.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.application.port.security.BiometricCipherHandle
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class AndroidBiometricManagerTest {
    private lateinit var context: Context
    private lateinit var subject: AndroidBiometricManager

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context
            .getSharedPreferences("biometric_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        subject = AndroidBiometricManager(context)
    }

    @Test
    fun hasSecureValue_falseUntilDataKeyWritten() {
        assertFalse(subject.hasSecureValue("my_key"))
        context
            .getSharedPreferences("biometric_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("my_key_data", "x")
            .commit()
        assertTrue(subject.hasSecureValue("my_key"))
    }

    @Test
    fun clearSecureValue_removesDataAndIv() {
        val prefs = context.getSharedPreferences("biometric_prefs", Context.MODE_PRIVATE)
        prefs
            .edit()
            .putString("k_data", "enc")
            .putString("k_iv", "iv")
            .commit()
        assertTrue(subject.hasSecureValue("k"))
        subject.clearSecureValue("k")
        assertFalse(subject.hasSecureValue("k"))
        assertNull(prefs.getString("k_data", null))
        assertNull(prefs.getString("k_iv", null))
    }

    @Test
    fun isBiometricAvailable_reflectsCanAuthenticateResult() {
        // Production maps canAuthenticate == BIOMETRIC_SUCCESS to true and every
        // other result to false. AndroidX delegates to the framework
        // BiometricManager on this SDK, so drive both branches through its shadow.
        val frameworkManager = context.getSystemService(android.hardware.biometrics.BiometricManager::class.java)
        val shadow =
            org.robolectric.shadow.api.Shadow
                .extract<org.robolectric.shadows.ShadowBiometricManager>(frameworkManager)
        shadow.setCanAuthenticate(false)
        assertFalse(subject.isBiometricAvailable())
        shadow.setCanAuthenticate(true)
        assertTrue(subject.isBiometricAvailable())
    }

    @Test
    fun storeSecureBytesWithCipher_logsDoNotContainPlaintextSecret(): Unit =
        runTest {
            withRecordingDebugLog { logging ->
                val secret = "super-secret-payload-987654"
                // Real AES-GCM cipher (Robolectric runs the JVM JCE providers):
                // doFinal encrypts for real and iv is a real generated 12-byte IV.
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(ByteArray(16) { 3 }, "AES"))

                val result =
                    subject.storeSecureBytesWithCipher(
                        "test_store_key",
                        secret.toByteArray(Charsets.UTF_8),
                        BiometricCipherHandle(cipher),
                    )

                assertTrue(result.isSuccess)
                // The encrypted payload and IV were persisted under the key.
                val prefs = context.getSharedPreferences("biometric_prefs", Context.MODE_PRIVATE)
                assertNotNull(prefs.getString("test_store_key_data", null))
                assertNotNull(prefs.getString("test_store_key_iv", null))
                // No recorded log message at any level contains the plaintext secret.
                assertTrue(logging.debugCalls.isNotEmpty())
                assertTrue(logging.debugCalls.all { (_, message) -> !message.contains(secret) })
                assertTrue(logging.infoCalls.isNotEmpty())
                assertTrue(logging.infoCalls.all { (_, message) -> !message.contains(secret) })
            }
        }

    // Characterization (ENC-1025): a blob written by an encrypt cipher decrypts
    // through a decrypt cipher initialized with the persisted IV, using the same
    // prefs keys (`<key>_data` / `<key>_iv`, Base64 NO_WRAP) production reads.
    @Test
    fun storeThenDecryptBytesWithCipher_roundTripsPlaintext(): Unit =
        runTest {
            val secret = "round-trip-secret-123".toByteArray(Charsets.UTF_8)
            val keySpec = SecretKeySpec(ByteArray(16) { 3 }, "AES")
            val encryptCipher = Cipher.getInstance("AES/GCM/NoPadding")
            encryptCipher.init(Cipher.ENCRYPT_MODE, keySpec)

            val stored =
                subject.storeSecureBytesWithCipher("round_trip_key", secret, BiometricCipherHandle(encryptCipher))
            assertTrue(stored.isSuccess)

            val prefs = context.getSharedPreferences("biometric_prefs", Context.MODE_PRIVATE)
            val iv =
                android.util.Base64.decode(
                    prefs.getString("round_trip_key_iv", null),
                    android.util.Base64.NO_WRAP,
                )
            val decryptCipher = Cipher.getInstance("AES/GCM/NoPadding")
            decryptCipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(128, iv))

            val decrypted =
                subject.decryptBytesWithCipher("round_trip_key", BiometricCipherHandle(decryptCipher))
            assertNotNull(decrypted)
            assertTrue(decrypted!!.contentEquals(secret))
        }

    // Characterization (ENC-1025): decrypting a key with no stored blob is null,
    // not an exception.
    @Test
    fun decryptBytesWithCipher_absentKey_returnsNull() {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(ByteArray(16) { 3 }, "AES"), GCMParameterSpec(128, ByteArray(12)))

        assertNull(subject.decryptBytesWithCipher("missing_key", BiometricCipherHandle(cipher)))
    }
}
