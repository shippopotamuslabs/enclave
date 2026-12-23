package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.toReviewStatusUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.CacSessionUiState
import com.browntowndev.enclave.feature.chat.isTerminalPhase
import kotlinx.coroutines.launch

internal fun isChooserBlocked(
    state: CacSessionUiState,
    isPendingStop: Boolean,
): Boolean {
    val banner = state.banner
    return state.access != CacAccessUi.Live ||
        state.isStarting ||
        isPendingStop ||
        (banner != null && !banner.phase.isTerminalPhase())
}

internal fun savedEnvironmentRows(savedEnvironment: String): List<WorkbenchEnvironmentRowUi> =
    listOfNotNull(savedEnvironment.takeIf { it.isNotBlank() }?.let { WorkbenchEnvironmentRowUi(name = it) })

/** The picked repo when Continue may proceed, else null (ENC-1130). */
internal fun CacSessionChooserUiState.validPickerRepo(isLive: Boolean): String? {
    val pickerStep = step as? CacChooserStepUi.RepoPicker ?: return null
    if (project.isBlank() || pickerStep.binding == CacChooserStepUi.RepoPicker.BindState.Binding || !isLive) return null
    val picker = repoPicker as? GitHubRepoPickerUiState.Ready ?: return null
    return project.takeIf { it in picker.repositories }
}

/** Step transitions (ENC-1130): the next step is constructed in one place. */
internal fun CacSessionChooserUiState.toBrowseStep(): CacSessionChooserUiState =
    copy(step = CacChooserStepUi.Browse())

internal fun CacSessionChooserUiState.toRepoPickerStep(): CacSessionChooserUiState =
    copy(step = CacChooserStepUi.RepoPicker())

internal fun CacSessionChooserUiState.withPickerBinding(binding: CacChooserStepUi.RepoPicker.BindState): CacSessionChooserUiState {
    val pickerStep = step as? CacChooserStepUi.RepoPicker ?: return this
    return copy(step = pickerStep.copy(binding = binding))
}

/** True while the picker step is still showing [repo] captured at bind launch. */
internal fun CacSessionChooserUiState.isPickerBindingRepo(repo: String): Boolean =
    step is CacChooserStepUi.RepoPicker && project == repo

/** Environment rows with the freshly bound [row] replacing any same-name row. */
internal fun CacSessionChooserUiState.withBoundRow(row: WorkbenchEnvironmentRowUi): List<WorkbenchEnvironmentRowUi> =
    if (environments.any { it.name == row.name }) {
        environments.map { if (it.name == row.name) row else it }
    } else {
        environments + row
    }

/** Clears a stale bind state via the fresh state (ENC-1130): picker returns to Idle. */
internal fun CacSessionChooserUiState.clearedPickerBinding(): CacSessionChooserUiState =
    withPickerBinding(CacChooserStepUi.RepoPicker.BindState.Idle)

internal fun CacEnvironmentInfo.toRowUi() =
    WorkbenchEnvironmentRowUi(
        name = name,
        repoSlug = repoSlug,
        status = status.toReviewStatusUi(),
        version = version.takeIf { it > 0 },
        checkpointRef = checkpointRef,
    )
