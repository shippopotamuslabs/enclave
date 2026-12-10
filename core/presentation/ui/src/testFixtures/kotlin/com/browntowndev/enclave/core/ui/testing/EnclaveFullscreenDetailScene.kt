package com.browntowndev.enclave.core.ui.testing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.browntowndev.enclave.core.ui.component.FullscreenMediaAction
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionPlacement
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionsOverlay
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionsSheetContent
import com.browntowndev.enclave.core.ui.component.FullscreenMediaDetailScaffold
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost

/**
 * Shared fullscreen-detail screenshot scene (ENC-429): colored media bands
 * under the production [FullscreenMediaDetailScaffold] plus actions overlay,
 * hosted (`EnclaveGlassHost`, bar glazed over the bands) when [useHost] is
 * set, unhosted solid-bar otherwise. Callers pass only their prompt and
 * production actions list, so band colors and scene structure live in this
 * one harness instead of drifting across per-module copies.
 */
@Composable
fun EnclaveFullscreenDetailScene(
    prompt: String,
    actions: List<FullscreenMediaAction>,
    useHost: Boolean,
) {
    val scene: @Composable () -> Unit = {
        FullscreenMediaDetailScaffold(onClose = {}, hasContent = true) {
            Box(modifier = Modifier.fillMaxSize()) {
                EnclaveFullscreenMediaBands()
                FullscreenMediaActionsOverlay(
                    prompt = prompt,
                    actions = actions,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
    if (useHost) {
        EnclaveGlassHost(content = scene)
    } else {
        scene()
    }
}

@Composable
fun EnclaveFullscreenMediaBands() {
    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color(0xFFE5484D)),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color(0xFF3E63DD)),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color(0xFF30A46C)),
        )
    }
}

/**
 * Staged actions-sheet scene for the shared sheet harness: stages the
 * sheet-only subset of [actions] through [EnclaveStagedSheet] (a live modal
 * sheet records blank in the preview harness; ENC-444 precedent).
 */
@Composable
fun EnclaveFullscreenActionsSheetScene(actions: List<FullscreenMediaAction>) {
    EnclaveStagedSheet {
        FullscreenMediaActionsSheetContent(
            actions =
                actions.filter {
                    it.placement == FullscreenMediaActionPlacement.SheetOnly
                },
            onDismiss = {},
            onAction = {},
        )
    }
}
