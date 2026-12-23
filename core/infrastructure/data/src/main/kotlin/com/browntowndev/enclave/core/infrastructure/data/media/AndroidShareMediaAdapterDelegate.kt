package com.browntowndev.enclave.core.infrastructure.data.media
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.browntowndev.enclave.core.infrastructure.data.security.DecryptFailedException
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptionLockedException
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import java.io.File

internal class AndroidShareMediaAdapterDelegate(
    private val context: Context,
    private val mediaStore: EncryptedMediaFileStore,
    private val fileProviderAuthority: String,
) {
    fun toShareUri(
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

    fun fileProviderUri(filePath: File): Uri = FileProvider.getUriForFile(context, fileProviderAuthority, filePath)

    fun shareableFile(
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

    fun stagedStreamingCopy(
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
    fun stagedFileFor(
        file: File,
        index: Int,
    ): File = File(shareStagingDir(), "share_${index}_${file.name}")

    fun requireUnlockedForLegacyShare() {
        if (!mediaStore.isUnlocked()) throw EncryptionLockedException("Encryption session locked")
    }

    fun shareStagingDir(): File = File(context.cacheDir, AndroidShareMediaAdapter.SHARE_STAGING_DIR_NAME).apply { mkdirs() }

    fun prepareShareStagingDir() {
        val dir = shareStagingDir()
        dir.listFiles()?.forEach { it.deleteRecursively() }
    }
}
