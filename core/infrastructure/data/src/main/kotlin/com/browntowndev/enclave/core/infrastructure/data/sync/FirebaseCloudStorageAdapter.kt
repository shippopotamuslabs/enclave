package com.browntowndev.enclave.core.infrastructure.data.sync

import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

/** [CloudStoragePort] adapter over Firebase Storage (ENC-522). */
class FirebaseCloudStorageAdapter
    @Inject
    constructor(
        private val storage: FirebaseStorage,
        private val loggingPort: LoggingPort,
    ) : CloudStoragePort {
        private companion object {
            const val TAG = "FirebaseCloudStorageAdapter"
        }

        override suspend fun downloadBytes(
            path: String,
            maxBytes: Long,
        ): ByteArray =
            storage.reference
                .child(path)
                .getBytes(maxBytes)
                .await()

        override suspend fun uploadBytes(
            path: String,
            bytes: ByteArray,
        ) {
            storage.reference
                .child(path)
                .putBytes(bytes)
                .await()
        }

        override suspend fun downloadUrl(path: String): String =
            storage.reference
                .child(path)
                .downloadUrl
                .await()
                .toString()

        override suspend fun exists(path: String): Boolean =
            try {
                storage.reference
                    .child(path)
                    .metadata
                    .await()
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggingPort.debug(TAG, "Storage metadata lookup failed for $path: ${e.message}")
                false
            }

        override suspend fun delete(path: String) {
            try {
                storage.reference
                    .child(path)
                    .delete()
                    .await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggingPort.debug(TAG, "Cloud object already gone or delete failed for $path: ${e.message}")
            }
        }

        override fun bucketName(): String? = storage.reference.bucket
    }
