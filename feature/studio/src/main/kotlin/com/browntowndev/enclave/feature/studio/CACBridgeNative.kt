package com.browntowndev.enclave.feature.studio

import android.webkit.JavascriptInterface

/**
 * Native half of the living-document bridge (ENC-1088): the only JS interface.
 * Page payloads are untrusted: blank or oversized strings never reach the
 * save path (the ViewModel validates structure and size again).
 */
internal class CACBridgeNative(
    private val onStateChanged: (String) -> Unit,
) {
    @JavascriptInterface
    fun setState(stateJson: String?) {
        if (stateJson.isNullOrBlank()) return
        if (stateJson.length > MAX_BRIDGE_STATE_CHARS) return
        onStateChanged(stateJson)
    }
}

private const val MAX_BRIDGE_STATE_CHARS: Int = 512 * 1024
