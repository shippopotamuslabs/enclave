package com.browntowndev.enclave.feature.chat.githubpr

import com.browntowndev.enclave.core.ui.cac.toViewerUi
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Session publication for [GitHubPrViewerViewModel], split out so the
 * ViewModel stays under the TooManyFunctions threshold (ENC-943). The
 * flows are passed in so the ViewModel's backing flows stay private.
 */
internal fun publishSession(
    session: MutableStateFlow<GitHubPrViewerSession>,
    screenState: MutableStateFlow<GitHubPrViewerScreenState>,
    next: GitHubPrViewerSession,
) {
    session.value = next
    screenState.value = next.toScreenState()
}

private fun GitHubPrViewerSession.toScreenState(): GitHubPrViewerScreenState =
    when (this) {
        is GitHubPrViewerSession.Loading -> GitHubPrViewerScreenState.Loading
        is GitHubPrViewerSession.Empty -> GitHubPrViewerScreenState.Empty
        is GitHubPrViewerSession.Loaded ->
            GitHubPrViewerScreenState.Ready(detail.toViewerUi(expandedPaths))
        is GitHubPrViewerSession.Failed -> GitHubPrViewerScreenState.Failed(reason)
    }
