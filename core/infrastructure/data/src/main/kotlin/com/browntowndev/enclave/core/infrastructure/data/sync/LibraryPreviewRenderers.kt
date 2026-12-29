package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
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

/** Renders PDF page 1 as a PNG preview. Null when the PDF does not open. */
internal fun pdfPagePreviewPng(
    cacheDir: File,
    bytes: ByteArray,
): ByteArray? = renderPdfPage(cacheDir, bytes, pageIndex = 0, maxDimensionPx = PREVIEW_MAX_DIMENSION_PX)?.pngBytes

internal data class RenderedPdfPage(
    val pngBytes: ByteArray,
    val pageCount: Int,
)

internal fun renderPdfPage(
    cacheDir: File,
    bytes: ByteArray,
    pageIndex: Int,
    maxDimensionPx: Int,
): RenderedPdfPage? {
    val stagingFile = writePreviewStagingFile(cacheDir, "pdf", bytes)
    var parcelFile: ParcelFileDescriptor? = null
    return try {
        parcelFile = ParcelFileDescriptor.open(stagingFile, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(parcelFile)
        try {
            renderPdfPage(renderer, pageIndex, maxDimensionPx)
        } finally {
            renderer.close()
        }
    } finally {
        parcelFile?.close()
        stagingFile.delete()
    }
}

private fun renderPdfPage(
    renderer: PdfRenderer,
    pageIndex: Int,
    maxDimensionPx: Int,
): RenderedPdfPage? {
    if (pageIndex !in 0 until renderer.pageCount) return null
    return renderer.openPage(pageIndex).use { page ->
        val scale =
            minOf(
                maxDimensionPx.toFloat() / page.width.coerceAtLeast(1).toFloat(),
                maxDimensionPx.toFloat() / page.height.coerceAtLeast(1).toFloat(),
                1f,
            )
        val pageBitmap =
            Bitmap.createBitmap(
                (page.width * scale).toInt().coerceAtLeast(1),
                (page.height * scale).toInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
        val matrix = Matrix().apply { setScale(scale, scale) }
        page.render(pageBitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        bitmapToPng(pageBitmap)?.let { pngBytes -> RenderedPdfPage(pngBytes = pngBytes, pageCount = renderer.pageCount) }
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
            webView.settings.allowFileAccess = false
            webView.settings.allowContentAccess = false
            val finished = CompletableDeferred<Unit>()
            webView.webViewClient =
                object : WebViewClient() {
                    override fun onPageFinished(
                        view: WebView?,
                        url: String?,
                    ) {
                        finished.complete(Unit)
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean = true

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val scheme = request?.url?.scheme
                        if (scheme == "data" || scheme == "blob") return null
                        return WebResourceResponse("text/plain", "UTF-8", ByteArray(0).inputStream())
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
