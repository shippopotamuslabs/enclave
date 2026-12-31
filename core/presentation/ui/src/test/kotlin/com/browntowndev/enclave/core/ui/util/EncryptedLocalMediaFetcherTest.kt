package com.browntowndev.enclave.core.ui.util

import coil3.decode.DataSource
import coil3.fetch.SourceFetchResult
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.application.media.EncryptedMediaFileCipher
import kotlinx.coroutines.test.runTest
import okio.Buffer
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * ENC-356 slice C: Coil must decode decrypted plaintext for encrypted-at-rest
 * local media and fail closed (null fetch) while the vault is locked. The fake
 * crypto port is identity-shaped, so the stored form is magic + plaintext; the
 * production AES-GCM path is covered by EncryptedMediaFileStoreTest.
 */
class EncryptedLocalMediaFetcherTest {
    @TempDir
    lateinit var tempDir: File

    private val pngBytes =
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + "coil-payload".toByteArray()

    private fun unlockedCipher(): EncryptedMediaFileCipher =
        EncryptedMediaFileCipher(FakeCryptoManagerPort().apply { isDeviceKeyAvailableValue = true })

    @Test
    fun `encrypted file fetches decrypted plaintext bytes`() =
        runTest {
            val cipher = unlockedCipher()
            val file = File(tempDir, "encrypted.png").apply {
                writeBytes(cipher.encrypt(pngBytes).getOrThrow())
            }

            val result = EncryptedLocalMediaFetcher(file, cipher).fetch() as SourceFetchResult

            assertEquals(DataSource.DISK, result.dataSource)
            assertArrayEquals(pngBytes, result.source.source().readByteArray())
            (result.source.source() as Buffer).clear()
        }

    @Test
    fun `locked vault fetches null instead of ciphertext`() =
        runTest {
            val file = File(tempDir, "encrypted_locked.png").apply {
                writeBytes(unlockedCipher().encrypt(pngBytes).getOrThrow())
            }
            val lockedCipher =
                EncryptedMediaFileCipher(FakeCryptoManagerPort().apply { isDeviceKeyAvailableValue = false })

            assertNull(EncryptedLocalMediaFetcher(file, lockedCipher).fetch())
        }
}
