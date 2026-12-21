package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.cac.GITHUB_INSTALLATIONS_URL
import com.browntowndev.enclave.core.ui.cac.openGitHubUrl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconTile
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

internal const val GITHUB_CONNECTOR_ID = "github"

/** One data-driven connector row (ENC-1086): rendered generically by [ConnectorsScreen]. */
internal data class ConnectorEntry(
    val id: String,
    val icon: ImageVector,
    val name: String,
    val description: String,
    val isConnected: Boolean,
    val actionLabel: String,
)

internal data class ConnectorSectionUi(val title: String, val entries: List<ConnectorEntry>)

/**
 * Groups entries into Connected then Available, applying [query] first
 * (case-insensitive match on name or description). Empty sections are
 * omitted, so a query matching nothing yields no sections at all.
 */
internal fun connectorSections(entries: List<ConnectorEntry>, query: String): List<ConnectorSectionUi> {
    val needle = query.trim()
    val filtered =
        if (needle.isEmpty()) {
            entries
        } else {
            entries.filter {
                it.name.contains(needle, ignoreCase = true) || it.description.contains(needle, ignoreCase = true)
            }
        }
    val connected = filtered.filter { it.isConnected }
    val available = filtered.filter { !it.isConnected }
    return listOfNotNull(
        connected.takeIf { it.isNotEmpty() }?.let { ConnectorSectionUi("Connected", it) },
        available.takeIf { it.isNotEmpty() }?.let { ConnectorSectionUi("Available", it) },
    )
}

/**
 * Maps the live GitHub section state to its connector entry (ENC-1086).
 * Loading and Hidden yield no entry, following the existing section's
 * semantics: loading showed only its loading copy (never a Connect
 * action), and Hidden (signed-out or not-configured) showed nothing —
 * so neither can flash the wrong section.
 */
internal fun gitHubConnectorEntry(state: GitHubSectionUiState): ConnectorEntry? =
    when (state) {
        GitHubSectionUiState.Hidden, GitHubSectionUiState.Loading -> null
        is GitHubSectionUiState.Failed ->
            ConnectorEntry(GITHUB_CONNECTOR_ID, Icons.Default.Code, "GitHub", state.message, false, "Connect")
        is GitHubSectionUiState.Disconnected ->
            ConnectorEntry(
                GITHUB_CONNECTOR_ID, Icons.Default.Code, "GitHub",
                state.message ?: "Connect your GitHub account.", false, "Connect",
            )
        is GitHubSectionUiState.Connected ->
            ConnectorEntry(GITHUB_CONNECTOR_ID, Icons.Default.Code, "GitHub", "Connected as ${state.accountLogin}", true, "View")
    }

@Composable
internal fun ConnectorsRoute(
    onNavigateBack: () -> Unit,
    onNavigateToGitHub: () -> Unit,
    gitHubViewModel: GitHubConnectionViewModel = hiltViewModel(),
) {
    val gitHubState by gitHubViewModel.uiState.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    // Load only until the VM settles (its initial state); re-entry keeps the known
    // row instead of flashing Loading. The VM self-gates on auth (signed-out -> Hidden).
    LaunchedEffect(Unit) {
        if (gitHubViewModel.uiState.value == GitHubSectionUiState.Loading) gitHubViewModel.refresh()
    }
    ConnectorsScreen(
        entries = listOfNotNull(gitHubConnectorEntry(gitHubState)),
        isLoading = gitHubState == GitHubSectionUiState.Loading,
        query = query,
        onQueryChange = { query = it },
        onEntryClick = { entry -> if (entry.id == GITHUB_CONNECTOR_ID) onNavigateToGitHub() },
        onNavigateBack = onNavigateBack,
    )
}

/** GitHub detail page (ENC-1086): hosts the unchanged ENC-1024 section composable. */
@Composable
internal fun GitHubConnectorRoute(
    onNavigateBack: () -> Unit,
    gitHubViewModel: GitHubConnectionViewModel = hiltViewModel(),
) {
    val gitHubState by gitHubViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Fresh destination-scoped VM starts in Loading: load on entry, then reload on
    // resume (browser connect-flow return). The resume dispatched when the observer
    // attaches to an already-resumed lifecycle is skipped via resumedAtAttach.
    LaunchedEffect(Unit) { gitHubViewModel.refresh() }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, gitHubViewModel) {
        var resumedAtAttach = lifecycleOwner.lifecycle.currentState == Lifecycle.State.RESUMED
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (resumedAtAttach) resumedAtAttach = false else gitHubViewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    EnclaveTabScaffold(
        horizontalPadding = EnclaveThemeAccessor.screenHorizontalPadding,
        overlayTopBar = true,
        topBar = { EnclaveBackScreenHeader(title = "GitHub", onBackClick = onNavigateBack) },
    ) { chrome ->
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = chrome.top, bottom = 16.dp),
        ) {
            GitHubConnectionSection(
                state = gitHubState,
                actions =
                    GitHubSectionActions(
                        onConnect = {
                            gitHubViewModel.onConnectClick { url ->
                                openGitHubUrl(context, url, gitHubViewModel::onBrowserOpenFailed)
                            }
                        },
                        onDisconnect = gitHubViewModel::onDisconnectClick,
                        onRetry = gitHubViewModel::refresh,
                        onOpenInstallations = { openGitHubUrl(context, GITHUB_INSTALLATIONS_URL) },
                    ),
            )
        }
    }
}

@Composable
internal fun ConnectorsScreen(
    entries: List<ConnectorEntry>,
    isLoading: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onEntryClick: (ConnectorEntry) -> Unit,
    onNavigateBack: () -> Unit,
) {
    val sections = connectorSections(entries, query)
    EnclaveTabScaffold(
        horizontalPadding = EnclaveThemeAccessor.screenHorizontalPadding,
        overlayTopBar = true,
        topBar = { EnclaveBackScreenHeader(title = "Connectors", onBackClick = onNavigateBack) },
    ) { chrome ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(top = chrome.top, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
        ) {
            item {
                EnclaveSearchField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = "Search connectors",
                    modifier = Modifier.testTag("connectors_search"),
                )
            }
            if (isLoading) {
                item { Text(text = "Loading your GitHub connection...") }
            } else if (sections.isEmpty()) {
                item {
                    Text(
                        text = if (query.isBlank()) "No connectors available." else "No connectors match your search.",
                    )
                }
            }
            sections.forEach { section ->
                item(key = "header_${section.title}") {
                    EnclaveSectionHeader(text = section.title)
                }
                items(section.entries, key = { it.id }) { entry ->
                    ConnectorRow(entry = entry, onClick = { onEntryClick(entry) })
                }
            }
        }
    }
}

@Composable
private fun ConnectorRow(entry: ConnectorEntry, onClick: () -> Unit) {
    EnclavePanel {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClick)
                    .testTag("connector_${entry.id}")
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            EnclaveIconTile(icon = entry.icon, contentDescription = null)
            Column(modifier = Modifier.weight(1f)) {
                Text(entry.name, style = EnclaveThemeAccessor.spec.typography.bodyLarge, fontWeight = FontWeight.Bold,
                    color = EnclaveThemeAccessor.colors.textPrimary)
                Text(entry.description, style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted, maxLines = 2)
            }
            EnclaveTextButton(text = entry.actionLabel, onClick = onClick)
        }
    }
}
