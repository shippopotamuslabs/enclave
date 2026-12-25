package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest

/** ENC-1073 goldens: full ChatScreen with provider-down / usage snackbars. */
@PreviewTest
@Preview(name = "ProviderDown Light", showBackground = true)
@Composable
fun ChatSnackbarProviderDownLightScreenshot() {
    Box(modifier = Modifier.width(360.dp).height(640.dp)) {
        PreviewChatSnackbarProviderDownLight()
    }
}

@PreviewTest
@Preview(name = "ProviderDown Dark", showBackground = true)
@Composable
fun ChatSnackbarProviderDownDarkScreenshot() {
    Box(modifier = Modifier.width(360.dp).height(640.dp)) {
        PreviewChatSnackbarProviderDownDark()
    }
}

@PreviewTest
@Preview(name = "Usage Light", showBackground = true)
@Composable
fun ChatSnackbarUsageLightScreenshot() {
    Box(modifier = Modifier.width(360.dp).height(640.dp)) {
        PreviewChatSnackbarUsageLight()
    }
}

@PreviewTest
@Preview(name = "Usage Dark", showBackground = true)
@Composable
fun ChatSnackbarUsageDarkScreenshot() {
    Box(modifier = Modifier.width(360.dp).height(640.dp)) {
        PreviewChatSnackbarUsageDark()
    }
}
