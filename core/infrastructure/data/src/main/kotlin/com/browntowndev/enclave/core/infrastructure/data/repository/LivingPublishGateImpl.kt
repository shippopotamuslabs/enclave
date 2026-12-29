package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.browntowndev.enclave.application.port.repository.LivingPublishGateOutcome
import com.browntowndev.enclave.application.port.repository.LivingPublishGatePort
import com.browntowndev.enclave.application.port.repository.LivingPublishGateRequest
import com.browntowndev.enclave.domain.model.cac.CacStateSchemaExtractor
import com.browntowndev.enclave.domain.model.cac.LivingPublishGateInput
import com.browntowndev.enclave.domain.model.cac.LivingPublishGatePolicy
import com.browntowndev.enclave.domain.model.cac.LivingPublishPrecheck
import com.browntowndev.enclave.domain.model.cac.PublishGateFailure
import com.browntowndev.enclave.domain.model.cac.PublishGateFailureReason
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

private const val LOAD_TIMEOUT_MS: Long = 5_000L
private const val JS_CALL_TIMEOUT_MS: Long = 500L
private const val SETTLE_MS: Long = 300L

/**
 * [LivingPublishGatePort] adapter (ENC-1096): pure domain checks first;
 * survivors load-test in a headless WebView on the main dispatcher,
 * mirroring the snapshot renderer. The stub bridge serves the migrated
 * state so page load code runs against the state it would publish with.
 * JS errors and load timeouts refuse the publish.
 */
@Singleton
class LivingPublishGateImpl
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : LivingPublishGatePort {
        override suspend fun evaluate(request: LivingPublishGateRequest): LivingPublishGateOutcome {
            val precheck =
                LivingPublishGatePolicy.check(
                    LivingPublishGateInput(
                        htmlText = request.htmlText,
                        extraction = CacStateSchemaExtractor.extract(request.htmlText),
                        savedStateJson = request.savedStateJson,
                        migrations = request.migrations,
                        existingCarriesStateOrSchema = request.existingCarriesStateOrSchema,
                        manifestSchemaVersion = request.manifestSchemaVersion,
                        manifestSchemaHash = request.manifestSchemaHash,
                    ),
                )
            return when (precheck) {
                is LivingPublishPrecheck.Failed -> LivingPublishGateOutcome.Failed(precheck.reasons)
                is LivingPublishPrecheck.Passed -> loadTest(request, precheck)
            }
        }

        private suspend fun loadTest(
            request: LivingPublishGateRequest,
            precheck: LivingPublishPrecheck.Passed,
        ): LivingPublishGateOutcome {
            if (!precheck.plan.loadTestRequired) return LivingPublishGateOutcome.Passed(precheck.plan)
            val stateJson = precheck.plan.migratedStateJson ?: "{}"
            return when (val load = loadHtml(request.htmlText, stateJson)) {
                LoadOutcome.TimedOut ->
                    LivingPublishGateOutcome.Failed(
                        listOf(PublishGateFailure(PublishGateFailureReason.LOAD_TIMEOUT)),
                    )
                is LoadOutcome.Loaded ->
                    if (load.errors.isEmpty()) {
                        LivingPublishGateOutcome.Passed(precheck.plan)
                    } else {
                        LivingPublishGateOutcome.Failed(
                            load.errors.map { PublishGateFailure(PublishGateFailureReason.LOAD_ERROR, detail = it) },
                        )
                    }
            }
        }

        private suspend fun loadHtml(
            html: String,
            stateJson: String,
        ): LoadOutcome =
            withContext(Dispatchers.Main) {
                val webView = WebView(context)
                try {
                    loadInto(webView, html, stateJson)
                } finally {
                    webView.destroy()
                }
            }

        private suspend fun loadInto(
            webView: WebView,
            html: String,
            stateJson: String,
        ): LoadOutcome {
            configure(webView)
            val finished = CompletableDeferred<Unit>()
            webView.webViewClient = loadClient(finished)
            webView.loadDataWithBaseURL(null, withGateBridge(html, stateJson), "text/html", "UTF-8", null)
            withTimeoutOrNull(LOAD_TIMEOUT_MS) { finished.await() } ?: return LoadOutcome.TimedOut
            delay(SETTLE_MS)
            return LoadOutcome.Loaded(collectErrors(webView))
        }

        private fun configure(webView: WebView) {
            webView.settings.javaScriptEnabled = true
            webView.settings.allowFileAccess = false
            webView.settings.allowContentAccess = false
            webView.settings.domStorageEnabled = false
            webView.settings.databaseEnabled = false
        }

        private fun loadClient(finished: CompletableDeferred<Unit>): WebViewClient =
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

        private suspend fun collectErrors(webView: WebView): List<String> {
            val deferred = CompletableDeferred<String>()
            webView.evaluateJavascript("(window.__cacGateErrors||[]).join('\\n')") { result ->
                deferred.complete(result?.trim('"') ?: "")
            }
            val joined = withTimeoutOrNull(JS_CALL_TIMEOUT_MS) { deferred.await() } ?: return emptyList()
            return joined.lines().filter { it.isNotBlank() }
        }
    }

private sealed interface LoadOutcome {
    data object TimedOut : LoadOutcome

    data class Loaded(
        val errors: List<String>,
    ) : LoadOutcome
}

/** Leading doctype (with BOM/prolog tolerance) the gate shim inserts after. */
private val GATE_DOCTYPE_PREFIX: Regex =
    Regex(
        """^\uFEFF?\s*(<!--[\s\S]*?-->\s*|<\?[\s\S]*?\?>\s*|<!\[CDATA\[[\s\S]*?\]\]>\s*)*<!doctype[^>]*>""",
        RegexOption.IGNORE_CASE,
    )

/**
 * Error-collector plus seeded-state bridge shim (ENC-1096): records
 * window errors, unhandled rejections, and console.error calls before
 * page script runs; `getState()` returns the migrated state.
 */
internal fun withGateBridge(
    html: String,
    stateJson: String,
): String {
    val shim = gateShim(stateJson)
    val match = GATE_DOCTYPE_PREFIX.find(html) ?: return shim + html
    return html.substring(0, match.value.length) + shim + html.substring(match.value.length)
}

/** Quotes [text] as a JS string literal without org.json (not mocked in unit tests). */
private fun quoteJsString(text: String): String =
    buildString {
        append('"')
        for (ch in text) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
        append('"')
    }

private fun gateShim(stateJson: String): String {
    val quoted = quoteJsString(stateJson)
    return "<script>" +
        "window.__cacGateErrors=[];" +
        "window.addEventListener('error',function(e){window.__cacGateErrors.push(String(e.message||e.error||'error'));});" +
        "window.addEventListener('unhandledrejection',function(e){window.__cacGateErrors.push(String(e.reason));});" +
        "var __cacConsoleError=console.error;" +
        "console.error=function(){window.__cacGateErrors.push(Array.prototype.join.call(arguments,' '));" +
        "return __cacConsoleError.apply(console,arguments);}; " +
        "window.__cacGateState=" + quoted + ";" +
        "window.CACBridge={" +
        "getState:function(){try{return JSON.parse(window.__cacGateState||'{}');}catch(e){return {};}}, " +
        "setState:function(v){window.__cacGateState=JSON.stringify(v||{});return Promise.resolve(true);}};" +
        "</script>"
}
