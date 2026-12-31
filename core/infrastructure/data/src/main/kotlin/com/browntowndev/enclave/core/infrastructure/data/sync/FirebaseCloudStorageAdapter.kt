package com.browntowndev.enclave.core.infrastructure.data.sync

import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

/** [CloudStoragePort] adapter over Firebase Storage (ENC-522). */
class FirebaseCloudStorageAdapter
    @Inject
    constructor(
        private val storage: FirebaseStorage,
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

        override suspend fun delete(path: String) {
            try {
                storage.reference
                    .child(path)
                    .delete()
                    .await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.d(TAG, "Cloud object already gone or delete failed for $path: ${e.message}")
            }
        }

        override fun bucketName(): String? = storage.reference.bucket
    }
