package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveButtonShadowOffset
import com.browntowndev.enclave.core.ui.component.enclave.enclaveShadowColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.feature.chat.components.ShareBottomSheetContent
import com.browntowndev.enclave.feature.chat.components.messagelist.MessageListEmptyState
import com.browntowndev.enclave.feature.chat.stats.ChatStatsSheetContent
import com.browntowndev.enclave.feature.chat.stats.ChatStatsSheetUiState
import com.browntowndev.enclave.feature.chat.stats.ModelBreakdownRowUi
import com.browntowndev.enclave.feature.chat.stats.ProviderBreakdownRowUi
import com.browntowndev.enclave.feature.chat.stats.ResponseMetricRowUi
import com.browntowndev.enclave.feature.chat.stats.ResponseStatsSheetContent
import com.browntowndev.enclave.feature.chat.stats.ResponseStatsSheetUiState
import com.browntowndev.enclave.feature.chat.stats.SummaryMetricRowUi

/**
 * Both-family goldens for the ENC-444 chat sheet/menu/empty-state spec pass.
 *
 * Sheet samples are staged, not live `EnclaveModalBottomSheet`s: the preview
 * harness captures a live sheet before its enter animation settles (ENC-443
 * verified: live-sheet goldens recorded blank in all four combos). Staging
 * mirrors ENC-443 exactly — `sheetShape` + `surfaceRaised` container, spec
 * drag handle, bridge-fed `BottomSheetDefaults.ScrimColor` over the backdrop,
 * and the sheet's own header/content composables inside — so the goldens pin
 * the spec chrome the live sheets render. The menu sample is staged the
 * same way (see its KDoc body comment); the empty state is live.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StagedSheet(content: @Composable () -> Unit) {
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
            shape = spec.shapes.sheetShape,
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

@Composable
private fun ShareSheetSample() {
    StagedSheet {
        ShareBottomSheetContent(
            shareState = ShareState.ShowingSheet,
            onShareTurn = {},
            onShareFullChat = {},
        )
    }
}

private val ChatStatsSampleState =
    ChatStatsSheetUiState(
        isVisible = true,
        title = "Chat statistics",
        summaryRows =
            listOf(
                SummaryMetricRowUi(label = "Messages", value = "12"),
                SummaryMetricRowUi(label = "Output tokens", value = "3,402"),
            ),
        providerBreakdownRows =
            listOf(
                ProviderBreakdownRowUi(
                    label = "On-device",
                    costLabel = "$0.00",
                    turnCount = 8,
                    requestCount = 8,
                ),
            ),
        modelBreakdownRows =
            listOf(
                ModelBreakdownRowUi(
                    label = "Gemma 4 E4B",
                    costLabel = "—",
                    outputTokens = 2140,
                ),
            ),
    )

@Composable
private fun ChatStatsSheetSample() {
    StagedSheet {
        EnclaveSheetHeader(title = ChatStatsSampleState.title, onDismiss = {})
        ChatStatsSheetContent(state = ChatStatsSampleState)
    }
}

private val ResponseStatsSampleState =
    ResponseStatsSheetUiState(
        isVisible = true,
        title = "Response statistics",
        providerLabel = "On-device",
        modelLabel = "Gemma 4 E4B",
        metricRows =
            listOf(
                ResponseMetricRowUi(label = "Latency", value = "1.2s"),
                ResponseMetricRowUi(label = "Output tokens", value = "214"),
                ResponseMetricRowUi(label = "Input tokens", value = "1,102"),
            ),
    )

@Composable
private fun ResponseStatsSheetSample() {
    StagedSheet {
        EnclaveSheetHeader(
            title = ResponseStatsSampleState.title,
            subtitle = "On-device · Gemma 4 E4B",
            onDismiss = {},
        )
        ResponseStatsSheetContent(state = ResponseStatsSampleState)
    }
}

@Composable
private fun OverflowMenuSample() {
    // Staged, not a live popup: a live expanded DropdownMenu records as a
    // blank, mispositioned popup in the preview harness (verified — the
    // first recording showed an empty white box). The staging replicates
    // the production menu exactly: same enclaveSurface chrome (panel shape,
    // surfaceRaised, border, hard/soft shadow per family) and the same
    // DropdownMenuItem rows with spec text/icon colors.
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .padding(16.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .width(260.dp)
                    .enclaveSurface(
                        backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                        borderColor = enclaveBorderColor(),
                        withShadow = true,
                        shadowColor = enclaveShadowColor(),
                        shadowOffset = enclaveButtonShadowOffset(),
                        shape = EnclaveThemeAccessor.shapes.panel,
                    ).padding(vertical = 8.dp),
        ) {
            DropdownMenuItem(
                text = {
                    Text(
                        text = "Stats",
                        style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                        color = EnclaveThemeAccessor.colors.textPrimary,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.BarChart,
                        contentDescription = null,
                        tint = EnclaveThemeAccessor.colors.textMuted,
                    )
                },
                onClick = {},
            )
            DropdownMenuItem(
                text = {
                    Text(
                        text = "Report",
                        style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                        color = EnclaveThemeAccessor.colors.textPrimary,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = EnclaveThemeAccessor.colors.textMuted,
                    )
                },
                onClick = {},
            )
        }
    }
}

@Composable
private fun EmptyStateSample() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .height(480.dp)
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        MessageListEmptyState()
    }
}

@PreviewTest
@Preview(name = "ShareSheet Tonal Light", showBackground = true)
@Composable
fun ShareSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ShareSheetSample() }
}

@PreviewTest
@Preview(name = "ShareSheet Tonal Dark", showBackground = true)
@Composable
fun ShareSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ShareSheetSample() }
}

@PreviewTest
@Preview(name = "ShareSheet Neo Light", showBackground = true)
@Composable
fun ShareSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ShareSheetSample() }
}

@PreviewTest
@Preview(name = "ShareSheet Neo Dark", showBackground = true)
@Composable
fun ShareSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ShareSheetSample() }
}

@PreviewTest
@Preview(name = "ChatStatsSheet Tonal Light", showBackground = true)
@Composable
fun ChatStatsSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ChatStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ChatStatsSheet Tonal Dark", showBackground = true)
@Composable
fun ChatStatsSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ChatStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ChatStatsSheet Neo Light", showBackground = true)
@Composable
fun ChatStatsSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ChatStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ChatStatsSheet Neo Dark", showBackground = true)
@Composable
fun ChatStatsSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ChatStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ResponseStatsSheet Tonal Light", showBackground = true)
@Composable
fun ResponseStatsSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ResponseStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ResponseStatsSheet Tonal Dark", showBackground = true)
@Composable
fun ResponseStatsSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ResponseStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ResponseStatsSheet Neo Light", showBackground = true)
@Composable
fun ResponseStatsSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ResponseStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ResponseStatsSheet Neo Dark", showBackground = true)
@Composable
fun ResponseStatsSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ResponseStatsSheetSample() }
}

@PreviewTest
@Preview(name = "OverflowMenu Tonal Light", showBackground = true)
@Composable
fun OverflowMenuTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { OverflowMenuSample() }
}

@PreviewTest
@Preview(name = "OverflowMenu Tonal Dark", showBackground = true)
@Composable
fun OverflowMenuTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { OverflowMenuSample() }
}

@PreviewTest
@Preview(name = "OverflowMenu Neo Light", showBackground = true)
@Composable
fun OverflowMenuNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { OverflowMenuSample() }
}

@PreviewTest
@Preview(name = "OverflowMenu Neo Dark", showBackground = true)
@Composable
fun OverflowMenuNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { OverflowMenuSample() }
}

@PreviewTest
@Preview(name = "EmptyState Tonal Light", showBackground = true)
@Composable
fun EmptyStateTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { EmptyStateSample() }
}

@PreviewTest
@Preview(name = "EmptyState Tonal Dark", showBackground = true)
@Composable
fun EmptyStateTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { EmptyStateSample() }
}

@PreviewTest
@Preview(name = "EmptyState Neo Light", showBackground = true)
@Composable
fun EmptyStateNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { EmptyStateSample() }
}

@PreviewTest
@Preview(name = "EmptyState Neo Dark", showBackground = true)
@Composable
fun EmptyStateNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { EmptyStateSample() }
}
