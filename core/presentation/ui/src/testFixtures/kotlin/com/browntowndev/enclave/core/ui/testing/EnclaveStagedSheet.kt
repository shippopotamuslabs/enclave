package com.browntowndev.enclave.core.ui.testing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Shared staged-sheet harness (ENC-444): the single staging implementation
 * every screenshot test uses to pin sheet chrome. A live
 * `EnclaveModalBottomSheet` records blank in the preview harness (its
 * enter animation has not settled), so tests stage the sheet here instead:
 * `sheetShape` + `surfaceRaised` container, spec drag handle centered in
 * its slot, the sheet's horizontal padding plus 24.dp bottom padding, and
 * the bridge-fed `BottomSheetDefaults.ScrimColor` over the backdrop —
 * exactly the values the live component passes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnclaveStagedSheet(
    sheetShape: androidx.compose.ui.graphics.Shape? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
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
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(BottomSheetDefaults.ScrimColor),
        )
        Surface(
            shape = sheetShape ?: spec.shapes.sheetShape,
            color = spec.colors.surfaceRaised,
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding)
                        .padding(bottom = 24.dp),
            ) {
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
                content()
            }
        }
    }
}
