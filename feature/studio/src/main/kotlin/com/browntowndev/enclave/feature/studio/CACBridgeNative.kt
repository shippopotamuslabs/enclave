package com.browntowndev.enclave.feature.studio

import android.webkit.JavascriptInterface

/** Native half of the living-document bridge (ENC-1088): the only JS interface. */
internal class CACBridgeNative(
    private val onStateChanged: (String) -> Unit,
) {
    @JavascriptInterface
    fun setState(stateJson: String) {
        onStateChanged(stateJson)
    }
}
