package com.browntowndev.enclave.feature.history

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.EnclaveShimmer
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * Both-family goldens for migrated history list surfaces (ENC-420): chat row
 * and shimmer skeleton (4.dp literal clips now read
 * EnclaveThemeAccessor.shapes.extraSmallCorner, value-identical both
 * families).
 */
@PreviewTest
@Preview(name = "HistoryItems Tonal Light", showBackground = true)
@Composable
fun HistoryItemsTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        HistoryItemsSample()
    }
}

@PreviewTest
@Preview(name = "HistoryItems Tonal Dark", showBackground = true)
@Composable
fun HistoryItemsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        HistoryItemsSample()
    }
}

@PreviewTest
@Preview(name = "HistoryItems Neo Light", showBackground = true)
@Composable
fun HistoryItemsNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        HistoryItemsSample()
    }
}

@PreviewTest
@Preview(name = "HistoryItems Neo Dark", showBackground = true)
@Composable
fun HistoryItemsNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        HistoryItemsSample()
    }
}

@Composable
private fun HistoryItemsSample() {
    val progressState = remember { mutableStateOf(0.5f) }
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = EnclaveThemeAccessor.colors.surfaceBase,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            HistoryChatItem(
                chat =
                    HistoryChat(
                        id = "screenshot-1",
                        name = "Agent planning session",
                        lastMessageDateTime = "Today, 2:30 PM",
                        isPinned = false,
                    ),
                onClick = {},
                onShowOptions = {},
            )
            Spacer(modifier = Modifier.height(16.dp))
            HistoryChatSkeletonItem(
                shimmer =
                    EnclaveShimmer(
                        progressState = progressState,
                        baseColor = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.05f),
                        highlightColor = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.15f),
                    ),
            )
        }
    }
}
