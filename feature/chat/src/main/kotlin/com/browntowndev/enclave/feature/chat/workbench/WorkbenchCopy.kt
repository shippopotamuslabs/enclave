package com.browntowndev.enclave.feature.chat.workbench

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentFormErrorUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupFormCopy
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerCopy
import com.browntowndev.enclave.feature.chat.R

@Composable
internal fun WorkbenchFormCopy(): CacEnvironmentSetupFormCopy {
    val resources = LocalResources.current
    return CacEnvironmentSetupFormCopy(
        title = stringResource(R.string.workbench_form_title),
        nameLabel = stringResource(R.string.workbench_form_name),
        setupScriptLabel = stringResource(R.string.workbench_form_script),
        setupScriptPlaceholder = stringResource(R.string.workbench_form_script_placeholder),
        computeLabel = stringResource(R.string.workbench_form_compute),
        computeOptionLabel = { option -> resources.workbenchComputeLabel(option) },
        customVcpuLabel = stringResource(R.string.workbench_form_vcpu),
        customRamLabel = stringResource(R.string.workbench_form_ram),
        saveAction = stringResource(R.string.workbench_form_save),
        errorText = { error ->
            resources.getString(
                when (error) {
                    CacEnvironmentFormErrorUi.BlankName -> R.string.workbench_error_blank_name
                    CacEnvironmentFormErrorUi.InvalidRepository -> R.string.workbench_error_invalid_repo
                    CacEnvironmentFormErrorUi.BlankSetupScript -> R.string.workbench_error_blank_script
                    CacEnvironmentFormErrorUi.InvalidCustomCompute -> R.string.workbench_error_invalid_custom
                },
            )
        },
    )
}

@Composable
internal fun WorkbenchRepoPickerCopy(): GitHubRepoPickerCopy =
    GitHubRepoPickerCopy(
        loading = stringResource(R.string.workbench_repo_loading),
        failed = stringResource(R.string.workbench_repo_failed),
        connectPrompt = stringResource(R.string.workbench_repo_connect),
        connectAction = stringResource(R.string.workbench_repo_connect_action),
        empty = stringResource(R.string.workbench_repo_empty),
        manageApp = stringResource(R.string.workbench_repo_manage),
        retry = stringResource(R.string.workbench_repo_retry),
        choosePrompt = stringResource(R.string.workbench_repo_choose),
        showLoadingSpinner = true,
    )
