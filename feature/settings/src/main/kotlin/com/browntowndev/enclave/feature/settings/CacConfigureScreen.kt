package com.browntowndev.enclave.feature.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.cac.cacDiagnosticCopy
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveApiKeyField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.cac.cacDaemonHost

private const val CAC_SETUP_GUIDE_URL =
    "https://github.com/shippopotamuslabs/cloud-agent-compute#setup-totally-cold"

private const val CAC_MCP_PASSWORD_HINT =
    "Use the MCP password from your daemon configuration, stored as CAC_MCP_PASSWORD."

@Composable
internal fun CacConfigureRoute(
    onNavigateBack: () -> Unit,
    viewModel: CacConfigureViewModel = hiltViewModel(),
    gitHubViewModel: GitHubConnectionViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val gitHubState by gitHubViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(gitHubViewModel) { gitHubViewModel.refresh() }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, gitHubViewModel) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) gitHubViewModel.refresh() }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(viewModel) {
        viewModel.snackbarMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    CacConfigureScreen(
        editorState = uiState,
        onNavigateBack = onNavigateBack,
        onCacUrlChange = viewModel::onCacUrlChange,
        onCacPasswordChange = viewModel::onCacPasswordChange,
        onCacDefaultEnvironmentChange = viewModel::onCacDefaultEnvironmentChange,
        onCacProjectChange = viewModel::onCacProjectChange,
        onClearCacMcpPassword = viewModel::onClearCacMcpPassword,
        onTestCacConnection = viewModel::onTestCacConnection,
        onRemoveCacSettings = { onSuccess ->
            viewModel.onRemoveCacSettings(onSuccess = onSuccess)
        },
        onSaveCacSettings = viewModel::onSaveCacSettings,
        snackbarHostState = snackbarHostState,
        repoPickerState = gitHubState.takeUnless { it is GitHubSectionUiState.Hidden },
        repoPickerActions =
            GitHubRepoPickerActions(
                onRepositorySelected = viewModel::onCacProjectChange,
                onConnect = { gitHubViewModel.onConnectClick { url -> openGitHubUrl(context, url, gitHubViewModel::onBrowserOpenFailed) } },
                onRetry = gitHubViewModel::refresh,
                onOpenInstallations = { openGitHubUrl(context, GITHUB_INSTALLATIONS_URL) {} },
            ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CacConfigureScreen(
    editorState: CacEditorUiState,
    onNavigateBack: () -> Unit,
    onCacUrlChange: (String) -> Unit,
    onCacPasswordChange: (String) -> Unit,
    onCacDefaultEnvironmentChange: (String) -> Unit,
    onCacProjectChange: (String) -> Unit,
    onClearCacMcpPassword: () -> Unit,
    onTestCacConnection: () -> Unit,
    onRemoveCacSettings: (onSuccess: () -> Unit) -> Unit,
    onSaveCacSettings: (onSuccess: () -> Unit) -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    repoPickerState: GitHubSectionUiState? = null,
    repoPickerActions: GitHubRepoPickerActions = GitHubRepoPickerActions(),
) {
    var environmentDropdownExpanded by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    val showRemove = editorState.passwordPresent || editorState.url.isNotBlank()
    val isTesting = editorState.connectionTestStatus == CacConnectionTestStatus.TESTING
    val canTestConnection = editorState.url.isNotBlank() && editorState.hasPassword && !isTesting

    ProviderConfigureScaffold(
        title = "Remote Coding",
        saveText = "Save connection",
        saveEnabled = editorState.canSave && cacRepoPickerAllowsSave(repoPickerState, editorState.defaultProject),
        onNavigateBack = onNavigateBack,
        onSave = { onSaveCacSettings(onNavigateBack) },
        snackbarHostState = snackbarHostState,
    ) {
        EnclaveOutlinedTextField(
            value = editorState.url,
            onValueChange = onCacUrlChange,
            label = { Text("Daemon URL") },
            placeholder = { Text("Daemon address") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            enabled = !isTesting,
            modifier = Modifier.fillMaxWidth(),
        )

        EnclaveApiKeyField(
            label = "MCP password",
            value = editorState.currentPassword,
            onValueChange = onCacPasswordChange,
            keyPresent = editorState.passwordPresent,
            onClearKey = onClearCacMcpPassword,
            hintWhenEmpty = CAC_MCP_PASSWORD_HINT,
            enabled = !isTesting,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EnclaveTextButton(
                onClick = onTestCacConnection,
                enabled = canTestConnection,
            ) {
                when (editorState.connectionTestStatus) {
                    CacConnectionTestStatus.TESTING -> {
                        EnclaveCircularProgressIndicator(
                            modifier = Modifier.padding(end = 8.dp).size(16.dp),
                        )
                        Text("Testing connection\u2026")
                    }
                    CacConnectionTestStatus.SUCCESS -> {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 4.dp).size(16.dp),
                        )
                        Text("Connection successful")
                    }
                    CacConnectionTestStatus.IDLE -> Text("Test connection")
                }
            }
        }

        editorState.connectionTestDiagnostic?.let { diagnostic ->
            Text(
                text = cacDiagnosticCopy(diagnostic.toDomainDiagnostic(), cacDaemonHost(editorState.url)),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color =
                    if (diagnostic == CacConnectionDiagnosticUi.ENV_LIST_FAILED) {
                        EnclaveThemeAccessor.colors.textMuted
                    } else {
                        EnclaveThemeAccessor.colors.error
                    },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        ExposedDropdownMenuBox(
            expanded = environmentDropdownExpanded,
            onExpandedChange = { environmentDropdownExpanded = it },
            modifier = Modifier.fillMaxWidth(),
        ) {
            EnclaveOutlinedTextField(
                value = editorState.defaultEnvironment,
                onValueChange = {},
                readOnly = true,
                label = { Text("Default environment") },
                placeholder = { Text("No environment selected") },
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = environmentDropdownExpanded)
                },
                singleLine = true,
                modifier =
                    Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
            )
            ExposedDropdownMenu(
                expanded = environmentDropdownExpanded,
                onDismissRequest = { environmentDropdownExpanded = false },
                modifier = Modifier.enclaveMenuSurface(),
            ) {
                editorState.environments.forEach { environment ->
                    DropdownMenuItem(
                        text = { Text(environment) },
                        onClick = {
                            onCacDefaultEnvironmentChange(environment)
                            environmentDropdownExpanded = false
                        },
                    )
                }
            }
        }

        // ENC-1024: signed-in users pick from GitHub repositories; the free-text
        // field stays only in local-only mode (picker Hidden).
        repoPickerState?.takeUnless { it is GitHubSectionUiState.Hidden }?.let { pickerState ->
            GitHubRepoPicker(
                state = pickerState,
                selectedRepository = editorState.defaultProject,
                actions = repoPickerActions,
            )
        } ?: EnclaveOutlinedTextField(
            value = editorState.defaultProject,
            onValueChange = onCacProjectChange,
            label = { Text("Default project") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable { uriHandler.openUri(CAC_SETUP_GUIDE_URL) }
                    .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = "Open the CAC setup guide",
                tint = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.size(24.dp),
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column {
                Text(
                    text = "CAC setup guide",
                    style = EnclaveThemeAccessor.spec.typography.titleSmall,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
                Text(
                    text = "Steps to run your own daemon.",
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        }

        if (showRemove) {
            EnclaveTextButton(
                text = "Remove configuration",
                onClick = { onRemoveCacSettings(onNavigateBack) },
                color = EnclaveThemeAccessor.colors.error,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Preview(name = "CacConfigure", showBackground = true)
@Composable
fun CacConfigureScreenPreview() {
    EnclaveTheme {
        CacConfigureScreen(
            editorState =
                CacEditorUiState(
                    url = "https://daemon.example.com",
                    passwordPresent = true,
                    environments = listOf("stratum", "default"),
                    defaultEnvironment = "stratum",
                    defaultProject = "cac-live-test",
                ),
            onNavigateBack = {},
            onCacUrlChange = {},
            onCacPasswordChange = {},
            onCacDefaultEnvironmentChange = {},
            onCacProjectChange = {},
            onClearCacMcpPassword = {},
            onTestCacConnection = {},
            onRemoveCacSettings = {},
            onSaveCacSettings = {},
        )
    }
}

private fun openGitHubUrl(context: Context, url: String, onFail: (Exception) -> Unit) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (error: ActivityNotFoundException) {
        onFail(error)
    }
}
