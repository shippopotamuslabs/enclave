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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.viewinterop.AndroidView
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import java.io.ByteArrayInputStream
import java.util.Locale

internal const val OFFICE_DOCUMENT_VIEW_URL: String = "https://library.local/office"
private val HEAD_CLOSE_TAG_REGEX: Regex = Regex("</head>", RegexOption.IGNORE_CASE)
private const val RGB_MASK: Int = 0xFFFFFF

/** Semantic theme colors forwarded from [EnclaveThemeAccessor] into Office HTML CSS variables. */
internal data class OfficeWebViewPalette(
    val backgroundHex: String,
    val surfaceHex: String,
    val surfaceSunkenHex: String,
    val textHex: String,
    val textMutedHex: String,
    val borderHex: String,
    val accentHex: String,
)

/** Injects Enclave theme CSS custom properties into script-free rendered Office HTML. */
internal fun interceptedOfficeHtml(
    htmlText: String,
    palette: OfficeWebViewPalette,
): ByteArray {
    val styleBlock =
        "<style>:root{" +
            "--enclave-bg:${palette.backgroundHex};" +
            "--enclave-surface:${palette.surfaceHex};" +
            "--enclave-surface-sunken:${palette.surfaceSunkenHex};" +
            "--enclave-text:${palette.textHex};" +
            "--enclave-text-muted:${palette.textMutedHex};" +
            "--enclave-border:${palette.borderHex};" +
            "--enclave-accent:${palette.accentHex};" +
            "}</style>"
    val headMatch = HEAD_CLOSE_TAG_REGEX.find(htmlText)
    val injected =
        if (headMatch != null) {
            htmlText.substring(0, headMatch.range.first) + styleBlock + htmlText.substring(headMatch.range.first)
        } else {
            styleBlock + htmlText
        }
    return injected.toByteArray(Charsets.UTF_8)
}

/**
 * Hardened script-free WebView for rendered Office documents (ENC-1486).
 * JavaScript and bridges stay disabled, all network/file requests are blocked
 * (only the intercepted local URL and `data:` image subresources load), and
 * pinch-to-zoom is enabled for wide tables and slides.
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
    val colors = EnclaveThemeAccessor.colors
    val palette =
        OfficeWebViewPalette(
            backgroundHex = colors.surfaceBase.toCssHex(),
            surfaceHex = colors.surfaceRaised.toCssHex(),
            surfaceSunkenHex = colors.surfaceSunken.toCssHex(),
            textHex = colors.textPrimary.toCssHex(),
            textMutedHex = colors.textMuted.toCssHex(),
            borderHex = colors.borderSubtle.toCssHex(),
            accentHex = colors.accent.toCssHex(),
        )
    val currentHtmlText by rememberUpdatedState(htmlText)
    val currentPalette by rememberUpdatedState(palette)
    key(htmlText, palette) {
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.applyHardenedLibraryDefaults(allowJavaScript = false, allowZoom = true)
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
                                    val body = interceptedOfficeHtml(currentHtmlText, currentPalette)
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

private fun Color.toCssHex(): String = String.format(Locale.US, "#%06X", RGB_MASK and toArgb())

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
