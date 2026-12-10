package com.browntowndev.enclave.core.infrastructure.data.download

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.File

@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34])
class QnnPackManifestStoreTest {
    @TempDir
    lateinit var tempDir: File

    private fun testContext(internalDir: File): Context {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        return object : ContextWrapper(appContext) {
            override fun getFilesDir(): File = internalDir
        }
    }

    @Test
    fun `writeManifest stores inside internal filesDir and detects tampering deletions and extra files`() {
        val internalDir = File(tempDir, "internal").apply { mkdirs() }
        val packDir = File(tempDir, "external/models/sd15-qnn").apply { mkdirs() }
        val unetFile = File(packDir, "unet.bin").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val clipFile = File(packDir, "clip_v2.mnn").apply { writeBytes(byteArrayOf(5, 6, 7)) }

        val store = QnnPackManifestStore(testContext(internalDir))
        val packSha = "abcd1234"
        store.writeManifest("sd15-qnn", packSha, packDir)

        assertTrue(File(internalDir, "model_manifests/sd15-qnn.sha256").isFile)
        assertTrue(store.verifyPack("sd15-qnn", packSha, packDir))
        assertFalse(store.verifyPack("sd15-qnn", "different-sha", packDir))

        // Injected unexpected file fails verification
        val injected = File(packDir, "injected.bin").apply { writeBytes(byteArrayOf(9)) }
        assertFalse(store.verifyPack("sd15-qnn", packSha, packDir))
        injected.delete()
        assertTrue(store.verifyPack("sd15-qnn", packSha, packDir))

        // 1-byte modification fails verification
        unetFile.writeBytes(byteArrayOf(1, 2, 3, 9))
        assertFalse(store.verifyPack("sd15-qnn", packSha, packDir))

        // Missing file fails verification
        clipFile.delete()
        assertFalse(store.verifyPack("sd15-qnn", packSha, packDir))
    }
}
