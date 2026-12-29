package com.browntowndev.enclave.core.ui.component.enclave

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/** Exact label for the data-collection disclosure chip (ENC-1306). */
internal const val DATA_COLLECTION_LABEL = "Data collection"

/**
 * Small rectangular chip for the data-collection disclosure (ENC-1306).
 * Callers render it only when the merged catalog flags the model as
 * requiring data collection; unflagged models show no chip. Unlike
 * [ProvidersDownChip], this is a disclosure, not a failure, so it
 * keeps the neutral [EnclaveBadge] treatment instead of the error fill.
 */
@Composable
fun DataCollectionChip(modifier: Modifier = Modifier) {
    EnclaveBadge(
        label = DATA_COLLECTION_LABEL,
        modifier = modifier,
    )
}

@Preview(showBackground = true, name = "Data Collection Chip (Light)")
@Preview(
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    name = "Data Collection Chip (Dark)",
)
@Composable
private fun PreviewDataCollectionChip() {
    EnclaveTheme { DataCollectionChip() }
}
