package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * Swipe-to-delete row (ENC-793): an end-to-start swipe reveals the
 * error-container delete background and fires [onDelete] without
 * dismissing the row (the confirm step owns removal). Promoted from the
 * settings feature's `SwipeToDeleteBox`, whose hand-rolled copies in the
 * provider bottom sheets were identical; this is the single owner now.
 */
@Composable
fun EnclaveSwipeToDeleteRow(
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    gesturesEnabled: Boolean = true,
    deleteContentDescription: String = "Delete",
    content: @Composable () -> Unit,
) {
    val dismissState =
        rememberSwipeToDismissBoxState(
            confirmValueChange = { value ->
                if (value == SwipeToDismissBoxValue.EndToStart) {
                    onDelete()
                    false
                } else {
                    true
                }
            },
        )
    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier.clip(EnclaveThemeAccessor.shapes.panel),
        enableDismissFromStartToEnd = false,
        gesturesEnabled = gesturesEnabled,
        backgroundContent = {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.errorContainer),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = deleteContentDescription,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(end = 16.dp),
                )
            }
        },
    ) {
        content()
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSwipeToDeleteRowTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SwipeToDeleteSample()
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSwipeToDeleteRowTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SwipeToDeleteSample()
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSwipeToDeleteRowNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SwipeToDeleteSample()
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSwipeToDeleteRowNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SwipeToDeleteSample()
    }
}

@Composable
private fun SwipeToDeleteSample() {
    EnclaveSwipeToDeleteRow(onDelete = {}) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(EnclaveThemeAccessor.colors.surfaceRaised)
                    .padding(16.dp),
        ) {
            androidx.compose.material3.Text("Swipe me")
        }
    }
}
