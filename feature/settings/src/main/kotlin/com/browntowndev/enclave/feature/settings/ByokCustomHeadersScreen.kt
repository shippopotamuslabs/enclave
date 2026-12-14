package com.browntowndev.enclave.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.core.ui.component.byok.ByokCustomHeadersEditor
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun ByokCustomHeadersRoute(
    onNavigateBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val editorState by viewModel.apiProviderEditorState.collectAsStateWithLifecycle()

    val handleBack: () -> Unit = {
        viewModel.onCleanupCustomHeaders()
        onNavigateBack()
    }

    val headers = editorState.presetDraft?.customHeaders ?: emptyList()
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

    // Glass-host detail route body lives in the shared core editor
    // (ByokCustomHeadersEditor); this host only adds the scaffold chrome.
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
        ByokCustomHeadersEditor(
            headers = headers,
            topPadding = chrome.top,
            onDone = onNavigateBack,
            onAddHeader = onAddHeader,
            onDeleteHeader = onDeleteHeader,
            onHeaderChange = onHeaderChange,
        )
    }
}
