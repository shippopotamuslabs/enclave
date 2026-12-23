package com.browntowndev.enclave.core.infrastructure.inference

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.browntowndev.enclave.core.logging.LoggingPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Raised when an encrypted-at-rest image cannot be decrypted for downscaling
 * (vault locked or corrupt ciphertext). Callers on the raw-path JNI fallback
 * must fail closed on this instead of handing the encrypted file to native.
 */
internal class EncryptedMediaUnavailableException(
    message: String,
) : IllegalStateException(message)

/** Requested maximum dimensions for [ImageDownscaler] entry points (ENC-936 grouping). */
data class ImageDownscaleSize(
    val width: Int,
    val height: Int,
)

/**
 * Utility for downscaling and normalizing images before passing them to inference engines.
 *
 * Large images (e.g. 12MP camera photos) can cause native segmentation faults (ANRs)
 * in inference engines like LiteRT if passed directly. This utility downscales them
 * to a safe maximum dimension while preserving aspect ratio and handles EXIF rotation.
 */
object ImageDownscaler {
    private const val TAG = "ImageDownscaler"
    private const val DEFAULT_REQ_WIDTH = 1024
    private const val DEFAULT_REQ_HEIGHT = 1024

    suspend fun downscale(
        context: Context,
        imageUri: String,
        size: ImageDownscaleSize = ImageDownscaleSize(DEFAULT_REQ_WIDTH, DEFAULT_REQ_HEIGHT),
        loggingPort: LoggingPort,
        decryptBytes: ((ByteArray) -> ByteArray?)? = null,
    ): Bitmap =
        withContext(Dispatchers.IO) {
            val uri = Uri.parse(imageUri)
            val resolvedBytes =
                resolveDecryptedBytes(
                    decryptBytes = decryptBytes,
                    imageUri = imageUri,
                    openStream = { openImageStream(context = context, uri = uri) },
                )
            val streamFactory: () -> InputStream? = {
                resolvedBytes?.let { ByteArrayInputStream(it) }
                    ?: openImageStream(context = context, uri = uri)
            }
            val bitmap =
                decodeSampledBitmap(
                    streamFactory = streamFactory,
                    reqWidth = size.width,
                    reqHeight = size.height,
                    imageUri = imageUri,
                )
            val rotatedBitmap =
                applyExifOrientation(
                    bitmap = bitmap,
                    streamFactory = streamFactory,
                    imageUri = imageUri,
                    loggingPort = loggingPort,
                )
            val resizedBitmap = resizeToFit(rotatedBitmap, size.width, size.height)
            recycleSupersededBitmaps(
                original = bitmap,
                rotated = rotatedBitmap,
                resized = resizedBitmap,
            )
            resizedBitmap
        }

    private fun openImageStream(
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
    private fun resolveDecryptedBytes(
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

    private fun decodeSampledBitmap(
        streamFactory: () -> InputStream?,
        reqWidth: Int,
        reqHeight: Int,
        imageUri: String,
    ): Bitmap {
        val options =
            BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inMutable = true
                inJustDecodeBounds = true
                streamFactory()?.use { BitmapFactory.decodeStream(it, null, this) }

                this.inSampleSize = calculateInSampleSize(outWidth, outHeight, reqWidth, reqHeight)
                inJustDecodeBounds = false
            }
        return requireNotNull(streamFactory()?.use { BitmapFactory.decodeStream(it, null, options) }) {
            "Unable to decode image URI: $imageUri"
        }
    }

    private fun applyExifOrientation(
        bitmap: Bitmap,
        streamFactory: () -> InputStream?,
        imageUri: String,
        loggingPort: LoggingPort,
    ): Bitmap {
        var rotatedBitmap = bitmap
        try {
            val orientation =
                streamFactory()?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
            val matrix = orientationMatrix(orientation)
            if (!matrix.isIdentity) {
                rotatedBitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            }
        } catch (e: Exception) {
            loggingPort.warning(TAG, "Failed to read or apply Exif orientation for $imageUri", e)
        }
        return rotatedBitmap
    }

    private fun orientationMatrix(orientation: Int): Matrix {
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

    private fun recycleSupersededBitmaps(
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

    suspend fun downscaleToPngBytes(
        context: Context,
        imageUri: String,
        size: ImageDownscaleSize = ImageDownscaleSize(DEFAULT_REQ_WIDTH, DEFAULT_REQ_HEIGHT),
        loggingPort: LoggingPort,
        decryptBytes: ((ByteArray) -> ByteArray?)? = null,
    ): ByteArray =
        withContext(Dispatchers.IO) {
            val bitmap = downscale(context, imageUri, size, loggingPort = loggingPort, decryptBytes = decryptBytes)
            val pngBytes =
                ByteArrayOutputStream().use { stream ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                    stream.toByteArray()
                }
            bitmap.recycle()
            // Aggressive GC hint before passing back to native engine
            System.gc()
            pngBytes
        }

    suspend fun downscaleToTempFile(
        context: Context,
        imageUri: String,
        size: ImageDownscaleSize = ImageDownscaleSize(DEFAULT_REQ_WIDTH, DEFAULT_REQ_HEIGHT),
        loggingPort: LoggingPort,
        decryptBytes: ((ByteArray) -> ByteArray?)? = null,
    ): String =
        withContext(Dispatchers.IO) {
            val bytes = downscaleToPngBytes(context, imageUri, size, loggingPort = loggingPort, decryptBytes = decryptBytes)
            val tempFile = File.createTempFile("downscaled_", ".png", context.cacheDir)
            tempFile.writeBytes(bytes)
            tempFile.absolutePath
        }

    internal fun calculateInSampleSize(
        outWidth: Int,
        outHeight: Int,
        reqWidth: Int,
        reqHeight: Int,
    ): Int {
        if (outWidth <= reqWidth && outHeight <= reqHeight) {
            return 1
        }

        val widthRatio = max(1, ceil(outWidth.toDouble() / reqWidth.toDouble()).toInt())
        val heightRatio = max(1, ceil(outHeight.toDouble() / reqHeight.toDouble()).toInt())
        return max(widthRatio, heightRatio)
    }

    internal fun resizeToFit(
        bitmap: Bitmap,
        reqWidth: Int,
        reqHeight: Int,
    ): Bitmap {
        val (targetWidth, targetHeight) =
            calculateTargetDimensions(
                width = bitmap.width,
                height = bitmap.height,
                reqWidth = reqWidth,
                reqHeight = reqHeight,
            )
        val scaled =
            if (targetWidth == bitmap.width && targetHeight == bitmap.height) {
                bitmap
            } else {
                Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
            }

        if (scaled.config != Bitmap.Config.ARGB_8888) {
            val converted = scaled.copy(Bitmap.Config.ARGB_8888, true)
            if (scaled != bitmap) {
                scaled.recycle()
            }
            return converted ?: scaled // Fallback to original if copy fails
        }

        return scaled
    }

    internal fun calculateTargetDimensions(
        width: Int,
        height: Int,
        reqWidth: Int,
        reqHeight: Int,
    ): Pair<Int, Int> {
        if (width <= reqWidth && height <= reqHeight) {
            return width to height
        }

        val widthScale = reqWidth.toFloat() / width.toFloat()
        val heightScale = reqHeight.toFloat() / height.toFloat()
        val scale = min(widthScale, heightScale)
        val targetWidth = max(1, (width * scale).roundToInt())
        val targetHeight = max(1, (height * scale).roundToInt())
        return targetWidth to targetHeight
    }
}
