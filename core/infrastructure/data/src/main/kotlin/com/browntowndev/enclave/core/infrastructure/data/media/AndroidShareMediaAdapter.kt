package com.browntowndev.enclave.core.infrastructure.data.media

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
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
        private val delegate =
            AndroidShareMediaAdapterDelegate(
                context = context,
                mediaStore = mediaStore,
                fileProviderAuthority = fileProviderAuthority,
            )

        internal companion object {
            const val SHARE_STAGING_DIR_NAME = "share-staging"
        }

        override fun shareMedia(
            uris: List<String>,
            mimeType: String,
        ) {
            if (uris.isEmpty()) {
                return
            }

            delegate.prepareShareStagingDir()
            val sharedUris = uris.mapIndexedNotNull { index, rawUri -> delegate.toShareUri(rawUri, index) }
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
            delegate.prepareShareStagingDir()
            val resolver = context.contentResolver
            val uris = ArrayList<Uri>(items.size)
            val batchTimestampMs = System.currentTimeMillis()
            items.forEachIndexed { index, item ->
                val cacheName = shareCacheFileName(item.suggestedFileName, batchTimestampMs, index)
                val f = File(delegate.shareStagingDir(), cacheName)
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
