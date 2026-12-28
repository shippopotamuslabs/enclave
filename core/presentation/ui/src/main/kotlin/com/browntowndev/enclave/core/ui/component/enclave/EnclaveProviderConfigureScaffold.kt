package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/**
 * Shared chrome for the provider configure detail routes (Byok, Tts, Media,
 * LiveVoice, LocalModel — ENC-630, replacing the per-screen copies from the
 * ENC-431/432/433/434/435/436 seam).
 *
 * Glass-host detail route: with an EnclaveGlassHost above and the Tonal
 * family, the content column is the haze source and the back header glazes
 * over the form scrolling beneath it; without a host or under Neo the header
 * renders solid in-flow (chrome.top = 0 there). The scaffold owns the
 * horizontal screen padding, replacing the old content inset.
 *
 * The Save button sits in the shared [EnclaveBottomBarChrome] (ENC-1167):
 * under a glass host it glazes over the form scrolling beneath it
 * (`overlayBottomBar`, measured `chrome.bottom` clearance); without a host
 * it renders solid in-flow and the scaffold pads the content column by the
 * bar height instead, so no double padding appears in either mode. The bar
 * owns the navigation-bar inset and the even top/bottom padding around the
 * button, so the button sits centered in its bar.
 *
 * The top and bottom clearances pad the scrollable itself (after
 * [verticalScroll]), as EnclaveTabScaffold documents for its overlay bars:
 * the form starts below the header and scrolls under both glass bars.
 * Padding outside the scrollable would clip the form instead.
 *
 * [isSaving] (ENC-1165): while a save is in flight the Save button disables
 * and shows progress; it defaults false so other configure screens are
 * unchanged.
 */
// ENC-943 (LongParameterList, 10 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveProviderConfigureScaffold(
    title: String,
    saveText: String,
    saveEnabled: Boolean,
    onNavigateBack: () -> Unit,
    onSave: () -> Unit,
    snackbarHostState: SnackbarHostState? = null,
    scrollState: ScrollState = rememberScrollState(),
    saveVisible: Boolean = true,
    saveButtonTestTag: String? = null,
    isSaving: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    EnclaveTabScaffold(
        snackbarHostState = snackbarHostState,
        horizontalPadding = EnclaveThemeAccessor.screenHorizontalPadding,
        overlayTopBar = true,
        overlayBottomBar = true,
        topBar = {
            EnclaveBackScreenHeader(
                title = title,
                onBackClick = onNavigateBack,
            )
        },
        bottomBar = {
            if (saveVisible) {
                EnclaveBottomBarChrome {
                    ProviderConfigureSaveButton(
                        saveText = saveText,
                        saveEnabled = saveEnabled,
                        isSaving = isSaving,
                        onSave = onSave,
                        saveButtonTestTag = saveButtonTestTag,
                    )
                }
            }
        },
    ) { chrome ->
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(scrollState)
                    .padding(top = chrome.top, bottom = chrome.bottom),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
        ) {
            content()
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s32))
        }
    }
}

// ENC-1165: the progress indicator sits at the button's leading edge while
// saving, so the button keeps its height and label.
@Composable
private fun ProviderConfigureSaveButton(
    saveText: String,
    saveEnabled: Boolean,
    isSaving: Boolean,
    onSave: () -> Unit,
    saveButtonTestTag: String?,
) {
    // The enclosing EnclaveBottomBarChrome owns the navigation-bar inset and
    // the horizontal/even vertical padding (ENC-1167); the button only fills
    // the bar's content width.
    Box(modifier = Modifier.fillMaxWidth()) {
        EnclavePrimaryButton(
            text = saveText,
            onClick = onSave,
            enabled = saveEnabled && !isSaving,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (saveButtonTestTag != null) {
                            Modifier.testTag(saveButtonTestTag)
                        } else {
                            Modifier
                        },
                    ),
        )
        if (isSaving) {
            EnclaveCircularProgressIndicator(
                modifier =
                    Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 16.dp)
                        .size(20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                strokeWidth = 2.dp,
            )
        }
    }
}
