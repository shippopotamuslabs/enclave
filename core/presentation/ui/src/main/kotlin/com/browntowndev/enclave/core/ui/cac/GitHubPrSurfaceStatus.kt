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

internal data class GitHubPrLoadCopy(
    val title: String,
    val loading: String,
    val empty: String,
)

@Composable
internal fun <T> GitHubPrLoadPanel(
    state: GitHubPrLoadUi<T>,
    copy: GitHubPrLoadCopy,
    modifier: Modifier = Modifier,
    ready: @Composable (T) -> Unit,
) {
    CacCardPanel(title = copy.title, modifier = modifier) {
        when (state) {
            GitHubPrLoadUi.Loading -> GitHubPrSurfaceStatus(copy.loading)
            GitHubPrLoadUi.Empty -> GitHubPrSurfaceStatus(copy.empty)
            is GitHubPrLoadUi.Failed -> GitHubPrSurfaceStatus(state.message, error = true)
            is GitHubPrLoadUi.Ready -> ready(state.value)
        }
    }
}
