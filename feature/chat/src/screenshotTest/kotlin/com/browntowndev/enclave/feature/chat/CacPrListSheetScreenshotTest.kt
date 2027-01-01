package com.browntowndev.enclave.feature.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.chat.components.CacPrListSheetContent

@PreviewTest
@Preview(name = "CacPrSheetMixed Tonal Light", showBackground = true)
@Composable
fun CacPrSheetMixedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacPrSheetSample(state = CacPrSheetUiState(visible = true, rows = prSheetRows)) }
    }
}

@PreviewTest
@Preview(name = "CacPrSheetMixed Tonal Dark", showBackground = true)
@Composable
fun CacPrSheetMixedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacPrSheetSample(state = CacPrSheetUiState(visible = true, rows = prSheetRows)) }
    }
}

@PreviewTest
@Preview(name = "CacPrSheetMergedTab Tonal Light", showBackground = true)
@Composable
fun CacPrSheetMergedTabTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost {
            CacPrSheetSample(
                state =
                    CacPrSheetUiState(
                        visible = true,
                        selectedTab = CacPrTabUi.MERGED,
                        rows = prSheetRows,
                    ),
            )
        }
    }
}

@PreviewTest
@Preview(name = "CacPrSheetMergedTab Tonal Dark", showBackground = true)
@Composable
fun CacPrSheetMergedTabTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost {
            CacPrSheetSample(
                state =
                    CacPrSheetUiState(
                        visible = true,
                        selectedTab = CacPrTabUi.MERGED,
                        rows = prSheetRows,
                    ),
            )
        }
    }
}

@PreviewTest
@Preview(name = "CacPrSheetSingle Tonal Light", showBackground = true)
@Composable
fun CacPrSheetSingleTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacPrSheetSample(state = CacPrSheetUiState(visible = true, rows = prSheetRows.take(1))) }
    }
}

@PreviewTest
@Preview(name = "CacPrSheetSingle Tonal Dark", showBackground = true)
@Composable
fun CacPrSheetSingleTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacPrSheetSample(state = CacPrSheetUiState(visible = true, rows = prSheetRows.take(1))) }
    }
}

@PreviewTest
@Preview(name = "CacPrSheetEmpty Tonal Light", showBackground = true)
@Composable
fun CacPrSheetEmptyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacPrSheetSample(state = CacPrSheetUiState(visible = true)) }
    }
}

@PreviewTest
@Preview(name = "CacPrSheetEmpty Tonal Dark", showBackground = true)
@Composable
fun CacPrSheetEmptyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacPrSheetSample(state = CacPrSheetUiState(visible = true)) }
    }
}

@Composable
private fun CacPrSheetSample(state: CacPrSheetUiState) {
    EnclaveStagedSheet {
        CacPrListSheetContent(prSheet = state)
    }
}

private val prSheetRows =
    listOf(
        CacPrRowUi(
            number = 586,
            title = "feat(chat): add the pull-request list sheet (ENC-1428)",
            stateKind = CacPrStateKindUi.OPEN,
            additions = 409,
            deletions = 111,
        ),
        CacPrRowUi(
            number = 584,
            title = "fix(data): construct the GitHub PR row counts correctly",
            stateKind = CacPrStateKindUi.DRAFT,
            additions = 5,
            deletions = 3,
        ),
        CacPrRowUi(
            number = 579,
            title = "feat(chat): gate the working-diff screen on session state",
            stateKind = CacPrStateKindUi.MERGED,
            additions = 124,
            deletions = 1613,
        ),
        CacPrRowUi(
            number = 571,
            title = "feat(settings): remove the CAC environment approval prompt",
            stateKind = CacPrStateKindUi.MERGED,
            additions = 2,
            deletions = 1311,
        ),
        CacPrRowUi(
            number = 569,
            title = "fix(chat): construct the GitHub PR state snapshot factory",
            stateKind = CacPrStateKindUi.CLOSED,
            additions = 723,
            deletions = 172,
        ),
    )
