package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel

/**
 * Route host for fullscreen media saving (ENC-891): the single composable
 * that binds [FullscreenMediaSaveViewModel]. It forwards save feedback to
 * [onShowSnackbar] and hands the save action to [content], so the detail
 * screens stay pure UI. Scoped to the hosting destination's back-stack
 * entry, exactly as the screens' previous in-place binding was.
 */
@Composable
fun FullscreenMediaSaveRoute(
    onShowSnackbar: (String, String?) -> Unit,
    saveViewModel: FullscreenMediaSaveViewModel = hiltViewModel(),
    content: @Composable (onSaveMedia: (StudioMediaUi) -> Unit) -> Unit,
) {
    LaunchedEffect(saveViewModel) {
        saveViewModel.saveFeedback.collect { message ->
            onShowSnackbar(message, null)
        }
    }

    content(saveViewModel::saveToGallery)
}
