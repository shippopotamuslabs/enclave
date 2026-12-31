package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.data.security.DeviceKeyCryptoManager
import com.browntowndev.enclave.core.infrastructure.data.security.SoftwareDeviceKeyProvider
import com.browntowndev.enclave.core.infrastructure.data.security.UnavailableDeviceKeyProvider
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.readEncryptedLocalUriBytes
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.File

@ExtendWith(RobolectricExtension::class)
class LibraryFileStoreImplTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val crypto =
        DeviceKeyCryptoManager(SoftwareDeviceKeyProvider())
    private val mediaStore = EncryptedMediaFileStore(crypto)

    @Test
    fun storeEncrypted_writesReadableDeterministicFile() =
        runTest {
            val store = LibraryFileStoreImpl(context, mediaStore)

            val uri = store.storeEncrypted("hello".toByteArray(), "abc_apple.txt")
            val again = store.storeEncrypted("hello-v2".toByteArray(), "abc_apple.txt")

            assertEquals(uri, again)
            val bytes =
                readEncryptedLocalUriBytes(context, mediaStore, uri, throwOnUnreadable = true)
            assertEquals("hello-v2", requireNotNull(bytes).toString(Charsets.UTF_8))
        }

    @Test
    fun storeEncryptedLocked_throwsAndWritesNothing() =
        runTest {
            val lockedCrypto = DeviceKeyCryptoManager(UnavailableDeviceKeyProvider())
            val store = LibraryFileStoreImpl(context, EncryptedMediaFileStore(lockedCrypto))

            assertThrows(IllegalStateException::class.java) {
                kotlinx.coroutines.runBlocking { store.storeEncrypted("secret".toByteArray(), "abc_secret.txt") }
            }
            assertTrue(!File(context.filesDir, "cac_abc_secret.txt").exists())
        }
}
