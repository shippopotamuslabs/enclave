package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.SteerEditUi


// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
internal fun steerEditBarStateOrNull(
    steerEdit: SteerEditUi?,
    position: Int,
    total: Int,
    onTextChange: (String) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
): SteerEditBarState? =
    steerEdit?.let { edit ->
        SteerEditBarState(
            edit = edit,
            position = position,
            total = total,
            onTextChange = onTextChange,
            onSave = onSave,
            onCancel = onCancel,
            onRemove = onRemove,
        )
    }

/** Editing banner above the field (ENC-1355): live queue position of the held steer. */
@Composable
internal fun SteerEditBanner(
    position: Int,
    total: Int,
) {
    val spec = EnclaveThemeAccessor.spec
    Row(
        modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Edit,
            contentDescription = null,
            tint = spec.colors.textMuted,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = "Editing queued steer · Position $position of $total",
            style = spec.typography.labelMedium,
            color = spec.colors.textMuted,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

/**
 * Edit action row (ENC-1355): removal exists only here. Raw Material
 * buttons are banned in features (Detekt), so the row uses the shared
 * Enclave text/primary buttons in their spec colors.
 */
@Composable
internal fun SteerEditActionRow(steerEditBarState: SteerEditBarState) {
    val spec = EnclaveThemeAccessor.spec
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EnclaveTextButton(
            text = "Remove from queue",
            onClick = steerEditBarState.onRemove,
            color = spec.colors.error,
        )
        Spacer(modifier = Modifier.weight(1f))
        EnclaveTextButton(
            text = "Cancel",
            onClick = steerEditBarState.onCancel,
            color = spec.colors.textPrimary,
        )
        Spacer(modifier = Modifier.width(4.dp))
        EnclavePrimaryButton(
            text = "Save",
            onClick = steerEditBarState.onSave,
            enabled = steerEditBarState.edit.draft.isNotBlank(),
            modifier = Modifier.width(96.dp),
        )
    }
}
