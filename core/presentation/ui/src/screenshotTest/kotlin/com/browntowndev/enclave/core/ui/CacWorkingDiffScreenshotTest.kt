package com.browntowndev.enclave.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.testing.CacWorkingDiffFixtures
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffActions
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffCopy
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffLoadUi
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffScreen
import com.browntowndev.enclave.core.ui.cac.toLoadUi
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFile
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFileStatus
import com.browntowndev.enclave.domain.model.cac.DiffHunk
import com.browntowndev.enclave.domain.model.cac.DiffLine
import com.browntowndev.enclave.domain.model.cac.DiffLineKind

private val workingDiffCopy =
    CacWorkingDiffCopy(
        title = "Working diff",
        loading = "Loading working diff",
        clean = "No uncommitted changes",
        truncated = "This working diff is truncated",
        baseLine = { shortSha -> "Base $shortSha" },
        shortShaSuffix = "· short SHA",
        vsWorkingTree = "vs. working tree",
        vsWorkingTreeOn = { environment -> "vs. working tree on $environment" },
        filesCount = { count -> "$count files" },
        diffList = gitHubPrFileDiffListCopy,
    )

@Composable
private fun WorkingDiffPreview(state: CacWorkingDiffLoadUi) {
    CacWorkingDiffScreen(
        state = state,
        copy = workingDiffCopy,
        actions = CacWorkingDiffActions(),
        onBackClick = {},
        environment = "cac-live-test",
    )
}

@Composable
private fun WorkingDiffThemedPreview(
    darkTheme: Boolean,
    state: CacWorkingDiffLoadUi,
) {
    ThemedSample(darkTheme = darkTheme) {
        WorkingDiffPreview(state)
    }
}

private const val RESOLVER_PATH = "core/infrastructure/data/cac/CacEndpointResolver.kt"
private const val PREVIEW_BASE_SHA = "9bbbc61000000000000000000000000000000000"

private fun previewFile(
    path: String,
    status: CacWorkingDiffFileStatus,
    additions: Int,
    deletions: Int,
    hunks: List<DiffHunk> = emptyList(),
): CacWorkingDiffFile =
    CacWorkingDiffFile(
        path = path,
        oldPath = null,
        status = status,
        additions = additions,
        deletions = deletions,
        binary = false,
        unifiedDiff = "",
        hunks = hunks,
        truncated = false,
    )

private val resolverHunks =
    listOf(
        DiffHunk(
            "@@ -42,9 +42,7 @@ class CacEndpointResolver",
            listOf(
                DiffLine(DiffLineKind.CONTEXT, "    override fun resolve(): CacEndpoint? {"),
                DiffLine(DiffLineKind.REMOVED, "    val url = prefs.daemonUrlOverride"),
                DiffLine(DiffLineKind.REMOVED, "    if (url.isNotBlank()) return parse(url)"),
                DiffLine(DiffLineKind.ADDED, "    // Gateway is the only path now (ENC-1032)"),
                DiffLine(DiffLineKind.ADDED, "    return gateway.endpoint()"),
                DiffLine(DiffLineKind.CONTEXT, "  }"),
                DiffLine(DiffLineKind.CONTEXT, "}"),
            ),
        ),
    )

private val previewFiles =
    listOf(
        previewFile(
            "core/infrastructure/build.gradle.kts",
            CacWorkingDiffFileStatus.MODIFIED,
            additions = 28,
            deletions = 0,
        ),
        previewFile(
            "feature/chat/src/test/ListCacEnvironmentsUseCaseTest.kt",
            CacWorkingDiffFileStatus.MODIFIED,
            additions = 20,
            deletions = 27,
        ),
        previewFile(
            RESOLVER_PATH,
            CacWorkingDiffFileStatus.MODIFIED,
            additions = 20,
            deletions = 72,
            hunks = resolverHunks,
        ),
        previewFile(
            "core/infrastructure/data/cac/CacConnectionTesterPortImpl.kt",
            CacWorkingDiffFileStatus.MODIFIED,
            additions = 20,
            deletions = 9,
        ),
        previewFile(
            "app/src/debug/DebugCacOverrideModule.kt",
            CacWorkingDiffFileStatus.ADDED,
            additions = 19,
            deletions = 0,
        ),
    ) +
        (6..29).map { index ->
            previewFile(
                "src/filler/File%02d.kt".format(index),
                CacWorkingDiffFileStatus.MODIFIED,
                additions = 0,
                deletions = 0,
            )
        }

private val previewDiff =
    CacWorkingDiff(
        sessionId = "session-preview",
        baseRef = PREVIEW_BASE_SHA,
        baseSha = PREVIEW_BASE_SHA,
        headSha = PREVIEW_BASE_SHA,
        truncated = false,
        fileMaxBytes = CacWorkingDiffFixtures.FILE_MAX_BYTES,
        totalMaxBytes = CacWorkingDiffFixtures.TOTAL_MAX_BYTES,
        files = previewFiles,
    )

private val collapsedState = previewDiff.toLoadUi()

private val expandedState = previewDiff.toLoadUi(expandedPaths = setOf(RESOLVER_PATH))

private val cleanState =
    CacWorkingDiffFixtures.cleanDiff.copy(baseSha = PREVIEW_BASE_SHA).toLoadUi()

private val truncatedState = previewDiff.copy(truncated = true).toLoadUi()

private val errorState = CacWorkingDiffLoadUi.Failed("Could not load the working diff")

@PreviewTest
@Preview(name = "Working Diff Collapsed Tonal Light", showBackground = true, heightDp = 900)
@Composable
fun CacWorkingDiffCollapsedTonalLightPreview() {
    WorkingDiffThemedPreview(false, collapsedState)
}

@PreviewTest
@Preview(name = "Working Diff Collapsed Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 900)
@Composable
fun CacWorkingDiffCollapsedTonalDarkPreview() {
    WorkingDiffThemedPreview(true, collapsedState)
}

@PreviewTest
@Preview(name = "Working Diff Expanded Tonal Light", showBackground = true, heightDp = 900)
@Composable
fun CacWorkingDiffExpandedTonalLightPreview() {
    WorkingDiffThemedPreview(false, expandedState)
}

@PreviewTest
@Preview(name = "Working Diff Expanded Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 900)
@Composable
fun CacWorkingDiffExpandedTonalDarkPreview() {
    WorkingDiffThemedPreview(true, expandedState)
}

@PreviewTest
@Preview(name = "Working Diff Clean Tonal Light", showBackground = true, heightDp = 400)
@Composable
fun CacWorkingDiffCleanTonalLightPreview() {
    WorkingDiffThemedPreview(false, cleanState)
}

@PreviewTest
@Preview(name = "Working Diff Clean Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 400)
@Composable
fun CacWorkingDiffCleanTonalDarkPreview() {
    WorkingDiffThemedPreview(true, cleanState)
}

@PreviewTest
@Preview(name = "Working Diff Truncated Tonal Light", showBackground = true, heightDp = 700)
@Composable
fun CacWorkingDiffTruncatedTonalLightPreview() {
    WorkingDiffThemedPreview(false, truncatedState)
}

@PreviewTest
@Preview(name = "Working Diff Truncated Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 700)
@Composable
fun CacWorkingDiffTruncatedTonalDarkPreview() {
    WorkingDiffThemedPreview(true, truncatedState)
}

@PreviewTest
@Preview(name = "Working Diff Error Tonal Light", showBackground = true, heightDp = 400)
@Composable
fun CacWorkingDiffErrorTonalLightPreview() {
    WorkingDiffThemedPreview(false, errorState)
}

@PreviewTest
@Preview(name = "Working Diff Error Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 400)
@Composable
fun CacWorkingDiffErrorTonalDarkPreview() {
    WorkingDiffThemedPreview(true, errorState)
}
