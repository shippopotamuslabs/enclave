package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File

/** Longest preview edge in pixels; cards and grids never need more. */
internal const val PREVIEW_MAX_DIMENSION_PX: Int = 512

private const val HTML_SNAPSHOT_WIDTH_PX: Int = 800

private const val HTML_SNAPSHOT_MAX_HEIGHT_PX: Int = 1000

private const val HTML_SNAPSHOT_TIMEOUT_MS: Long = 5_000L

private const val HTML_SNAPSHOT_SETTLE_MS: Long = 250L

/**
 * Decrypted staging file for renderers that need a real file (PDFium,
 * MediaMetadataRetriever). Lives in the app cache dir and is deleted by the
 * caller in a finally block; the stored preview and primary stay encrypted.
 */
internal fun writePreviewStagingFile(
    cacheDir: File,
    prefix: String,
    bytes: ByteArray,
): File {
    val stagingDir = File(cacheDir, "library-preview-staging").apply { mkdirs() }
    val file = File(stagingDir, "$prefix-${java.util.UUID.randomUUID()}.bin")
    file.writeBytes(bytes)
    return file
}

/** Decodes an image and re-encodes a downscaled PNG preview. Null when undecodable. */
internal fun decodeImagePreviewPng(bytes: ByteArray): ByteArray? {
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    return bitmapToPng(scaleDown(decoded))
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

/** Renders PDF page 1 as a PNG preview. Null when the PDF does not open. */
internal fun pdfPagePreviewPng(
    cacheDir: File,
    bytes: ByteArray,
): ByteArray? {
    val stagingFile = writePreviewStagingFile(cacheDir, "pdf", bytes)
    var parcelFile: ParcelFileDescriptor? = null
    return try {
        parcelFile = ParcelFileDescriptor.open(stagingFile, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(parcelFile)
        try {
            if (renderer.pageCount < 1) return null
            renderer.openPage(0).use { page ->
                val pageBitmap =
                    Bitmap.createBitmap(page.width.coerceAtLeast(1), page.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                page.render(pageBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmapToPng(scaleDown(pageBitmap))
            }
        } finally {
            renderer.close()
        }
    } finally {
        parcelFile?.close()
        stagingFile.delete()
    }
}

/**
 * Snapshots self-contained HTML in a headless WebView. Runs on the main
 * dispatcher (WebView requirement); returns null on load timeout.
 */
internal suspend fun htmlSnapshotPreviewPng(
    context: Context,
    html: String,
): ByteArray? =
    withContext(Dispatchers.Main) {
        val webView = WebView(context)
        try {
            webView.settings.javaScriptEnabled = true
            val finished = CompletableDeferred<Unit>()
            webView.webViewClient =
                object : WebViewClient() {
                    override fun onPageFinished(
                        view: WebView?,
                        url: String?,
                    ) {
                        finished.complete(Unit)
                    }
                }
            webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
            withTimeoutOrNull(HTML_SNAPSHOT_TIMEOUT_MS) { finished.await() } ?: return@withContext null
            delay(HTML_SNAPSHOT_SETTLE_MS)
            snapshotWebView(webView)
        } finally {
            webView.destroy()
        }
    }

private fun snapshotWebView(webView: WebView): ByteArray? {
    webView.measure(
        View.MeasureSpec.makeMeasureSpec(HTML_SNAPSHOT_WIDTH_PX, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(HTML_SNAPSHOT_MAX_HEIGHT_PX, View.MeasureSpec.AT_MOST),
    )
    val height = webView.measuredHeight.coerceIn(1, HTML_SNAPSHOT_MAX_HEIGHT_PX)
    webView.layout(0, 0, HTML_SNAPSHOT_WIDTH_PX, height)
    val bitmap = Bitmap.createBitmap(HTML_SNAPSHOT_WIDTH_PX, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    webView.draw(canvas)
    return bitmapToPng(bitmap)
}

private fun scaleDown(bitmap: Bitmap): Bitmap {
    val longest = maxOf(bitmap.width, bitmap.height)
    if (longest <= PREVIEW_MAX_DIMENSION_PX) return bitmap
    val scale = PREVIEW_MAX_DIMENSION_PX.toFloat() / longest.toFloat()
    val scaledWidth = (bitmap.width * scale).toInt().coerceAtLeast(1)
    val scaledHeight = (bitmap.height * scale).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(bitmap, scaledWidth, scaledHeight, true)
}

private fun bitmapToPng(bitmap: Bitmap): ByteArray? {
    val output = ByteArrayOutputStream()
    return if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) output.toByteArray() else null
}
