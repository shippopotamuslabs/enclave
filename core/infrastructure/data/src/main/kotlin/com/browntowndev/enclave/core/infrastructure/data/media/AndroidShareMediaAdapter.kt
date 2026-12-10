package com.browntowndev.enclave.core.infrastructure.data.media

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.browntowndev.enclave.core.infrastructure.data.security.DecryptFailedException
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptionLockedException
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import com.browntowndev.enclave.domain.model.media.ShareDocumentBytesInput
import com.browntowndev.enclave.application.port.media.ShareMediaPort
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidShareMediaAdapter
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val mediaStore: EncryptedMediaFileStore,
    ) : ShareMediaPort {
        private companion object {
            const val SHARE_STAGING_DIR_NAME = "share-staging"
        }

        override fun shareMedia(
            uris: List<String>,
            mimeType: String,
        ) {
            if (uris.isEmpty()) {
                return
            }

            prepareShareStagingDir()
            val sharedUris = uris.mapIndexedNotNull { index, rawUri -> toShareUri(rawUri, index) }
            if (sharedUris.isEmpty()) {
                return
            }
            val shareIntent =
                when (sharedUris.size) {
                    1 ->
                        Intent(Intent.ACTION_SEND).apply {
                            type = mimeType
                            putExtra(Intent.EXTRA_STREAM, sharedUris.single())
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }

                    else ->
                        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                            type = mimeType
                            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(sharedUris))
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                }

            val chooserIntent =
                Intent.createChooser(shareIntent, null).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }

            context.startActivity(chooserIntent)
        }

        override fun shareDocumentBytes(items: List<ShareDocumentBytesInput>) {
            if (items.isEmpty()) {
                return
            }
            prepareShareStagingDir()
            val resolver = context.contentResolver
            val uris = ArrayList<Uri>(items.size)
            val batchTimestampMs = System.currentTimeMillis()
            items.forEachIndexed { index, item ->
                val cacheName = shareCacheFileName(item.suggestedFileName, batchTimestampMs, index)
                val f = File(shareStagingDir(), cacheName)
                f.writeBytes(item.bytes)
                uris.add(FileProvider.getUriForFile(context, fileProviderAuthority, f))
            }
            if (uris.size == 1) {
                val intent =
                    Intent(Intent.ACTION_SEND).apply {
                        type = items[0].mimeType
                        putExtra(Intent.EXTRA_STREAM, uris[0])
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                context.startActivity(
                    Intent.createChooser(intent, null).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                )
                return
            }
            val intent =
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        putExtra(Intent.EXTRA_MIME_TYPES, items.map { it.mimeType }.toTypedArray())
                    }
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    val clip =
                        ClipData.newUri(resolver, items[0].suggestedFileName, uris[0])
                    for (i in 1 until items.size) {
                        clip.addItem(ClipData.Item(uris[i]))
                    }
                    clipData = clip
                }
            context.startActivity(
                Intent.createChooser(intent, null).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        }

        private fun toShareUri(
            rawUri: String,
            index: Int,
        ): Uri? {
            val parsedUri = Uri.parse(rawUri)
            return when (parsedUri.scheme) {
                ContentResolver.SCHEME_CONTENT -> parsedUri
                ContentResolver.SCHEME_FILE -> {
                    val file =
                        File(
                            requireNotNull(parsedUri.path) {
                                "File URI must contain a path: $rawUri"
                            },
                        )
                    // Skip missing files instead of crashing in getUriForFile.
                    if (!file.exists()) null else fileProviderUri(shareableFile(file, index))
                }
                null -> {
                    val file = File(rawUri)
                    if (!file.exists()) null else fileProviderUri(shareableFile(file, index))
                }
                else -> parsedUri
            }
        }

        private fun fileProviderUri(filePath: File): Uri = FileProvider.getUriForFile(context, fileProviderAuthority, filePath)

        private fun shareableFile(
            file: File,
            index: Int,
        ): File {
            if (!file.exists()) return file
            val stored = file.readBytes()
            if (!mediaStore.isEncrypted(stored)) {
                requireUnlockedForLegacyShare()
                return stagedStreamingCopy(file, index)
            }
            return when (val read = mediaStore.decryptStoredBytes(stored)) {
                is MediaFileReadResult.Ok -> {
                    val temp = stagedFileFor(file, index)
                    temp.writeBytes(read.bytes)
                    temp
                }
                MediaFileReadResult.Locked -> throw EncryptionLockedException("Encryption session locked")
                is MediaFileReadResult.Corrupt ->
                    throw DecryptFailedException("Failed to decrypt media file: ${read.message}", null)
                MediaFileReadResult.NotFound -> stagedStreamingCopy(file, index)
            }
        }

        private fun stagedStreamingCopy(
            file: File,
            index: Int,
        ): File {
            val staged = stagedFileFor(file, index)
            file.inputStream().use { input ->
                staged.outputStream().use { output -> input.copyTo(output) }
            }
            return staged
        }

        /** Index-scoped staged name so same-basename batch entries never overwrite each other. */
        private fun stagedFileFor(
            file: File,
            index: Int,
        ): File = File(shareStagingDir(), "share_${index}_${file.name}")

        private fun requireUnlockedForLegacyShare() {
            if (!mediaStore.isUnlocked()) throw EncryptionLockedException("Encryption session locked")
        }

        private fun shareStagingDir(): File = File(context.cacheDir, SHARE_STAGING_DIR_NAME).apply { mkdirs() }

        private fun prepareShareStagingDir() {
            val dir = shareStagingDir()
            dir.listFiles()?.forEach { it.deleteRecursively() }
        }

        private val fileProviderAuthority: String
            get() = "${context.packageName}.fileprovider"

        /**
         * Cache filename for shared documents: `share_{index}_[stem]_[epochMs].[ext]`.
         * The index scope (same convention as [stagedFileFor]) keeps two batch
         * entries with the same suggested name from mapping to one staged file.
         */
        internal fun shareCacheFileName(
            suggestedFileName: String,
            timestampMs: Long,
            index: Int,
        ): String {
            val safe = suggestedFileName.replace('/', '_')
            val lastDot = safe.lastIndexOf('.')
            return if (lastDot > 0) {
                val base = safe.substring(0, lastDot)
                val ext = safe.substring(lastDot)
                "share_${index}_${base}_${timestampMs}$ext"
            } else {
                "share_${index}_${safe}_$timestampMs"
            }
        }
    }
