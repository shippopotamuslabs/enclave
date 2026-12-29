package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val HTML_LOAD_TIMEOUT_MS: Long = 5_000L

private const val HTML_SETTLE_TIMEOUT_MS: Long = 3_000L

private const val HTML_JS_CALL_TIMEOUT_MS: Long = 500L

private const val HTML_SNAPSHOT_SETTLE_POLL_MS: Long = 250L

private const val HTML_SNAPSHOT_STABLE_POLLS: Int = 2

/**
 * Default-state bridge shim for snapshots (ENC-1280): living documents load
 * with an in-memory state slot, matching viewer semantics without native
 * persistence. State set in the page is readable by the page, nothing more.
 */
private const val HTML_DEFAULT_BRIDGE_SHIM: String =
    "<script>window.CACBridge=window.CACBridge||(function(){var s={};return {" +
        "getState:function(){try{return JSON.parse(JSON.stringify(s));}catch(e){return {};}},"+
        "setState:function(v){s=v||{};return Promise.resolve(true);}};})();</script>"

/** Leading BOM, whitespace, comments, and processing instructions before a doctype (ENC-1280). */
private val HTML_DOCTYPE_PREFIX: Regex =
    Regex(
        """^\uFEFF?\s*(<!--[\s\S]*?-->\s*|<\?[\s\S]*?\?>\s*|<!\[CDATA\[[\s\S]*?\]\]>\s*)*<!doctype[^>]*>""",
        RegexOption.IGNORE_CASE,
    )

/**
 * Snapshots self-contained HTML in a headless WebView. WebView capture
 * runs on the main dispatcher (WebView requirement); PNG encoding runs
 * off the main thread. Returns null on load timeout. The settle wait is
 * best-effort: a page that never quiets still captures. Transparent
 * backgrounds composite onto [backgroundArgb] (the theme surface colour
 * supplied by the caller, ENC-1280).
 */
internal suspend fun htmlSnapshotPreviewPng(
    context: Context,
    html: String,
    backgroundArgb: Int,
): ByteArray? {
    val bitmap =
        withContext(Dispatchers.Main) {
            val webView = WebView(context)
            try {
                webView.settings.javaScriptEnabled = true
                webView.settings.allowFileAccess = false
                webView.settings.allowContentAccess = false
                webView.settings.domStorageEnabled = false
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
                val edgePx = squarePreviewEdgePx(context.resources.displayMetrics.density)
                webView.loadDataWithBaseURL(null, withDefaultCacBridge(html), "text/html", "UTF-8", null)
                withTimeoutOrNull(HTML_LOAD_TIMEOUT_MS) { finished.await() } ?: return@withContext null
                layoutForCapture(webView, edgePx)
                withTimeoutOrNull(HTML_SETTLE_TIMEOUT_MS) { awaitPageSettled(webView) }
                captureWebViewBitmap(webView, edgePx, backgroundArgb)
            } finally {
                webView.destroy()
            }
        } ?: return null
    return try {
        withContext(Dispatchers.Default) { bitmapToPng(bitmap) }
    } catch (e: CancellationException) {
        bitmap.recycle()
        throw e
    }
}

/** Measures and lays out the WebView at capture size so settle polls read capture geometry. */
private fun layoutForCapture(
    webView: WebView,
    edgePx: Int,
) {
    webView.measure(
        View.MeasureSpec.makeMeasureSpec(edgePx, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(edgePx, View.MeasureSpec.AT_MOST),
    )
    webView.layout(0, 0, edgePx, edgePx)
}

/**
 * Waits for the page settle signal to stop changing (ENC-1280): two equal
 * polls a settle-window apart. A missed JS callback stops polling so the
 * caller captures the current frame instead of burning the whole budget.
 */
private suspend fun awaitPageSettled(webView: WebView) {
    var lastSignal: String? = null
    var stablePolls = 0
    while (stablePolls < HTML_SNAPSHOT_STABLE_POLLS) {
        val signal = pageSettleSignal(webView) ?: return
        val next = nextStablePoll(lastSignal, signal, stablePolls)
        lastSignal = next.first
        stablePolls = next.second
        if (stablePolls < HTML_SNAPSHOT_STABLE_POLLS) delay(HTML_SNAPSHOT_SETTLE_POLL_MS)
    }
}

/** One settle step: equal consecutive signals count toward the quiet window. */
internal fun nextStablePoll(
    previousSignal: String?,
    currentSignal: String,
    stablePolls: Int,
): Pair<String, Int> =
    if (currentSignal == previousSignal) Pair(currentSignal, stablePolls + 1) else Pair(currentSignal, 0)

/** Height, element count, and text length in one JS round trip; null when JS misses. */
private suspend fun pageSettleSignal(webView: WebView): String? {
    val deferred = CompletableDeferred<String>()
    webView.evaluateJavascript(
        "(function(){var d=document.documentElement;return (d?d.scrollHeight:0)+'|'+" +
            "document.getElementsByTagName('*').length+'|'+(document.body?document.body.innerText.length:0);})()",
    ) { result ->
        deferred.complete(result?.trim('"') ?: "")
    }
    return withTimeoutOrNull(HTML_JS_CALL_TIMEOUT_MS) { deferred.await() }
}

/** Inserts the default-state bridge shim after any doctype (ENC-1280). */
internal fun withDefaultCacBridge(html: String): String {
    val match = HTML_DOCTYPE_PREFIX.find(html) ?: return HTML_DEFAULT_BRIDGE_SHIM + html
    return html.substring(0, match.value.length) + HTML_DEFAULT_BRIDGE_SHIM + html.substring(match.value.length)
}

/**
 * Draws the WebView into a new bitmap on the calling (main) thread.
 * Ownership passes to the caller; on failure the bitmap recycles here.
 */
private fun captureWebViewBitmap(
    webView: WebView,
    edgePx: Int,
    backgroundArgb: Int,
): Bitmap {
    webView.layout(0, 0, edgePx, edgePx)
    val bitmap = Bitmap.createBitmap(edgePx, edgePx, Bitmap.Config.ARGB_8888)
    return try {
        val canvas = Canvas(bitmap)
        // Theme surface composite (ENC-1280): transparent page backgrounds sit
        // on the surface colour instead of checkerboard or black.
        canvas.drawColor(backgroundArgb)
        webView.draw(canvas)
        bitmap
    } catch (t: Throwable) {
        bitmap.recycle()
        throw t
    }
}
