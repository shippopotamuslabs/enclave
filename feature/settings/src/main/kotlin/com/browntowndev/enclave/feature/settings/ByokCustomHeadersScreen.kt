package com.browntowndev.enclave.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun ByokCustomHeadersRoute(
    onNavigateBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val handleBack: () -> Unit = {
        viewModel.onCleanupCustomHeaders()
        onNavigateBack()
    }

    val headers = uiState.apiProviderEditor.presetDraft?.customHeaders ?: emptyList()
    val isDoneEnabled = headers.all { it.key.isNotBlank() && it.value.isNotBlank() }

    ByokCustomHeadersScreen(
        headers = headers,
        onNavigateBack = handleBack,
        onAddHeader = viewModel::onAddCustomHeader,
        onDeleteHeader = viewModel::onDeleteCustomHeader,
        onHeaderChange = viewModel::onCustomHeaderChange,
    )

    BackHandler(enabled = isDoneEnabled, onBack = handleBack)
}

@Composable
fun ByokCustomHeadersScreen(
    headers: List<CustomHeaderUi>,
    onNavigateBack: () -> Unit,
    onAddHeader: () -> Unit,
    onDeleteHeader: (Int) -> Unit,
    onHeaderChange: (Int, CustomHeaderUi) -> Unit,
) {
    val isDoneEnabled = headers.all { it.key.isNotBlank() && it.value.isNotBlank() }
    val spec = EnclaveThemeAccessor.spec

    // Glass-host detail route (ENC-432, ENC-431 seam): with an
    // EnclaveGlassHost above and the Tonal family, the content column is
    // the haze source and the back header glazes over the rows scrolling
    // beneath it; without a host or under Neo the header renders solid
    // in-flow (chrome.top = 0 there). The scaffold owns the horizontal
    // screen padding, replacing the old 16.dp content inset.
    EnclaveTabScaffold(
        horizontalPadding = EnclaveThemeAccessor.screenHorizontalPadding,
        overlayTopBar = true,
        topBar = {
            EnclaveBackScreenHeader(
                title = "Custom Headers",
                onBackClick = onNavigateBack,
                backEnabled = isDoneEnabled,
                trailing = {
                    EnclaveIconButton(
                        onClick = onAddHeader,
                        icon = Icons.Default.Add,
                        contentDescription = "Add Header",
                    )
                },
            )
        },
    ) { chrome ->
        if (headers.isEmpty()) {
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(top = chrome.top),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "No custom headers configured",
                    style = spec.typography.bodyMedium,
                    color = spec.colors.textMuted,
                )
                EnclavePrimaryButton(
                    text = "Add First Header",
                    onClick = onAddHeader,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        } else {
            LazyColumn(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = chrome.top + 16.dp, bottom = 16.dp),
            ) {
                itemsIndexed(headers) { index, header ->
                    HeaderRow(
                        header = header,
                        onHeaderChange = { onHeaderChange(index, it) },
                        onDelete = { onDeleteHeader(index) },
                    )
                }
            }

            EnclavePrimaryButton(
                text = "Done",
                onClick = onNavigateBack,
                enabled = isDoneEnabled,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(vertical = 16.dp),
            )
        }
    }
}

@Composable
fun HeaderRow(
    header: CustomHeaderUi,
    onHeaderChange: (CustomHeaderUi) -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EnclaveOutlinedTextField(
            value = header.key,
            onValueChange = { onHeaderChange(header.copy(key = it)) },
            label = { Text("Name") },
            modifier = Modifier.weight(1f),
            singleLine = true,
            keyboardOptions =
                androidx.compose.foundation.text
                    .KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Next),
        )
        EnclaveOutlinedTextField(
            value = header.value,
            onValueChange = { onHeaderChange(header.copy(value = it)) },
            label = { Text("Value") },
            modifier = Modifier.weight(1.5f),
            singleLine = true,
            keyboardOptions =
                androidx.compose.foundation.text
                    .KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
        )
        EnclaveIconButton(
            onClick = onDelete,
            icon = Icons.Default.Delete,
            contentDescription = "Delete header",
            iconTint = EnclaveThemeAccessor.colors.error,
        )
    }
}
