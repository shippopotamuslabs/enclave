package com.browntowndev.enclave.feature.chat.githubpr

import com.browntowndev.enclave.core.ui.cac.toViewerUi
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Owns the viewer session and its derived screen state. The ViewModel
 * publishes each new session here so both flows always update together.
 */
internal class GitHubPrViewerSessionPublisher {
    val session = MutableStateFlow<GitHubPrViewerSession>(GitHubPrViewerSession.Loading())
    val screenState = MutableStateFlow<GitHubPrViewerScreenState>(GitHubPrViewerScreenState.Loading)

    fun publish(next: GitHubPrViewerSession) {
        session.value = next
        screenState.value = next.toScreenState()
    }
}

private fun GitHubPrViewerSession.toScreenState(): GitHubPrViewerScreenState =
    when (this) {
        is GitHubPrViewerSession.Loading -> GitHubPrViewerScreenState.Loading
        is GitHubPrViewerSession.Empty -> GitHubPrViewerScreenState.Empty
        is GitHubPrViewerSession.Loaded ->
            GitHubPrViewerScreenState.Ready(detail.toViewerUi(expandedPaths, position))
        is GitHubPrViewerSession.Failed -> GitHubPrViewerScreenState.Failed(reason)
    }
