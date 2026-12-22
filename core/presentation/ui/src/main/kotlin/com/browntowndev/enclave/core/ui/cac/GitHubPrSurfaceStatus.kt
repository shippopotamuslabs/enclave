package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@Composable
internal fun GitHubPrSurfaceStatus(
    message: String,
    error: Boolean = false,
) {
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
    Text(
        text = message,
        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
        color = if (error) EnclaveThemeAccessor.colors.error else EnclaveThemeAccessor.colors.textMuted,
    )
}

// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
internal fun <T> GitHubPrLoadPanel(
    state: GitHubPrLoadUi<T>,
    title: String,
    loading: String,
    empty: String,
    modifier: Modifier = Modifier,
    ready: @Composable (T) -> Unit,
) {
    CacCardPanel(title = title, modifier = modifier) {
        when (state) {
            GitHubPrLoadUi.Loading -> GitHubPrSurfaceStatus(loading)
            GitHubPrLoadUi.Empty -> GitHubPrSurfaceStatus(empty)
            is GitHubPrLoadUi.Failed -> GitHubPrSurfaceStatus(state.message, error = true)
            is GitHubPrLoadUi.Ready -> ready(state.value)
        }
    }
}
