package com.browntowndev.enclave.feature.studio

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.viewinterop.AndroidView
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import org.json.JSONObject
import java.io.ByteArrayInputStream

internal const val LIVING_HTML_VIEW_URL: String = "https://library.local/view"

private val DOCTYPE_PREFIX: Regex = Regex("^\\s*<!DOCTYPE[^>]*>", RegexOption.IGNORE_CASE)

/**
 * Document served at [LIVING_HTML_VIEW_URL]: the `window.CACBridge` shim runs
 * before page script (after any doctype, so standards mode survives),
 * `getState()` returns the latest object synchronously, and `setState(state)`
 * updates that snapshot, forwards the write natively, resolves after the
 * native call accepts it, and rejects when the bridge call throws.
 */
internal fun interceptedLivingHtml(
    htmlText: String,
    initialStateJson: String,
): ByteArray {
    // The HTML parser closes a script block on "</script" even inside a JS string, so escape "<".
    val escaped = JSONObject.quote(initialStateJson).replace("<", "\\u003c")
    val shim =
        "<script>" +
            "window.__cacInitialState = $escaped;" +
            "window.CACBridge = {" +
            "getState: function () { try { return JSON.parse(window.__cacInitialState || \"{}\"); } catch (e) { return {}; } }," +
            "setState: function (state) { return new Promise(function (resolve, reject) { " +
            "try { var serialized = JSON.stringify(state); window.__cacInitialState = serialized; " +
            "window.__cacNative.setState(serialized); resolve(); } catch (e) { reject(e); } }); }" +
            "};</script>"
    val doctype = DOCTYPE_PREFIX.find(htmlText)
    val body =
        if (doctype != null) {
            doctype.value + shim + htmlText.substring(doctype.value.length)
        } else {
            shim + htmlText
        }
    return body.toByteArray(Charsets.UTF_8)
}

/** Applies hardened offline defaults shared by the living-HTML and Office document WebViews. */
internal fun WebSettings.applyHardenedLibraryDefaults(
    allowJavaScript: Boolean,
    allowZoom: Boolean,
) {
    javaScriptEnabled = allowJavaScript
    domStorageEnabled = false
    databaseEnabled = false
    allowFileAccess = false
    allowContentAccess = false
    allowFileAccessFromFileURLs = false
    setGeolocationEnabled(false)
    setSupportZoom(allowZoom)
    builtInZoomControls = allowZoom
    displayZoomControls = false
    useWideViewPort = allowZoom
    loadWithOverviewMode = allowZoom
    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
}

/**
 * Fullscreen living-HTML surface (ENC-1088). Serves the document from the
 * intercepted local URL so no file or network access exists; subresources
 * other than `data:`/`blob:` are refused, and DOM storage stays off. The
 * WebView recreates only when the document text changes; the latest
 * persisted state is read at intercept time via [rememberUpdatedState].
 */
@Composable
internal fun LivingHtmlWebView(
    htmlText: String,
    initialStateJson: String,
    onStateChanged: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (LocalInspectionMode.current) {
        Box(modifier = modifier.fillMaxSize().background(EnclaveThemeAccessor.colors.surfaceBase))
        return
    }
    val currentHtmlText by rememberUpdatedState(htmlText)
    val currentInitialStateJson by rememberUpdatedState(initialStateJson)
    val currentOnStateChanged by rememberUpdatedState(onStateChanged)
    key(htmlText) {
        AndroidView(
            factory = {
                WebView(it).apply {
                    settings.applyHardenedLibraryDefaults(allowJavaScript = true, allowZoom = false)
                    addJavascriptInterface(CACBridgeNative { json -> currentOnStateChanged(json) }, "__cacNative")
                    webViewClient =
                        object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean = request?.url?.toString() != LIVING_HTML_VIEW_URL

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): WebResourceResponse? {
                                val url = request?.url?.toString().orEmpty()
                                if (request?.isForMainFrame == true && url == LIVING_HTML_VIEW_URL) {
                                    val body = interceptedLivingHtml(currentHtmlText, currentInitialStateJson)
                                    return WebResourceResponse("text/html", "UTF-8", ByteArrayInputStream(body))
                                }
                                val scheme = request?.url?.scheme
                                if (scheme == "data" || scheme == "blob") return null
                                return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                            }
                        }
                    loadUrl(LIVING_HTML_VIEW_URL)
                }
            },
            modifier = modifier.fillMaxSize(),
            onRelease = { it.destroy() },
        )
    }
}
