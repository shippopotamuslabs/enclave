package com.browntowndev.enclave.feature.settings

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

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
