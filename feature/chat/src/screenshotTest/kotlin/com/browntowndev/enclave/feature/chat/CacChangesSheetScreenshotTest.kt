package com.browntowndev.enclave.feature.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.chat.components.CacChangesSheetContent

@PreviewTest
@Preview(name = "CacChangesSheetShort Tonal Light", showBackground = true)
@Composable
fun CacChangesSheetShortTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChangesSheetShortSample() }
    }
}

@PreviewTest
@Preview(name = "CacChangesSheetShort Tonal Dark", showBackground = true)
@Composable
fun CacChangesSheetShortTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChangesSheetShortSample() }
    }
}

@PreviewTest
@Preview(name = "CacChangesSheetLong Tonal Light", showBackground = true)
@Composable
fun CacChangesSheetLongTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChangesSheetLongSample() }
    }
}

@PreviewTest
@Preview(name = "CacChangesSheetLong Tonal Dark", showBackground = true)
@Composable
fun CacChangesSheetLongTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChangesSheetLongSample() }
    }
}

@PreviewTest
@Preview(name = "CacChangesSheetEmpty Tonal Light", showBackground = true)
@Composable
fun CacChangesSheetEmptyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChangesSheetSample(rows = emptyList()) }
    }
}

@PreviewTest
@Preview(name = "CacChangesSheetEmpty Tonal Dark", showBackground = true)
@Composable
fun CacChangesSheetEmptyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChangesSheetSample(rows = emptyList()) }
    }
}

@PreviewTest
@Preview(name = "CacChangesSheetError Tonal Light", showBackground = true)
@Composable
fun CacChangesSheetErrorTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChangesSheetErrorSample() }
    }
}

@PreviewTest
@Preview(name = "CacChangesSheetError Tonal Dark", showBackground = true)
@Composable
fun CacChangesSheetErrorTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChangesSheetErrorSample() }
    }
}

@Composable
private fun CacChangesSheetSample(rows: List<CacChangeRowUi>) {
    EnclaveStagedSheet {
        CacChangesSheetContent(
            changes =
                CacChangesSheetUiState(
                    visible = true,
                    rows = rows,
                    clean = rows.isEmpty(),
                ),
        )
    }
}

@Composable
private fun CacChangesSheetShortSample() {
    CacChangesSheetSample(
        rows =
            listOf(
                CacChangeRowUi(
                    path = "core/infrastructure/data/cac/CacEndpointResolver.kt",
                    fileName = "CacEndpointResolver.kt",
                    directory = "core/infrastructure/data/cac",
                    additions = 20,
                    deletions = 72,
                ),
                CacChangeRowUi(
                    path = "README.md",
                    fileName = "README.md",
                    directory = null,
                    additions = 3,
                    deletions = 1,
                ),
                CacChangeRowUi(
                    path = "app/src/debug/DebugCacOverrideModule.kt",
                    fileName = "DebugCacOverrideModule.kt",
                    directory = "app/src/debug",
                    additions = 19,
                    deletions = 0,
                ),
            ),
    )
}

private fun changeRow(
    fileName: String,
    additions: Int,
    deletions: Int,
): CacChangeRowUi =
    CacChangeRowUi(
        path = fileName,
        fileName = fileName,
        directory = null,
        additions = additions,
        deletions = deletions,
    )

@Composable
private fun CacChangesSheetLongSample() {
    val named =
        listOf(
            changeRow("build.gradle.kts", additions = 28, deletions = 0),
            changeRow("CacConnectionTesterPortImpl.kt", additions = 20, deletions = 9),
            changeRow("CacDaemonOverrideProvider.kt", additions = 13, deletions = 0),
            changeRow("CacEffectiveEndpointPort.kt", additions = 10, deletions = 13),
            changeRow("CacEndpointResolver.kt", additions = 8, deletions = 21),
            changeRow("ListCacEnvironmentsUseCaseTest.kt", additions = 6, deletions = 11),
            changeRow("DebugCacOverrideModule.kt", additions = 4, deletions = 0),
            changeRow("CacSettingsScreen.kt", additions = 0, deletions = 18),
            changeRow("CacConfigViewModel.kt", additions = 0, deletions = 9),
            changeRow("CacDaemonUrlStore.kt", additions = 1, deletions = 6),
            changeRow("GatewayEndpointProvider.kt", additions = 5, deletions = 1),
            changeRow("CacAuthInterceptor.kt", additions = 3, deletions = 2),
            changeRow("EnclaveAppModule.kt", additions = 2, deletions = 2),
            changeRow("CacSessionBanner.kt", additions = 4, deletions = 3),
            changeRow("WorkingDiffViewModel.kt", additions = 2, deletions = 1),
        )
    val filler = (16..29).map { index -> changeRow("FeatureFile$index.kt", additions = 0, deletions = 0) }
    CacChangesSheetSample(rows = named + filler)
}

@Composable
private fun CacChangesSheetErrorSample() {
    EnclaveStagedSheet {
        CacChangesSheetContent(
            changes =
                CacChangesSheetUiState(
                    visible = true,
                    rows = emptyList(),
                    clean = false,
                ),
        )
    }
}
