package com.browntowndev.enclave.core.infrastructure.data.media

import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.data.security.DeviceKeyCryptoManager
import com.browntowndev.enclave.core.infrastructure.data.security.SoftwareDeviceKeyProvider
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.domain.model.config.MediaCapability
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.File

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class AndroidMediaSaverTest {
    private lateinit var saver: AndroidMediaSaver

    @BeforeEach
    fun setUp() {
        val cryptoManager = DeviceKeyCryptoManager(SoftwareDeviceKeyProvider())
        saver = AndroidMediaSaver(ApplicationProvider.getApplicationContext(), EncryptedMediaFileStore(cryptoManager))
    }

    @Test
    fun saveToGallery_copiesFileUriImageToMediaStore() =
        runTest {
            val file = File.createTempFile("studio", ".png")
            file.writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))

            val result = saver.saveToGallery("file://${file.absolutePath}", MediaCapability.IMAGE)

            assertTrue(result.isSuccess)
            assertTrue(result.getOrThrow().startsWith("content://"))
            file.delete()
        }

    @Test
    fun saveToGallery_failsWhenFileUriDoesNotExist() =
        runTest {
            val result =
                saver.saveToGallery(
                    "file:///data/user/0/com.example/files/missing.png",
                    MediaCapability.IMAGE,
                )

            assertTrue(result.isFailure)
            assertTrue(
                result.exceptionOrNull()?.message?.contains("Local file not found") == true,
            )
        }
}
