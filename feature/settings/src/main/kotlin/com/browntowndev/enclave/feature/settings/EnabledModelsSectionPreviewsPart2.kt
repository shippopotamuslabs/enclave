// ENC-943 (TooManyFunctions, 11 functions): Enabled Models section previews surface; grouping rejected: extracting would scatter this cohesive preview surface across files callers must reach through.
@file:Suppress("TooManyFunctions")

package com.browntowndev.enclave.feature.settings

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@Composable
internal fun PreviewEnabledModelsPickerHost(state: EnabledModelsUiState) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            EnclaveSectionHeader(text = "Enabled Models")
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
            EnabledModelsList(
                state = state,
                onSearchQueryChange = {},
                onLabChange = {},
                onSortSelection = { _, _ -> },
                onToggleEnabledModel = { _, _ -> },
                modifier = Modifier.weight(1f),
            )
        }
        // Overlay sheet content: a live modal sheet records blank in the
        // preview harness, so stage the picker body over the full page.
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(EnclaveThemeAccessor.colors.surfaceRaised)
                    .padding(horizontal = 16.dp, vertical = ShippopotamusSpacing.s16),
        ) {
            EnabledProviderPickerContent(
                labs = state.labs,
                selectedLab = state.selectedLab,
                onSelect = {},
                onDismiss = {},
            )
        }
    }
}

@Composable
internal fun PreviewEnabledModelsSortHost(state: EnabledModelsUiState) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            EnclaveSectionHeader(text = "Enabled Models")
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
            EnabledModelsList(
                state = state,
                onSearchQueryChange = {},
                onLabChange = {},
                onSortSelection = { _, _ -> },
                onToggleEnabledModel = { _, _ -> },
                modifier = Modifier.weight(1f),
            )
        }
        // Overlay sheet content: a live modal sheet records blank in the
        // preview harness, so stage the sort body over the full page.
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(EnclaveThemeAccessor.colors.surfaceRaised)
                    .padding(horizontal = 16.dp, vertical = ShippopotamusSpacing.s16),
        ) {
            EnabledModelsSortContent(
                sort = state.sort,
                direction = state.sortDirection,
                onSelect = { _, _ -> },
                onDismiss = {},
            )
        }
    }
}

@Preview(showBackground = true, name = "Enabled Models - Sort Open (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Sort Open (Dark)")
@Composable
private fun PreviewEnabledModelsSortOpen() {
    EnclaveTheme { PreviewEnabledModelsSortHost(previewSortNameDescendingState) }
}

@Preview(showBackground = true, name = "Enabled Models - Provider Picker Open (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Provider Picker Open (Dark)")
@Composable
private fun PreviewEnabledModelsPickerOpen() {
    EnclaveTheme { PreviewEnabledModelsPickerHost(previewPickerModelsState) }
}

@Preview(showBackground = true, name = "Enabled Models - Available Only (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Available Only (Dark)")
@Composable
private fun PreviewEnabledModelsAvailableOnly() {
    EnclaveTheme { PreviewEnabledModelsHost(previewAvailableOnlyModelsState) }
}

@Preview(showBackground = true, name = "Enabled Models - Sort Name Ascending (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Sort Name Ascending (Dark)")
@Composable
private fun PreviewEnabledModelsSortNameAscending() {
    EnclaveTheme { PreviewEnabledModelsHost(previewSortNameAscendingState) }
}

@Preview(showBackground = true, name = "Enabled Models - Sort Name Descending (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Sort Name Descending (Dark)")
@Composable
private fun PreviewEnabledModelsSortNameDescending() {
    EnclaveTheme { PreviewEnabledModelsHost(previewSortNameDescendingState) }
}

@Preview(showBackground = true, name = "Enabled Models - Sort Price Descending (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Sort Price Descending (Dark)")
@Composable
private fun PreviewEnabledModelsSortPriceDescending() {
    EnclaveTheme { PreviewEnabledModelsHost(previewSortPriceDescendingState) }
}

@Preview(showBackground = true, name = "Enabled Models - Sort Context Ascending (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Sort Context Ascending (Dark)")
@Composable
private fun PreviewEnabledModelsSortContextAscending() {
    EnclaveTheme { PreviewEnabledModelsHost(previewSortContextAscendingState) }
}

@Preview(showBackground = true, name = "Enabled Models - Sort Price Ascending (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Sort Price Ascending (Dark)")
@Composable
private fun PreviewEnabledModelsSortPriceAscending() {
    EnclaveTheme { PreviewEnabledModelsHost(previewSortPriceAscendingState) }
}

@Preview(showBackground = true, name = "Enabled Models - Sort Context Descending (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Sort Context Descending (Dark)")
@Composable
private fun PreviewEnabledModelsSortContextDescending() {
    EnclaveTheme { PreviewEnabledModelsHost(previewSortContextDescendingState) }
}

