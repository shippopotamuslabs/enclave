package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.core.ui.cac.GitHubPrCheckConclusionUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrCheckRunUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrCheckStatusUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrChecksCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrChecksOverallUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrChecksSummary
import com.browntowndev.enclave.core.ui.cac.GitHubPrHeader
import com.browntowndev.enclave.core.ui.cac.GitHubPrHeaderCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrLifecycleUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrLoadUi
import com.browntowndev.enclave.core.ui.cac.toHeaderUi
import com.browntowndev.enclave.core.ui.cac.toUi
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState

internal val headerCopy =
    GitHubPrHeaderCopy(
        title = "Pull request",
        loading = "Loading pull request",
        empty = "No pull request for this session",
        authorLine = { login -> "Opened by $login" },
        identityLine = { slug, number -> "$slug #$number" },
        branchLine = { head, base -> "$head into $base" },
        stateLabel = { state ->
            when (state) {
                GitHubPrLifecycleUi.Open -> "Open"
                GitHubPrLifecycleUi.Closed -> "Closed"
                GitHubPrLifecycleUi.Merged -> "Merged"
            }
        },
    )

internal val checksCopy =
    GitHubPrChecksCopy(
        title = "Checks",
        loading = "Loading checks",
        empty = "No checks reported",
        overallLabel = { overall ->
            when (overall) {
                GitHubPrChecksOverallUi.None -> "No checks"
                GitHubPrChecksOverallUi.Pending -> "Checks pending"
                GitHubPrChecksOverallUi.Passing -> "Checks passing"
                GitHubPrChecksOverallUi.Failing -> "Checks failing"
            }
        },
        runLabel = { run -> "${run.name}: ${runStatus(run)}" },
    )

internal fun runStatus(run: GitHubPrCheckRunUi): String =
    when (run.status) {
        GitHubPrCheckStatusUi.Queued -> "Queued"
        GitHubPrCheckStatusUi.InProgress -> "In progress"
        GitHubPrCheckStatusUi.Completed ->
            when (run.conclusion) {
                GitHubPrCheckConclusionUi.Success -> "Passed"
                GitHubPrCheckConclusionUi.Failure -> "Failed"
                GitHubPrCheckConclusionUi.Neutral -> "Neutral"
                GitHubPrCheckConclusionUi.Cancelled -> "Cancelled"
                GitHubPrCheckConclusionUi.Skipped -> "Skipped"
                GitHubPrCheckConclusionUi.TimedOut -> "Timed out"
                GitHubPrCheckConclusionUi.ActionRequired -> "Action required"
                GitHubPrCheckConclusionUi.StartupFailure -> "Startup failed"
                GitHubPrCheckConclusionUi.Stale -> "Stale"
                null -> "Completed"
            }
    }

@Composable
private fun HeaderStates() {
    val ready = GitHubPrFixtures.mergeReadyPullRequest
    Column(
        modifier = Modifier.padding(ShippopotamusSpacing.s16),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        GitHubPrHeader(GitHubPrLoadUi.Ready(ready.toHeaderUi()), headerCopy)
        GitHubPrHeader(
            GitHubPrLoadUi.Ready(ready.copy(state = GitHubPullRequestState.MERGED).toHeaderUi()),
            headerCopy,
        )
        GitHubPrHeader(GitHubPrLoadUi.Loading, headerCopy)
        GitHubPrHeader(GitHubPrLoadUi.Empty, headerCopy)
        GitHubPrHeader(GitHubPrLoadUi.Failed("Could not load this pull request"), headerCopy)
    }
}

@Composable
private fun ChecksStates() {
    Column(
        modifier = Modifier.padding(ShippopotamusSpacing.s16),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        GitHubPrChecksSummary(
            GitHubPrLoadUi.Ready(GitHubPrFixtures.passingChecksAndReview.checks.toUi()),
            checksCopy,
        )
        GitHubPrChecksSummary(
            GitHubPrLoadUi.Ready(GitHubPrFixtures.failingChecksAndReview.checks.toUi()),
            checksCopy,
        )
        GitHubPrChecksSummary(GitHubPrLoadUi.Loading, checksCopy)
        GitHubPrChecksSummary(GitHubPrLoadUi.Empty, checksCopy)
        GitHubPrChecksSummary(GitHubPrLoadUi.Failed("Could not load checks"), checksCopy)
    }
}

@PreviewTest
@Preview(name = "PR Header Tonal Light", showBackground = true, heightDp = 900)
@Composable
fun GitHubPrHeaderTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { HeaderStates() }
}

@PreviewTest
@Preview(name = "PR Header Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 900)
@Composable
fun GitHubPrHeaderTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { HeaderStates() }
}

@PreviewTest
@Preview(name = "PR Header Neo Light", showBackground = true, heightDp = 900)
@Composable
fun GitHubPrHeaderNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { HeaderStates() }
}

@PreviewTest
@Preview(name = "PR Header Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 900)
@Composable
fun GitHubPrHeaderNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { HeaderStates() }
}

@PreviewTest
@Preview(name = "PR Checks Tonal Light", showBackground = true, heightDp = 900)
@Composable
fun GitHubPrChecksTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ChecksStates() }
}

@PreviewTest
@Preview(name = "PR Checks Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 900)
@Composable
fun GitHubPrChecksTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ChecksStates() }
}

@PreviewTest
@Preview(name = "PR Checks Neo Light", showBackground = true, heightDp = 900)
@Composable
fun GitHubPrChecksNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ChecksStates() }
}

@PreviewTest
@Preview(name = "PR Checks Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 900)
@Composable
fun GitHubPrChecksNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ChecksStates() }
}
