package com.browntowndev.enclave.core.infrastructure.inference

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.FileInputStream
import java.io.InputStream

internal fun openImageStream(
    context: Context,
    uri: Uri,
): InputStream? =
    if (uri.scheme?.lowercase() in listOf(null, "", "file")) {
        FileInputStream(uri.path ?: "")
    } else {
        context.contentResolver.openInputStream(uri)
    }

// ENC-356 slice C: resolve plaintext bytes once when a decryptor is
// supplied. Locked/corrupt (null) fails closed with a typed marker so
// callers never fall back to decoding ciphertext at the raw path.
internal fun resolveDecryptedBytes(
    decryptBytes: ((ByteArray) -> ByteArray?)?,
    imageUri: String,
    openStream: () -> InputStream?,
): ByteArray? {
    if (decryptBytes == null) return null
    val stored = requireNotNull(openStream()) { "Unable to open image URI: $imageUri" }.use { it.readBytes() }
    return decryptBytes(stored)
        ?: throw EncryptedMediaUnavailableException(
            "Encrypted image unavailable (vault locked or corrupt): $imageUri",
        )
}

internal fun orientationMatrix(orientation: Int): Matrix {
    val matrix = Matrix()
    @Suppress("MagicNumber")
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1.0f, 1.0f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
            matrix.preScale(1.0f, -1.0f)
            matrix.postRotate(180f)
        }
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.preScale(-1.0f, 1.0f)
            matrix.postRotate(90f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.preScale(-1.0f, 1.0f)
            matrix.postRotate(270f)
        }
    }
    return matrix
}

internal fun recycleSupersededBitmaps(
    original: Bitmap,
    rotated: Bitmap,
    resized: Bitmap,
) {
    if (rotated != original) {
        original.recycle()
    }
    if (resized != rotated) {
        rotated.recycle()
    }
}
