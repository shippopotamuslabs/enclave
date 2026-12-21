package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.EnclaveShimmer
import com.browntowndev.enclave.core.ui.component.EnclaveSkeletonBox
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Both-family screenshot goldens for the ENC-793 shared skeleton box. */
@PreviewTest
@Preview(name = "SkeletonBox Tonal Light", showBackground = true)
@Composable
fun SkeletonBoxTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SkeletonBoxSample()
    }
}

@PreviewTest
@Preview(name = "SkeletonBox Tonal Dark", showBackground = true)
@Composable
fun SkeletonBoxTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SkeletonBoxSample()
    }
}

@PreviewTest
@Preview(name = "SkeletonBox Neo Light", showBackground = true)
@Composable
fun SkeletonBoxNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SkeletonBoxSample()
    }
}

@PreviewTest
@Preview(name = "SkeletonBox Neo Dark", showBackground = true)
@Composable
fun SkeletonBoxNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SkeletonBoxSample()
    }
}

@Composable
private fun SkeletonBoxSample() {
    Box(modifier = Modifier.padding(16.dp)) {
        EnclaveSkeletonBox(
            shimmer = EnclaveShimmer.fixed(progressState = remember { mutableStateOf(0.5f) }),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            shape = EnclaveThemeAccessor.shapes.panel,
        )
    }
}
