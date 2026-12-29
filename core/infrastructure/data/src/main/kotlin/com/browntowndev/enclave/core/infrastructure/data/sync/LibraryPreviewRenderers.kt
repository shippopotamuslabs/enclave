package com.browntowndev.enclave.core.infrastructure.data.sync

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import java.io.File

/** Decodes an image at preview resolution and re-encodes a PNG. Null when undecodable. */
internal fun decodeImagePreviewPng(bytes: ByteArray): ByteArray? {
    val bounds =
        BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options =
        BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight)
        }
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
    return bitmapToPng(scaleDown(decoded))
}

private fun sampleSizeFor(
    width: Int,
    height: Int,
): Int {
    var sampleSize = 1
    var sampledWidth = width
    var sampledHeight = height
    while (maxOf(sampledWidth, sampledHeight) > PREVIEW_MAX_DIMENSION_PX * 2) {
        sampleSize *= 2
        sampledWidth /= 2
        sampledHeight /= 2
    }
    return sampleSize
}

/** Extracts the first video frame as a PNG preview. Null when no frame decodes. */
internal fun videoFramePreviewPng(
    cacheDir: File,
    bytes: ByteArray,
): ByteArray? {
    val stagingFile = writePreviewStagingFile(cacheDir, "video", bytes)
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(stagingFile.absolutePath)
        val frame =
            retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
        bitmapToPng(scaleDown(frame))
    } finally {
        retriever.release()
        stagingFile.delete()
    }
}

/**
 * Renders PDF page 1 as a PNG preview at square-card resolution on a white
 * page surface, aspect preserved (ENC-1280). Null when the PDF does not open.
 */
internal fun pdfPagePreviewPng(
    cacheDir: File,
    bytes: ByteArray,
    targetEdgePx: Int = SQUARE_PREVIEW_MAX_DIMENSION_PX,
): ByteArray? =
    renderPdfPage(
        cacheDir = cacheDir,
        bytes = bytes,
        pageIndex = 0,
        maxDimensionPx = targetEdgePx,
        allowUpscale = true,
    )?.pngBytes

internal data class RenderedPdfPage(
    val pngBytes: ByteArray,
    val pageCount: Int,
)

internal fun renderPdfPage(
    cacheDir: File,
    bytes: ByteArray,
    pageIndex: Int,
    maxDimensionPx: Int,
    allowUpscale: Boolean,
): RenderedPdfPage? {
    val stagingFile = writePreviewStagingFile(cacheDir, "pdf", bytes)
    var parcelFile: ParcelFileDescriptor? = null
    return try {
        parcelFile = ParcelFileDescriptor.open(stagingFile, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(parcelFile)
        try {
            renderPdfPage(renderer, pageIndex, maxDimensionPx, allowUpscale)
        } finally {
            renderer.close()
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        // Corrupt or unreadable PDF: the documented null contract.
        null
    } finally {
        parcelFile?.close()
        stagingFile.delete()
    }
}

private fun renderPdfPage(
    renderer: PdfRenderer,
    pageIndex: Int,
    maxDimensionPx: Int,
    allowUpscale: Boolean,
): RenderedPdfPage? {
    if (pageIndex !in 0 until renderer.pageCount) return null
    return renderer.openPage(pageIndex).use { page ->
        val scale = fitScale(page.width, page.height, maxDimensionPx, allowUpscale)
        val pageBitmap =
            Bitmap.createBitmap(
                (page.width * scale).toInt().coerceAtLeast(1),
                (page.height * scale).toInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
        // White page surface (ENC-1280): transparent page areas read as a
        // page in both themes instead of compositing onto the card.
        Canvas(pageBitmap).drawColor(PDF_PAGE_BACKGROUND_ARGB)
        val matrix = Matrix().apply { setScale(scale, scale) }
        page.render(pageBitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        bitmapToPng(pageBitmap)?.let { pngBytes -> RenderedPdfPage(pngBytes = pngBytes, pageCount = renderer.pageCount) }
    }
}

private fun scaleDown(bitmap: Bitmap): Bitmap {
    val scale = fitScale(bitmap.width, bitmap.height, PREVIEW_MAX_DIMENSION_PX, allowUpscale = false)
    if (scale >= 1f) return bitmap
    val scaledWidth = (bitmap.width * scale).toInt().coerceAtLeast(1)
    val scaledHeight = (bitmap.height * scale).toInt().coerceAtLeast(1)
    val scaled = Bitmap.createScaledBitmap(bitmap, scaledWidth, scaledHeight, true)
    bitmap.recycle()
    return scaled
}
