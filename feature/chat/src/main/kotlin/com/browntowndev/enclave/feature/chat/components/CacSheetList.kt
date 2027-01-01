package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Shared capped scroll list for the CAC dock sheets (ENC-1428): one
 * 400dp-capped vertical-scroll column with a divider between rows.
 * Rendering only; each sheet keeps its own empty-state branch at the
 * call site and passes its row content here.
 */
@Composable
internal fun <T> CacSheetList(
    items: List<T>,
    modifier: Modifier = Modifier,
    itemContent: @Composable (T) -> Unit,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(max = 400.dp)
                .verticalScroll(rememberScrollState()),
    ) {
        items.forEachIndexed { index, item ->
            itemContent(item)
            if (index < items.lastIndex) {
                EnclaveDivider(color = EnclaveThemeAccessor.colors.borderSubtle)
            }
        }
    }
}
