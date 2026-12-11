package com.browntowndev.enclave.core.infrastructure.data.sync

import com.browntowndev.enclave.application.port.repository.MessageFileCloudSyncPort
import com.browntowndev.enclave.application.port.repository.PendingMessageFileUpload
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileDao
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import javax.inject.Inject
import javax.inject.Singleton

/** [MessageFileCloudSyncPort] adapter over Room + local encryption (ENC-522). */
@Singleton
class MessageFileCloudSyncAdapter
    @Inject
    constructor(
        private val messageFileDao: MessageFileDao,
        private val localEncryption: LocalDataEncryptionService,
    ) : MessageFileCloudSyncPort {
        override suspend fun pendingUploads(): List<PendingMessageFileUpload> =
            messageFileDao.getPendingUploads().map { file ->
                PendingMessageFileUpload(
                    id = file.id,
                    content =
                        file.content
                            .takeUnless { it.isBlank() }
                            ?.let {
                                localEncryption.decryptString(
                                    it,
                                    AadContext("MessageFileEntity", "content", file.id).toBytes(),
                                )
                            }.orEmpty(),
                    stagingRemoteUrl =
                        file.stagingRemoteUrl?.let {
                            localEncryption.decryptString(
                                it,
                                AadContext("MessageFileEntity", "stagingRemoteUrl", file.id).toBytes(),
                            )
                        },
                    hasRemoteUrl = file.remoteUrl != null,
                )
            }

        override suspend fun pendingDeletionIds(): List<String> = messageFileDao.getPendingDeletions().map { it.id }

        override suspend fun markFailed(id: String) {
            messageFileDao.updateStatus(id, "FAILED")
        }

        override suspend fun updateStagingUrl(
            id: String,
            plainUrl: String,
        ) {
            messageFileDao.updateStagingUrl(
                id,
                localEncryption.encryptString(
                    plainUrl,
                    AadContext("MessageFileEntity", "stagingRemoteUrl", id).toBytes(),
                ),
            )
        }

        override suspend fun markUploaded(
            id: String,
            plainRemoteUrl: String,
        ) {
            messageFileDao.markUploaded(
                id,
                localEncryption.encryptString(
                    plainRemoteUrl,
                    AadContext("MessageFileEntity", "remoteUrl", id).toBytes(),
                ),
            )
        }

        override suspend fun markCloudDeleted(id: String) {
            messageFileDao.markCloudDeleted(id)
        }
    }
