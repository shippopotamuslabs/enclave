package com.browntowndev.enclave.core.ui.cac

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import java.net.URI

const val GITHUB_CONNECT_FAILED_COPY = "Could not open GitHub sign-in. Try again."

/** Accepts only https URLs on github.com; the server-supplied URL never reaches the browser unchecked. */
fun isValidGitHubConnectUrl(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    val host = uri.host ?: return false
    return uri.scheme == "https" && (host == "github.com" || host.endsWith(".github.com"))
}

/**
 * Opens [url] in a Custom Tab (ENC-1338), falling back to the system
 * browser when no Custom Tab handler exists; missing-browser failures
 * route to [onFail].
 */
fun openGitHubUrl(
    context: Context,
    url: String,
    onFail: (Exception) -> Unit = {},
) {
    val uri = url.toUri()
    try {
        CustomTabsIntent.Builder().build().launchUrl(context, uri)
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (error: ActivityNotFoundException) {
            onFail(error)
        }
    }
}

/** Maps a CAC GitHub connection result into the shared picker UI state (ENC-1024). */
fun GitHubConnectionResult<GitHubConnectionState>.toRepoPickerUiState(
    failedMessage: String = "",
): GitHubRepoPickerUiState =
    when (this) {
        is GitHubConnectionResult.Failure ->
            if (diagnostic == CacConnectionDiagnostic.NOT_CONFIGURED) {
                GitHubRepoPickerUiState.Hidden
            } else {
                GitHubRepoPickerUiState.Failed(failedMessage)
            }
        is GitHubConnectionResult.Success ->
            when (val state = value) {
                is GitHubConnectionState.Disconnected -> GitHubRepoPickerUiState.Disconnected()
                is GitHubConnectionState.Connected ->
                    if (state.repositories.isEmpty()) {
                        GitHubRepoPickerUiState.Empty
                    } else {
                        GitHubRepoPickerUiState.Ready(state.repositories)
                    }
            }
    }
