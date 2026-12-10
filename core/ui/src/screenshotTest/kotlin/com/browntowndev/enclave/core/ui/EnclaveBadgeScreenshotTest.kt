package com.browntowndev.enclave.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBadge
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Screenshot goldens for [EnclaveBadge] across theme families (ENC-529). */
@PreviewTest
@Preview(name = "Badge Tonal Light", showBackground = true)
@Composable
fun BadgeTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveBadge(label = "On device")
    }
}

@PreviewTest
@Preview(name = "Badge Tonal Dark", showBackground = true)
@Composable
fun BadgeTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveBadge(label = "On device")
    }
}

@PreviewTest
@Preview(name = "Badge Neo Light", showBackground = true)
@Composable
fun BadgeNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveBadge(label = "On device")
    }
}

@PreviewTest
@Preview(name = "Badge Neo Dark", showBackground = true)
@Composable
fun BadgeNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveBadge(label = "On device")
    }
}
