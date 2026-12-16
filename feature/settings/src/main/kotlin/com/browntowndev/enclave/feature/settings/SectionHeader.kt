package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader

/** @deprecated Prefer [EnclaveSectionHeader]; kept for other settings flows still on legacy section headers. */
@Composable
fun SectionHeader(text: String) {
    EnclaveSectionHeader(text = text)
}
