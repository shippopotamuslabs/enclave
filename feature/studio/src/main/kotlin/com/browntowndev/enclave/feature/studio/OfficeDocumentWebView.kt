package com.browntowndev.enclave.feature.studio

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.viewinterop.AndroidView
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import java.io.ByteArrayInputStream

internal const val OFFICE_DOCUMENT_VIEW_URL: String = "https://library.local/office"
private const val LIGHT_COLOR_SCHEME_META: String = "<meta name=\"color-scheme\" content=\"light\">"
private val COLOR_SCHEME_META_REGEX: Regex =
    Regex("<meta[^>]*name\\s*=\\s*[\"']color-scheme[\"'][^>]*>", RegexOption.IGNORE_CASE)
private val HEAD_CLOSE_TAG_REGEX: Regex = Regex("</head>", RegexOption.IGNORE_CASE)

/** Ensures rendered Office HTML declares a light color scheme for white-paper fidelity. */
internal fun interceptedOfficeHtml(htmlText: String): ByteArray {
    if (COLOR_SCHEME_META_REGEX.containsMatchIn(htmlText)) {
        return htmlText.toByteArray(Charsets.UTF_8)
    }
    val headMatch = HEAD_CLOSE_TAG_REGEX.find(htmlText)
    val injected =
        if (headMatch != null) {
            htmlText.substring(0, headMatch.range.first) +
                LIGHT_COLOR_SCHEME_META +
                htmlText.substring(headMatch.range.first)
        } else {
            LIGHT_COLOR_SCHEME_META + htmlText
        }
    return injected.toByteArray(Charsets.UTF_8)
}

/**
 * Hardened script-free WebView for rendered Office documents.
 * Always renders on a light white-paper canvas (matching the PDF viewer) with
 * algorithmic darkening disabled so authored dark text and light shading stay
 * legible in Dark Mode. JavaScript and bridges stay disabled, all network/file
 * requests are blocked (only the intercepted local URL and `data:` image
 * subresources load), and pinch-to-zoom is enabled for wide tables and slides.
 */
@Composable
internal fun OfficeDocumentWebView(
    htmlText: String,
    modifier: Modifier = Modifier,
) {
    if (LocalInspectionMode.current) {
        Box(modifier = modifier.fillMaxSize().background(EnclaveThemeAccessor.colors.surfaceBase))
        return
    }
    val currentHtmlText by rememberUpdatedState(htmlText)
    key(htmlText) {
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.applyHardenedLibraryDefaults(allowJavaScript = false, allowZoom = true)
                    settings.isAlgorithmicDarkeningAllowed = false
                    webViewClient =
                        object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean = request?.url?.toString() != OFFICE_DOCUMENT_VIEW_URL

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): WebResourceResponse? {
                                val url = request?.url?.toString().orEmpty()
                                if (request?.isForMainFrame == true && url == OFFICE_DOCUMENT_VIEW_URL) {
                                    val body = interceptedOfficeHtml(currentHtmlText)
                                    return WebResourceResponse("text/html", "UTF-8", ByteArrayInputStream(body))
                                }
                                if (request?.url?.scheme == "data") return null
                                return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                            }
                        }
                    loadUrl(OFFICE_DOCUMENT_VIEW_URL)
                }
            },
            modifier = modifier.fillMaxSize(),
            onRelease = { it.destroy() },
        )
    }
}

@Preview(name = "OfficeDocumentWebView Tonal Light", showBackground = true)
@Composable
private fun OfficeDocumentWebViewLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OfficeDocumentWebView(htmlText = "<!DOCTYPE html><html><head></head><body><p>Preview</p></body></html>")
    }
}

@Preview(name = "OfficeDocumentWebView Tonal Dark", showBackground = true)
@Composable
private fun OfficeDocumentWebViewDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OfficeDocumentWebView(htmlText = "<!DOCTYPE html><html><head></head><body><p>Preview</p></body></html>")
    }
}
