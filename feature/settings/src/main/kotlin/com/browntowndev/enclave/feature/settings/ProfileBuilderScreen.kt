package com.browntowndev.enclave.feature.settings

import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveWizardStepBar
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.settings.steps.AnalysisProgressStep
import com.browntowndev.enclave.feature.settings.steps.AnalysisProgressStepArgs
import com.browntowndev.enclave.feature.settings.steps.CostEstimateStep
import com.browntowndev.enclave.feature.settings.steps.FileImportStep
import com.browntowndev.enclave.feature.settings.steps.FileImportStepArgs
import com.browntowndev.enclave.feature.settings.steps.ModelSelectStep
import com.browntowndev.enclave.feature.settings.steps.ReviewEditStep

// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileBuilderScreen(
    uiState: ProfileBuilderUiState,
    onBack: () -> Unit,
    onModelSelected: (String) -> Unit,
    onFilesSelected: (uris: List<String>, names: List<String>) -> Unit,
    onProceedFromFiles: () -> Unit,
    onStartAnalysis: () -> Unit,
    onProfileEdited: (String) -> Unit,
    onSaveProfile: () -> Unit,
    onGoToStep: (Int) -> Unit,
) {
    val pagerState = rememberProfilePagerState(uiState.currentStep)
    ProfilePagerSyncEffect(pagerState = pagerState, currentStep = uiState.currentStep)
    val filePicker = rememberProfileFilePicker(onFilesSelected)
    val callbacks =
        ProfileBuilderCallbacks(
            onModelSelected = onModelSelected,
            onProceedFromFiles = onProceedFromFiles,
            onStartAnalysis = onStartAnalysis,
            onProfileEdited = onProfileEdited,
            onSaveProfile = onSaveProfile,
            onGoToStep = onGoToStep,
        )

    // Glass-host detail route (ENC-438, ENC-431..437 seam): with an
    // EnclaveGlassHost above and the Tonal family, the pager content is
    // the haze source and the back header glazes over it; without a host
    // or under Neo the header renders solid in-flow (chrome.top = 0
    // there). The step indicator rides the top bar's bottom slot so it
    // shares the header chrome, and the scaffold owns the horizontal
    // screen padding, replacing the old per-step inset. Steps keep
    // their vertical padding only.
    EnclaveTabScaffold(
        horizontalPadding = EnclaveThemeAccessor.screenHorizontalPadding,
        overlayTopBar = true,
        topBar = {
            ProfileBuilderTopBar(currentStep = uiState.currentStep, onBack = onBack)
        },
    ) { chrome ->
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = chrome.top)
                    .navigationBarsPadding(),
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = false,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                ProfileBuilderPagerPage(
                    page = page,
                    uiState = uiState,
                    callbacks = callbacks,
                    onPickFiles = { filePicker.launch(arrayOf("application/zip", "application/x-zip-compressed")) },
                )
            }
        }
    }
}

@Composable
private fun rememberProfilePagerState(currentStep: Int): androidx.compose.foundation.pager.PagerState =
    rememberPagerState(
        initialPage = currentStep,
        pageCount = { PROFILE_BUILDER_TOTAL_STEPS },
    )

@Composable
private fun ProfilePagerSyncEffect(
    pagerState: androidx.compose.foundation.pager.PagerState,
    currentStep: Int,
) {
    LaunchedEffect(currentStep) {
        pagerState.animateScrollToPage(currentStep)
    }
}

@Composable
private fun rememberProfileFilePicker(
    onFilesSelected: (uris: List<String>, names: List<String>) -> Unit,
): ManagedActivityResultLauncher<Array<String>, List<android.net.Uri>> =
    rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        val pairs =
            uris.map { uri ->
                val name = uri.lastPathSegment ?: uri.toString()
                uri.toString() to name
            }
        onFilesSelected(pairs.map { it.first }, pairs.map { it.second })
    }

private class ProfileBuilderCallbacks(
    val onModelSelected: (String) -> Unit,
    val onProceedFromFiles: () -> Unit,
    val onStartAnalysis: () -> Unit,
    val onProfileEdited: (String) -> Unit,
    val onSaveProfile: () -> Unit,
    val onGoToStep: (Int) -> Unit,
)

@Composable
private fun ProfileBuilderTopBar(
    currentStep: Int,
    onBack: () -> Unit,
) {
    Column {
        EnclaveBackScreenHeader(title = "Psychological Profile", onBackClick = onBack)
        EnclaveWizardStepBar(
            currentStep = currentStep,
            totalSteps = PROFILE_BUILDER_TOTAL_STEPS,
            modifier =
                Modifier.padding(
                    horizontal = EnclaveThemeAccessor.screenHorizontalPadding,
                ),
        )
    }
}

@Composable
private fun ProfileBuilderPagerPage(
    page: Int,
    uiState: ProfileBuilderUiState,
    callbacks: ProfileBuilderCallbacks,
    onPickFiles: () -> Unit,
) {
    when (page) {
        PROFILE_BUILDER_STEP_MODEL ->
            ModelSelectStep(
                models = uiState.configuredModels,
                selectedConfigId = uiState.selectedConfigId,
                onModelSelected = callbacks.onModelSelected,
                onNext = { callbacks.onGoToStep(PROFILE_BUILDER_STEP_FILES) },
            )
        PROFILE_BUILDER_STEP_FILES ->
            FileImportStep(
                fileImportStepArgs =
                    FileImportStepArgs(
                        selectedFileNames = uiState.selectedFileNames,
                        errorMessage = uiState.errorMessage,
                        onPickFiles = onPickFiles,
                        onBack = { callbacks.onGoToStep(PROFILE_BUILDER_STEP_MODEL) },
                        onNext = callbacks.onProceedFromFiles,
                        canProceed = uiState.canProceedFromStep1,
                    ),
            )
        PROFILE_BUILDER_STEP_COST ->
            CostEstimateStep(
                isLoading = uiState.isPreparingCorpus,
                estimate = uiState.costEstimate,
                onBack = { callbacks.onGoToStep(PROFILE_BUILDER_STEP_FILES) },
                onStartAnalysis = callbacks.onStartAnalysis,
            )
        PROFILE_BUILDER_STEP_PROGRESS ->
            AnalysisProgressStep(
                analysisProgressStepArgs =
                    AnalysisProgressStepArgs(
                        currentPass = uiState.currentPass,
                        currentPassName = uiState.currentPassName,
                        totalPasses = uiState.totalPasses,
                        isComplete = uiState.isAnalysisComplete,
                        errorMessage = uiState.analysisError,
                        onRetry = callbacks.onStartAnalysis,
                        onBack = { callbacks.onGoToStep(PROFILE_BUILDER_STEP_COST) },
                    ),
            )
        PROFILE_BUILDER_STEP_REVIEW ->
            ReviewEditStep(
                profileContent = uiState.profileContent,
                isSaving = uiState.isSaving,
                onContentEdited = callbacks.onProfileEdited,
                onSave = callbacks.onSaveProfile,
                onBack = { callbacks.onGoToStep(PROFILE_BUILDER_STEP_PROGRESS) },
            )
    }
}
