package com.browntowndev.enclave.core.ui.component.markdown

import androidx.compose.runtime.Stable
import com.browntowndev.enclave.core.ui.theme.EnclaveMarkdownTheme

/** Stable SAM interface so Compose can skip StreamableMarkdownText when inputs are equal. */
@Stable
fun interface MarkdownThemeFactory {
    fun create(): EnclaveMarkdownTheme
}
