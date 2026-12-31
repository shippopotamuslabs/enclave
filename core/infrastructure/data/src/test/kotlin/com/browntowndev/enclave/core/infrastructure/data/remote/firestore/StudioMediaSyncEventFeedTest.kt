package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeLocalDataEncryptionService
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.google.firebase.firestore.Blob
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Replaces legacy [com.browntowndev.enclave.core.infrastructure.data.remote.StudioMediaSyncMergeTest]:
 * studio merge behavior is exercised through the event-feed applier path (handler upsertLocal).
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class StudioMediaSyncEventFeedTest {
    @Test
    fun `event feed studio media upsert preserves local mediaUri when remote url is null`() =
        runTest {
            val mediaId = "media-1"
            val localPath = "file:///data/user/0/com.browntowndev.enclave/files/studio_123.jpg"
            val libraryItemDao = RecordingEventFeedLibraryItemDao()
            val existingLocal =
                LibraryItemEntity(
                    id = mediaId,
                    title = "A sunset",
                    mimeType = "image/jpeg",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    localUri = localPath,
                    prompt = "A sunset",
                    mediaType = "IMAGE",
                    remoteUrl = null,
                    pendingSync = 1,
                    updatedAt = 1000L,
                )
            libraryItemDao.entities[mediaId] = existingLocal
            val captured = captureStudioMediaUpserts(libraryItemDao)
            val cryptoManager = FakeCryptoManagerPort()
            cryptoManager.isDeviceKeyAvailableValue = true
            val (applier, sourceDocuments) =
                buildStudioMediaHydrationApplier(
                    libraryItemDao = libraryItemDao,
                    cryptoManager = cryptoManager,
                    localEncryption = FakeLocalDataEncryptionService(),
                )
            sourceDocuments.put(
                "users/alice/studio_gallery/$mediaId",
                mapOf(
                    "prompt" to Blob.fromBytes("A sunset".toByteArray()),
                    "media_type" to "IMAGE",
                    "created_at" to 1000L,
                    "updated_at" to 2000L,
                    "deleted" to false,
                    "album_id" to null,
                    "remote_url" to null,
                    "remote_thumbnail_url" to null,
                ),
            )
            applier.apply(
                userId = "alice",
                event =
                    FirestoreSyncEvent(
                        sequence = 1,
                        schemaVersion = 1,
                        operation = "upsert",
                        collectionPath = "studio_gallery",
                        entityType = "studio_gallery",
                        entityId = mediaId,
                        entityPath = "users/alice/studio_gallery/$mediaId",
                        sourceExists = true,
                        sourceUpdatedAt = 2000L,
                        sourceDeleted = false,
                        deviceId = "device-remote",
                        clientMutationId = null,
                        triggerEventId = "event-1",
                        emittedAtMillis = 1700000001001,
                    ),
            )

            assertEquals(1, captured.size)
            assertEquals(localPath, captured.first().localUri)
            assertEquals(null, captured.first().remoteUrl)
            assertEquals(1, libraryItemDao.insertCalls.size)
        }

    @Test
    fun `event feed studio media upsert preserves local file uri while recording remote url`() =
        runTest {
            val mediaId = "media-1"
            val localPath = "file:///data/user/0/com.browntowndev.enclave/files/studio_123.jpg"
            val remoteUrl = "https://firebasestorage.googleapis.com/v0/b/bucket/o/media-1"
            val libraryItemDao = RecordingEventFeedLibraryItemDao()
            val existingLocal =
                LibraryItemEntity(
                    id = mediaId,
                    title = "A sunset",
                    mimeType = "image/jpeg",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    localUri = localPath,
                    prompt = "A sunset",
                    mediaType = "IMAGE",
                    remoteUrl = null,
                    pendingSync = 1,
                    updatedAt = 1000L,
                )
            libraryItemDao.entities[mediaId] = existingLocal
            val captured = captureStudioMediaUpserts(libraryItemDao)
            val cryptoManager = FakeCryptoManagerPort()
            val (applier, sourceDocuments) =
                buildStudioMediaHydrationApplier(
                    libraryItemDao = libraryItemDao,
                    cryptoManager = cryptoManager,
                )
            sourceDocuments.put(
                "users/alice/studio_gallery/$mediaId",
                mapOf(
                    "prompt" to Blob.fromBytes("A sunset".toByteArray()),
                    "media_type" to "IMAGE",
                    "created_at" to 1000L,
                    "updated_at" to 2000L,
                    "deleted" to false,
                    "album_id" to null,
                    "remote_url" to Blob.fromBytes(remoteUrl.toByteArray()),
                    "remote_thumbnail_url" to null,
                ),
            )
            applier.apply(
                userId = "alice",
                event =
                    FirestoreSyncEvent(
                        sequence = 1,
                        schemaVersion = 1,
                        operation = "upsert",
                        collectionPath = "studio_gallery",
                        entityType = "studio_gallery",
                        entityId = mediaId,
                        entityPath = "users/alice/studio_gallery/$mediaId",
                        sourceExists = true,
                        sourceUpdatedAt = 2000L,
                        sourceDeleted = false,
                        deviceId = "device-remote",
                        clientMutationId = null,
                        triggerEventId = "event-1",
                        emittedAtMillis = 1700000001001,
                    ),
            )

            assertEquals(1, captured.size)
            assertEquals(localPath, captured.first().localUri)
            assertEquals("PCENC:v1:aes-gcm:$remoteUrl", captured.first().remoteUrl)
        }

    @Test
    fun `event feed studio media upsert invalidates local file uri when remote url is replaced`() =
        runTest {
            val mediaId = "media-1"
            val localPath = "file:///data/user/0/com.browntowndev.enclave/files/studio_123.jpg"
            val oldRemoteUrl = "https://firebasestorage.googleapis.com/v0/b/bucket/o/media-1-v1"
            val newRemoteUrl = "https://firebasestorage.googleapis.com/v0/b/bucket/o/media-1-v2"
            val libraryItemDao = RecordingEventFeedLibraryItemDao()
            val existingLocal =
                LibraryItemEntity(
                    id = mediaId,
                    title = "A sunset",
                    mimeType = "image/jpeg",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    localUri = localPath,
                    prompt = "A sunset",
                    mediaType = "IMAGE",
                    remoteUrl = "PCENC:v1:aes-gcm:$oldRemoteUrl",
                    pendingSync = 0,
                    updatedAt = 1000L,
                )
            libraryItemDao.entities[mediaId] = existingLocal
            val captured = captureStudioMediaUpserts(libraryItemDao)
            val cryptoManager = FakeCryptoManagerPort()
            val (applier, sourceDocuments) =
                buildStudioMediaHydrationApplier(
                    libraryItemDao = libraryItemDao,
                    cryptoManager = cryptoManager,
                )
            sourceDocuments.put(
                "users/alice/studio_gallery/$mediaId",
                mapOf(
                    "prompt" to Blob.fromBytes("A sunset".toByteArray()),
                    "media_type" to "IMAGE",
                    "created_at" to 1000L,
                    "updated_at" to 2000L,
                    "deleted" to false,
                    "album_id" to null,
                    "remote_url" to Blob.fromBytes(newRemoteUrl.toByteArray()),
                    "remote_thumbnail_url" to null,
                ),
            )
            applier.apply(
                userId = "alice",
                event =
                    FirestoreSyncEvent(
                        sequence = 1,
                        schemaVersion = 1,
                        operation = "upsert",
                        collectionPath = "studio_gallery",
                        entityType = "studio_gallery",
                        entityId = mediaId,
                        entityPath = "users/alice/studio_gallery/$mediaId",
                        sourceExists = true,
                        sourceUpdatedAt = 2000L,
                        sourceDeleted = false,
                        deviceId = "device-remote",
                        clientMutationId = null,
                        triggerEventId = "event-2",
                        emittedAtMillis = 1700000002002,
                    ),
            )

            assertEquals(1, captured.size)
            assertEquals("PCENC:v1:aes-gcm:$newRemoteUrl", captured.first().localUri)
            assertEquals("PCENC:v1:aes-gcm:$newRemoteUrl", captured.first().remoteUrl)
        }
}
