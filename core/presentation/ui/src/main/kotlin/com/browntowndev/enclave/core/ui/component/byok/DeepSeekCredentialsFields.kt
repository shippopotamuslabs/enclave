package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.domain.model.inference.DeepSeekEndpoint

/**
 * DeepSeek BYOK base URL display. Official endpoint only; stored legacy URLs
 * are migrated by ApiModelAssetUiMapper before they reach this form (ENC-788).
 */
@Composable
fun DeepSeekBaseUrlField() {
    EnclaveOutlinedTextField(
        value = DeepSeekEndpoint.OFFICIAL.baseUrl,
        onValueChange = {},
        readOnly = true,
        label = { Text("Base URL") },
        modifier = Modifier.fillMaxWidth(),
    )
}
