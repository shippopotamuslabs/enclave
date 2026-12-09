package com.browntowndev.enclave.core.data.media

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.data.security.CryptoManagerImpl
import com.browntowndev.enclave.core.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.data.security.EncryptionLockedException
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.File

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class AndroidShareMediaAdapterTest {
    private lateinit var context: Context
    private lateinit var adapter: AndroidShareMediaAdapter
    private lateinit var mediaStore: EncryptedMediaFileStore

    private fun unlockedStore(): EncryptedMediaFileStore {
        val cryptoManager = CryptoManagerImpl()
        cryptoManager.cacheDek(cryptoManager.generateDek()).getOrThrow()
        return EncryptedMediaFileStore(cryptoManager)
    }

    private fun lockedStore(): EncryptedMediaFileStore = EncryptedMediaFileStore(CryptoManagerImpl().apply { clearKey() })

    @BeforeEach
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        mediaStore = unlockedStore()
        adapter = AndroidShareMediaAdapter(context, mediaStore)
        // RobolectricExtension gives each method its own dataDir, but FileProvider
        // caches its path strategy (roots resolved from the first caller's dirs) in
        // a static map for the JVM. Clear it so each method re-resolves its roots.
        runCatching {
            val field = FileProvider::class.java.getDeclaredField("sCache")
            field.isAccessible = true
            (field.get(null) as MutableMap<*, *>).clear()
        }
        shadowOf(context as Application).clearNextStartedActivities()
    }

    @Test
    fun shareMedia_emptyUriList_doesNothing() {
        adapter.shareMedia(emptyList(), "image/png")

        assertNull(shadowOf(context as Application).nextStartedActivity)
    }

    @Test
    fun shareMedia_singleFileUri_startsChooserWithConvertedContentUri() {
        val sourceFile =
            File(context.cacheDir, "share-single.png").apply {
                writeBytes(byteArrayOf(1, 2, 3, 4))
            }

        adapter.shareMedia(listOf(sourceFile.toURI().toString()), "image/png")

        val chooser = shadowOf(context as Application).nextStartedActivity
        assertNotNull(chooser)
        assertEquals(Intent.ACTION_CHOOSER, chooser?.action)
        assertTrue(chooser?.flags?.and(Intent.FLAG_ACTIVITY_NEW_TASK) != 0)

        val targetIntent = chooser?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        assertNotNull(targetIntent)
        assertEquals(Intent.ACTION_SEND, targetIntent?.action)
        assertEquals("image/png", targetIntent?.type)
        assertTrue(targetIntent?.flags?.and(Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        val expectedUri =
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                sourceFile,
            )
        val sharedUri = targetIntent?.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        assertEquals(expectedUri, sharedUri)
    }

    @Test
    fun shareMedia_multipleContentUris_startsChooserWithSendMultipleIntent() {
        val firstUri = Uri.parse("content://example.media/first")
        val secondUri = Uri.parse("content://example.media/second")

        adapter.shareMedia(listOf(firstUri.toString(), secondUri.toString()), "video/*")

        val chooser = shadowOf(context as Application).nextStartedActivity
        assertNotNull(chooser)
        assertEquals(Intent.ACTION_CHOOSER, chooser?.action)
        assertTrue(chooser?.flags?.and(Intent.FLAG_ACTIVITY_NEW_TASK) != 0)

        val targetIntent = chooser?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        assertNotNull(targetIntent)
        assertEquals(Intent.ACTION_SEND_MULTIPLE, targetIntent?.action)
        assertEquals("video/*", targetIntent?.type)
        assertTrue(targetIntent?.flags?.and(Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        val sharedUris = targetIntent?.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        assertEquals(listOf(firstUri, secondUri), sharedUris)
    }

    @Test
    fun shareMedia_encryptedFile_stagesDecryptedCopyInShareStagingAndPurgesPrevious() {
        val store = adapterStore()
        val plaintext = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47) + "share-me".toByteArray()
        val sourceFile = File(context.filesDir, "studio_share_encrypted.png")
        store.writeEncryptedOrThrow(sourceFile, plaintext)
        val sourceBytesBefore = sourceFile.readBytes()

        // Sentinel from a previous share must be purged by the next shareMedia call.
        val stagingDir = File(context.cacheDir, "share-staging").apply { mkdirs() }
        val sentinel = File(stagingDir, "share_stale.png").apply { writeBytes(byteArrayOf(9)) }

        adapter.shareMedia(listOf(sourceFile.toURI().toString()), "image/png")

        assertFalse(sentinel.exists())
        val staged = File(stagingDir, "share_studio_share_encrypted.png")
        assertTrue(staged.exists())
        assertArrayEquals(plaintext, staged.readBytes())
        assertArrayEquals(sourceBytesBefore, sourceFile.readBytes())

        val chooser = shadowOf(context as Application).nextStartedActivity
        val targetIntent = chooser?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        val expectedUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", staged)
        assertEquals(expectedUri, targetIntent?.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
    }

    @Test
    fun shareMedia_encryptedFileWhileLocked_throwsTypedAndSharesNothing() {
        val lockedAdapter = AndroidShareMediaAdapter(context, lockedStore())
        val sourceFile = File(context.filesDir, "studio_share_locked.png")
        unlockedStore().writeEncryptedOrThrow(sourceFile, byteArrayOf(1, 2, 3, 4))

        assertThrows(EncryptionLockedException::class.java) {
            lockedAdapter.shareMedia(listOf(sourceFile.toURI().toString()), "image/png")
        }
        assertNull(shadowOf(context as Application).nextStartedActivity)
    }

    private fun adapterStore(): EncryptedMediaFileStore = mediaStore

    @Test
    fun shareCacheFileName_insertsTimestampBeforeExtension() {
        assertEquals(
            "Quarterly_summary_1700000000000.pdf",
            adapter.shareCacheFileName("Quarterly_summary.pdf", 1700000000000L),
        )
        assertEquals(
            "My_Doc_1.docx",
            adapter.shareCacheFileName("My_Doc.docx", 1L),
        )
    }

    @Test
    fun shareCacheFileName_withoutExtension_appendsTimestamp() {
        assertEquals("nodots_42", adapter.shareCacheFileName("nodots", 42L))
    }
}
