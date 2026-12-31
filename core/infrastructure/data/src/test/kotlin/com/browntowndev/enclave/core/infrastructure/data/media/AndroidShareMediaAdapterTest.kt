package com.browntowndev.enclave.core.infrastructure.data.media

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.data.security.DeviceKeyCryptoManager
import com.browntowndev.enclave.core.infrastructure.data.security.SoftwareDeviceKeyProvider
import com.browntowndev.enclave.core.infrastructure.data.security.UnavailableDeviceKeyProvider
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptionLockedException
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

    private fun unlockedStore(): EncryptedMediaFileStore =
        EncryptedMediaFileStore(DeviceKeyCryptoManager(SoftwareDeviceKeyProvider()))

    private fun lockedStore(): EncryptedMediaFileStore =
        EncryptedMediaFileStore(DeviceKeyCryptoManager(UnavailableDeviceKeyProvider()))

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
        val sourceBytes = byteArrayOf(1, 2, 3, 4)
        val sourceFile =
            File(context.filesDir, "share-single.png").apply {
                writeBytes(sourceBytes)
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

        val staged =
            File(context.cacheDir, "share-staging/share_0_share-single.png")
        assertTrue(staged.exists())
        assertArrayEquals(sourceBytes, staged.readBytes())
        assertArrayEquals(sourceBytes, sourceFile.readBytes())
        val expectedUri =
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                staged,
            )
        val sharedUri = targetIntent?.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        assertEquals(expectedUri, sharedUri)
        assertTrue(sharedUri?.path?.startsWith("/share/") == true)
    }

    @Test
    fun shareDocumentBytes_writesIntoShareStagingAndSharesStagedUri() {
        val bytes = "document-body".toByteArray()
        val stagingDir = File(context.cacheDir, "share-staging").apply { mkdirs() }
        val sentinel = File(stagingDir, "stale.txt").apply { writeBytes(byteArrayOf(9)) }

        adapter.shareDocumentBytes(
            listOf(
                com.browntowndev.enclave.domain.model.media.ShareDocumentBytesInput(
                    suggestedFileName = "Report.pdf",
                    mimeType = "application/pdf",
                    bytes = bytes,
                ),
            ),
        )

        assertFalse(sentinel.exists())
        val stagedFiles = stagingDir.listFiles()?.toList().orEmpty()
        assertEquals(1, stagedFiles.size)
        assertTrue(stagedFiles.single().name.startsWith("share_0_Report_"))
        assertArrayEquals(bytes, stagedFiles.single().readBytes())

        val chooser = shadowOf(context as Application).nextStartedActivity
        val targetIntent = chooser?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        val sharedUri = targetIntent?.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        assertEquals(
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", stagedFiles.single()),
            sharedUri,
        )
        assertTrue(sharedUri?.path?.startsWith("/share/") == true)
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
        val staged = File(stagingDir, "share_0_studio_share_encrypted.png")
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
    fun shareMedia_missingFileSkipped_validSiblingStillShared() {
        val sourceBytes = byteArrayOf(5, 6, 7)
        val valid =
            File(context.filesDir, "share-valid-sibling.png").apply { writeBytes(sourceBytes) }
        val missing = File(context.filesDir, "share-missing.png")

        adapter.shareMedia(listOf(missing.toURI().toString(), valid.toURI().toString()), "image/png")

        val chooser = shadowOf(context as Application).nextStartedActivity
        assertNotNull(chooser)
        val targetIntent = chooser?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        assertEquals(Intent.ACTION_SEND, targetIntent?.action)
        val staged = File(context.cacheDir, "share-staging/share_1_share-valid-sibling.png")
        assertTrue(staged.exists())
        assertArrayEquals(sourceBytes, staged.readBytes())
    }

    @Test
    fun shareMedia_allFilesMissing_launchesNothing() {
        val missing = File(context.filesDir, "share-all-missing.png")

        adapter.shareMedia(listOf(missing.toURI().toString()), "image/png")

        assertNull(shadowOf(context as Application).nextStartedActivity)
    }

    @Test
    fun shareMedia_sameBasenameFiles_stageToDistinctUrisWithCorrectBytes() {
        val firstBytes = byteArrayOf(1, 1, 1)
        val secondBytes = byteArrayOf(2, 2, 2, 2)
        val first =
            File(context.filesDir, "batch-a/photo.png").apply {
                parentFile?.mkdirs()
                writeBytes(firstBytes)
            }
        val second =
            File(context.filesDir, "batch-b/photo.png").apply {
                parentFile?.mkdirs()
                writeBytes(secondBytes)
            }

        adapter.shareMedia(listOf(first.toURI().toString(), second.toURI().toString()), "image/png")

        val chooser = shadowOf(context as Application).nextStartedActivity
        val targetIntent = chooser?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        assertEquals(Intent.ACTION_SEND_MULTIPLE, targetIntent?.action)
        val sharedUris = targetIntent?.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        assertEquals(2, sharedUris?.size)
        assertFalse(sharedUris?.get(0) == sharedUris?.get(1))

        val stagingDir = File(context.cacheDir, "share-staging")
        val firstStaged = File(stagingDir, "share_0_photo.png")
        val secondStaged = File(stagingDir, "share_1_photo.png")
        assertArrayEquals(firstBytes, firstStaged.readBytes())
        assertArrayEquals(secondBytes, secondStaged.readBytes())
        assertEquals(
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", firstStaged),
            sharedUris?.get(0),
        )
        assertEquals(
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", secondStaged),
            sharedUris?.get(1),
        )
    }

    @Test
    fun shareMedia_externalFilesDirLegacyFile_stagesAndShares() {
        val externalDir = context.getExternalFilesDir(null)
        assertNotNull(externalDir)
        val sourceBytes = byteArrayOf(8, 8)
        val source =
            File(externalDir, "external-share.png").apply {
                parentFile?.mkdirs()
                writeBytes(sourceBytes)
            }

        adapter.shareMedia(listOf(source.toURI().toString()), "image/png")

        val staged = File(context.cacheDir, "share-staging/share_0_external-share.png")
        assertTrue(staged.exists())
        assertArrayEquals(sourceBytes, staged.readBytes())
        val chooser = shadowOf(context as Application).nextStartedActivity
        assertNotNull(chooser)
        val targetIntent = chooser?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        val sharedUri = targetIntent?.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        assertEquals(
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", staged),
            sharedUri,
        )
    }

    @Test
    fun shareDocumentBytes_sameSuggestedFileName_stagesDistinctFilesAndUrisWithCorrectBytes() {
        val firstBytes = "first-report-body".toByteArray()
        val secondBytes = "second-report-body-longer".toByteArray()

        adapter.shareDocumentBytes(
            listOf(
                com.browntowndev.enclave.domain.model.media.ShareDocumentBytesInput(
                    suggestedFileName = "Report.pdf",
                    mimeType = "application/pdf",
                    bytes = firstBytes,
                ),
                com.browntowndev.enclave.domain.model.media.ShareDocumentBytesInput(
                    suggestedFileName = "Report.pdf",
                    mimeType = "text/plain",
                    bytes = secondBytes,
                ),
            ),
        )

        val stagingDir = File(context.cacheDir, "share-staging")
        val stagedFiles = stagingDir.listFiles()?.toList().orEmpty()
        assertEquals(2, stagedFiles.size)
        val firstStaged = stagedFiles.single { it.name.startsWith("share_0_Report_") }
        val secondStaged = stagedFiles.single { it.name.startsWith("share_1_Report_") }
        assertArrayEquals(firstBytes, firstStaged.readBytes())
        assertArrayEquals(secondBytes, secondStaged.readBytes())

        val chooser = shadowOf(context as Application).nextStartedActivity
        val targetIntent = chooser?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        assertEquals(Intent.ACTION_SEND_MULTIPLE, targetIntent?.action)
        val sharedUris = targetIntent?.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        assertEquals(2, sharedUris?.size)
        assertFalse(sharedUris?.get(0) == sharedUris?.get(1))
        assertEquals(
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", firstStaged),
            sharedUris?.get(0),
        )
        assertEquals(
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", secondStaged),
            sharedUris?.get(1),
        )
    }

    @Test
    fun shareCacheFileName_insertsTimestampBeforeExtension() {
        assertEquals(
            "share_0_Quarterly_summary_1700000000000.pdf",
            adapter.shareCacheFileName("Quarterly_summary.pdf", 1700000000000L, 0),
        )
        assertEquals(
            "share_1_My_Doc_1.docx",
            adapter.shareCacheFileName("My_Doc.docx", 1L, 1),
        )
    }

    @Test
    fun shareCacheFileName_withoutExtension_appendsTimestamp() {
        assertEquals("share_2_nodots_42", adapter.shareCacheFileName("nodots", 42L, 2))
    }
}
