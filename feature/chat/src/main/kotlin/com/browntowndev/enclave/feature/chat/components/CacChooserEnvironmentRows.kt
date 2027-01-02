package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserCheck
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserChevron
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserDividedItems
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserGroup
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserIconSlot
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserInfoRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.R
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.workbench.environmentVersionCheckpointSegments
import com.browntowndev.enclave.feature.chat.workbench.workbenchStatusText

internal fun suppressesEmptyFailureGroup(
    chooser: CacSessionChooserUiState,
    browseQuery: String,
): Boolean =
    chooser.envLoadFailed &&
        chooser.environments.isEmpty() &&
        browseQuery.isBlank() &&
        !chooser.isLoadingEnvironments

@Composable
internal fun ChooserSectionHeader(text: String) {
    Text(
        text = text,
        style = EnclaveThemeAccessor.spec.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = EnclaveThemeAccessor.colors.textPrimary,
    )
}

/** Shared weighted label + Retry row for chooser load failures (ENC-1494). */
@Composable
internal fun LabelRetryRow(
    label: String,
    onRetry: () -> Unit,
    textStyle: TextStyle,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = textStyle,
            color = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.weight(1f),
        )
        EnclaveTextButton(
            text = stringResource(R.string.cac_chooser_retry),
            onClick = onRetry,
        )
    }
}

@Composable
internal fun ChooserExistingLoadFailureRow(
    envLoadFailed: Boolean,
    hasEnvironments: Boolean,
    onRetryEnvironmentsLoad: () -> Unit,
) {
    // On load failure the coordinator has already seeded any saved-default
    // row into environments; render filteredEnvironments directly and put
    // the failure by the section label.
    if (!envLoadFailed) return
    LabelRetryRow(
        label =
            stringResource(
                if (hasEnvironments) {
                    R.string.cac_chooser_env_load_failed
                } else {
                    R.string.cac_chooser_env_load_failed_short
                },
            ),
        onRetry = onRetryEnvironmentsLoad,
        textStyle = EnclaveThemeAccessor.spec.typography.bodySmall,
    )
}

@Composable
internal fun ChooserEnvironmentsGroup(
    chooser: CacSessionChooserUiState,
    filteredEnvironments: List<WorkbenchEnvironmentRowUi>,
    browseQuery: String,
    resources: android.content.res.Resources,
    onEnvironmentSelected: (String) -> Unit,
) {
    // Failed with no saved default: the banner above is the single failure
    // message, so no empty group repeats it below.
    if (suppressesEmptyFailureGroup(chooser, browseQuery)) return
    EnclaveChooserGroup {
        when {
            chooser.isLoadingEnvironments -> {
                EnclaveChooserInfoRow(
                    text = stringResource(R.string.cac_chooser_loading),
                    leading = {
                        EnclaveChooserIconSlot {
                            EnclaveCircularProgressIndicator(modifier = Modifier.size(16.dp))
                        }
                    },
                )
            }
            filteredEnvironments.isEmpty() -> {
                EnclaveChooserInfoRow(
                    text =
                        stringResource(
                            if (browseQuery.isNotBlank()) {
                                R.string.cac_chooser_no_search_results
                            } else {
                                R.string.cac_chooser_no_environments
                            },
                        ),
                )
            }
            else -> {
                EnclaveChooserDividedItems(filteredEnvironments) { environment ->
                    ChooserEnvironmentRow(
                        environment = environment,
                        selected = environment.name == chooser.selectedEnvironment,
                        isJustAdded = environment.name == chooser.justAddedEnvironment,
                        statusText = resources.workbenchStatusText(environment.status),
                        onClick = { onEnvironmentSelected(environment.name) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun ChooserEnvironmentRow(
    environment: WorkbenchEnvironmentRowUi,
    selected: Boolean,
    statusText: String,
    onClick: () -> Unit,
    isJustAdded: Boolean = false,
) {
    val resources = androidx.compose.ui.platform.LocalResources.current
    val details =
        buildList {
            if (environment.repoSlug.isNotBlank()) add(environment.repoSlug)
            addAll(resources.environmentVersionCheckpointSegments(environment.version, environment.checkpointRef))
        }
    EnclaveChooserRow(
        title = environment.name,
        subtitle = details.joinToString(" · ").ifBlank { null },
        modifier = Modifier.heightIn(min = 56.dp),
        leading = {
            EnclaveChooserIconSlot {
                Icon(
                    imageVector = Icons.Filled.Terminal,
                    contentDescription = null,
                    tint = EnclaveThemeAccessor.colors.textPrimary,
                    modifier = Modifier.size(24.dp),
                )
            }
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (environment.status != CacEnvironmentReviewStatusUi.Unknown) {
                    Text(
                        text = statusText,
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                if (selected) EnclaveChooserCheck() else EnclaveChooserChevron()
            }
        },
        titleTrailing = {
            if (isJustAdded) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.cac_chooser_just_added),
                    style = EnclaveThemeAccessor.spec.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
            }
        },
        onClick = onClick,
    )
}
