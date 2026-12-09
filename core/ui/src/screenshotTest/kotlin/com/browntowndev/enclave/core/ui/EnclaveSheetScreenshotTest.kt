package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.dialog.AddAlbumDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetTabRow
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Both-family goldens for the ENC-443 sheet/dialog spec pass: modal sheet
 *  (drag handle, header, tab row, dimmed backdrop) and the album dialog.
 *
 *  The sheet sample is staged, not a live EnclaveModalBottomSheet: the
 *  preview harness captures the sheet before its enter animation settles
 *  (verified: live-sheet goldens recorded blank in all four combos). The
 *  staging uses the exact values the component passes — `sheetShape` +
 *  `surfaceRaised` container, the spec drag handle, and the bridge-fed
 *  `BottomSheetDefaults.ScrimColor` over the backdrop — so the goldens pin
 *  the spec chrome. The dialog sample below is the live [AddAlbumDialog].
 */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetSample() {
    val spec = EnclaveThemeAccessor.spec
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(spec.colors.surfaceBase),
    ) {
        Text(
            text = "Backdrop behind the sheet",
            style = spec.typography.bodyMedium,
            color = spec.colors.textPrimary,
            modifier = Modifier.padding(16.dp),
        )
        // Dimmed backdrop region: the bridge-fed scrim the sheet passes.
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(BottomSheetDefaults.ScrimColor),
        )
        Surface(
            shape = spec.shapes.sheetShape,
            color = spec.colors.surfaceRaised,
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding),
            ) {
                // ModalBottomSheet centers the drag-handle slot; mirror that here.
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    BottomSheetDefaults.DragHandle(
                        width = 32.dp,
                        height = 4.dp,
                        shape = spec.shapes.sheetHandleShape,
                        color = spec.colors.textMuted,
                    )
                }
                EnclaveSheetHeader(
                    title = "Sample Sheet",
                    subtitle = "Sheet chrome from the spec",
                    onDismiss = {},
                )
                EnclaveSheetTabRow(
                    selectedTabIndex = 0,
                    tabs = listOf("First", "Second"),
                    onTabSelected = {},
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Modal sheet sample content on the raised surface.",
                    style = spec.typography.bodyMedium,
                    color = spec.colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun DialogSample() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        AddAlbumDialog(
            onDismiss = {},
            onConfirm = {},
        )
    }
}

@PreviewTest
@Preview(name = "Sheet Tonal Light", showBackground = true)
@Composable
fun SheetTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { SheetSample() }
}

@PreviewTest
@Preview(name = "Sheet Tonal Dark", showBackground = true)
@Composable
fun SheetTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { SheetSample() }
}

@PreviewTest
@Preview(name = "Sheet Neo Light", showBackground = true)
@Composable
fun SheetNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { SheetSample() }
}

@PreviewTest
@Preview(name = "Sheet Neo Dark", showBackground = true)
@Composable
fun SheetNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { SheetSample() }
}

@PreviewTest
@Preview(name = "AlbumDialog Tonal Light", showBackground = true)
@Composable
fun AlbumDialogTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { DialogSample() }
}

@PreviewTest
@Preview(name = "AlbumDialog Tonal Dark", showBackground = true)
@Composable
fun AlbumDialogTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { DialogSample() }
}

@PreviewTest
@Preview(name = "AlbumDialog Neo Light", showBackground = true)
@Composable
fun AlbumDialogNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { DialogSample() }
}

@PreviewTest
@Preview(name = "AlbumDialog Neo Dark", showBackground = true)
@Composable
fun AlbumDialogNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { DialogSample() }
}
