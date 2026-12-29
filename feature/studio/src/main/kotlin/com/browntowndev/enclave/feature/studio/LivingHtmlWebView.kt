package com.browntowndev.enclave.feature.studio

import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.viewinterop.AndroidView
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import org.json.JSONObject
import java.io.ByteArrayInputStream

internal const val LIVING_HTML_VIEW_URL: String = "https://library.local/view"

/**
 * Document served at [LIVING_HTML_VIEW_URL]: the `window.CACBridge` shim runs
 * before page script, `getState()` returns the persisted object synchronously,
 * and `setState(state)` resolves after the native side accepts the write.
 */
internal fun interceptedLivingHtml(
    htmlText: String,
    initialStateJson: String,
): ByteArray {
    val shim =
        "<script>" +
            "window.__cacInitialState = ${JSONObject.quote(initialStateJson)};" +
            "window.CACBridge = {" +
            "getState: function () { try { return JSON.parse(window.__cacInitialState || \"{}\"); } catch (e) { return {}; } }," +
            "setState: function (state) { return new Promise(function (resolve) { " +
            "try { window.__cacNative.setState(JSON.stringify(state)); } catch (e) { } resolve(); }); }" +
            "};</script>"
    return (shim + htmlText).toByteArray(Charsets.UTF_8)
}

/**
 * Fullscreen living-HTML surface (ENC-1088). Serves the document from the
 * intercepted local URL so no file or network access exists; subresources
 * other than `data:`/`blob:` are refused, and DOM storage stays off.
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
    key(htmlText, initialStateJson) {
        AndroidView(
            factory = {
                WebView(it).apply {
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = false
                        databaseEnabled = false
                        allowFileAccess = false
                        allowContentAccess = false
                        allowFileAccessFromFileURLs = false
                        setGeolocationEnabled(false)
                        builtInZoomControls = false
                        displayZoomControls = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    }
                    addJavascriptInterface(CACBridgeNative(onStateChanged), "__cacNative")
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
                                    val body = interceptedLivingHtml(htmlText, initialStateJson)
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
