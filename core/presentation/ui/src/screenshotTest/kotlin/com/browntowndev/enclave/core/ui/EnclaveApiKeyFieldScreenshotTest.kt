package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveApiKeyField
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Both-family screenshot goldens for ApiKeyField (ENC-41). */
@PreviewTest
@Preview(name = "ApiKeyField Tonal Light", showBackground = true)
@Composable
fun ApiKeyFieldTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ApiKeyFieldSample() }
}

@PreviewTest
@Preview(name = "ApiKeyField Tonal Dark", showBackground = true)
@Composable
fun ApiKeyFieldTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ApiKeyFieldSample() }
}

@PreviewTest
@Preview(name = "ApiKeyField Neo Light", showBackground = true)
@Composable
fun ApiKeyFieldNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ApiKeyFieldSample() }
}

@PreviewTest
@Preview(name = "ApiKeyField Neo Dark", showBackground = true)
@Composable
fun ApiKeyFieldNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ApiKeyFieldSample() }
}

@Composable
private fun ApiKeyFieldSample() {
    EnclaveApiKeyField(
        label = "OpenAI API Key",
        value = "sk-testkey1234",
        onValueChange = {},
        keyPresent = true,
        onClearKey = {},
        modifier = Modifier.width(280.dp).padding(16.dp),
    )
}
