package com.browntowndev.enclave.core.ui.component.markdown

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.TextStyle
import com.browntowndev.enclave.core.ui.theme.EnclaveMarkdownTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeSpec
import com.browntowndev.enclave.core.ui.theme.LocalEnclaveTheme
import com.browntowndev.enclave.core.ui.theme.markdownTheme
import com.browntowndev.enclave.domain.model.chat.SNAPSHOT_COALESCE_WINDOW_MS
import com.mikepenz.markdown.compose.Markdown
import com.mikepenz.markdown.model.rememberStreamingMarkdownState
import kotlinx.coroutines.delay

/**
 * A composable that renders streaming markdown text with mikepenz
 * multiplatform-markdown-renderer.
 *
 * One slot keeps one rendering path for its whole lifetime: the
 * append-only streaming state. Flipping [isStreaming] never swaps the
 * subtree. New text is fed by appending only the delta when the new
 * markdown extends the already-fed text; any other change reseeds the
 * state. Previews and inspection mode render synchronously through the
 * immediate content path instead.
 *
 * When [enableScroll] is true, the rendered column scrolls internally;
 * callers inside another scrollable pass false.
 *
 * @param markdown The markdown text to render
 * @param isStreaming Whether the text is currently being streamed
 * @param modifier Modifier for the composable
 * @param enableScroll Whether the rendered column scrolls internally
 * @param onLinkClick Optional callback for link clicks; when null, links open in the browser
 * @param isPreview When true, renders through the immediate path used for previews
 */
// ENC-1435 (LongParameterList): markdown rendering surface (text/style/link+image callbacks)
@Suppress("LongParameterList")
@Composable
fun StreamableMarkdownText(
    modifier: Modifier = Modifier,
    markdown: String,
    isStreaming: Boolean = false,
    enableScroll: Boolean = true,
    onLinkClick: ((String) -> Unit)? = null,
    isPreview: Boolean = false,
    bodyStyle: TextStyle? = null,
    // Allows tests to inject a tracked factory and assert it is called only once per lifetime.
    themeFactory: MarkdownThemeFactory? = null,
) {
    if (markdown.isEmpty()) return // Renders nothing for empty markdown.

    // ENC-38: reading style comes from the active spec.
    val spec = LocalEnclaveTheme.current
    val resolvedBodyStyle = bodyStyle ?: spec.typography.readingTextStyle

    val theme =
        rememberStreamableTheme(
            bodyStyle = bodyStyle,
            themeFactory = themeFactory,
            spec = spec,
            resolvedBodyStyle = resolvedBodyStyle,
        )
    // jlatexmath needs one process-wide context init before first prepare.
    LatexMathRenderer.ensureInitialized(LocalContext.current.applicationContext)
    val components = remember { enclaveMarkdownComponents() }
    val linkCallback = onLinkClick
    val defaultUriHandler = LocalUriHandler.current
    val uriHandler =
        remember(linkCallback, defaultUriHandler) {
            object : UriHandler {
                override fun openUri(uri: String) {
                    val callback = linkCallback
                    if (callback != null) {
                        callback(uri)
                    } else {
                        defaultUriHandler.openUri(uri)
                    }
                }
            }
        }

    val scrollState = rememberScrollState()
    val contentModifier = if (enableScroll) Modifier.verticalScroll(scrollState) else Modifier

    CompositionLocalProvider(LocalUriHandler provides uriHandler) {
        if (isPreview || LocalInspectionMode.current) {
            SelectionContainer(modifier = modifier) {
                Markdown(
                    content = markdown,
                    colors = theme.colors,
                    typography = theme.typography,
                    modifier = contentModifier,
                    padding = theme.padding,
                    dimens = theme.dimens,
                    components = components,
                    immediate = true,
                )
            }
        } else {
            StreamableMarkdown(
                args =
                    StreamableMarkdownArgs(
                        markdown = markdown,
                        isStreaming = isStreaming,
                        contentModifier = contentModifier,
                        theme = theme,
                        components = components,
                    ),
                modifier = modifier,
            )
        }
    }
}

private data class StreamableMarkdownArgs(
    val markdown: String,
    val isStreaming: Boolean,
    val contentModifier: Modifier,
    val theme: EnclaveMarkdownTheme,
    val components: com.mikepenz.markdown.compose.components.MarkdownComponents,
)

// Append spacing reuses the shared snapshot coalesce window (domain
// SNAPSHOT_COALESCE_WINDOW_MS carries the stacked latency budget); this
// stage is leading-edge plus one trailing feed of the latest value.
private const val NANOS_PER_MS = 1_000_000L

@Composable
private fun StreamableMarkdown(args: StreamableMarkdownArgs, modifier: Modifier) {
    val theme = args.theme
    var fedMarkdown by remember { mutableStateOf("") }
    var generation by remember { mutableIntStateOf(0) }
    val latestMarkdown = rememberUpdatedState(args.markdown)
    val latestIsStreaming = rememberUpdatedState(args.isStreaming)

    key(generation) {
        val streamingState = rememberStreamingMarkdownState()
        // One collector per generation: snapshotFlow observes every token
        // without relaunching an effect per append. While streaming, appends
        // coalesce to at most one per SNAPSHOT_COALESCE_WINDOW_MS (leading-edge
        // feed plus one trailing feed of the latest value); when streaming
        // ends, the latest markdown flushes immediately.
        LaunchedEffect(generation) {
            collectStreamableMarkdownAppends(
                feeder = MarkdownAppendFeeder { delta -> streamingState.append(delta) },
                latestMarkdown = latestMarkdown,
                latestIsStreaming = latestIsStreaming,
                fedMarkdown = { fedMarkdown },
                onFed = { outcome, newFed ->
                    fedMarkdown = newFed
                    if (outcome == MarkdownFeedOutcome.Reseeded) generation++
                },
            )
        }
        SelectionContainer(modifier = modifier) {
            Markdown(
                streamingMarkdownState = streamingState,
                colors = theme.colors,
                typography = theme.typography,
                modifier = args.contentModifier,
                padding = theme.padding,
                dimens = theme.dimens,
                components = args.components,
            )
        }
    }
}

private suspend fun collectStreamableMarkdownAppends(
    feeder: MarkdownAppendFeeder,
    latestMarkdown: State<String>,
    latestIsStreaming: State<Boolean>,
    fedMarkdown: () -> String,
    onFed: (MarkdownFeedOutcome, String) -> Unit,
) {
    var lastFeedNanos: Long? = null

    suspend fun applyFeed(candidate: String) {
        val (outcome, newFed) = feeder.feed(candidate, fedMarkdown(), candidate == latestMarkdown.value)
        onFed(outcome, newFed)
        if (outcome != MarkdownFeedOutcome.Ignored) lastFeedNanos = System.nanoTime()
    }

    snapshotFlow { latestMarkdown.value to latestIsStreaming.value }
        .collect { (candidate, streaming) ->
            when {
                !streaming -> applyFeed(candidate)
                candidate == fedMarkdown() -> Unit
                appendCooldownElapsed(lastFeedNanos) -> applyFeed(candidate)
                else -> {
                    delay(appendCooldownRemainingMs(lastFeedNanos))
                    if (latestIsStreaming.value) applyFeed(latestMarkdown.value)
                }
            }
        }
}

private enum class MarkdownFeedOutcome {
    Fed,
    Reseeded,
    Ignored,
}

/**
 * Append-only feeder for the streaming markdown state. A candidate that
 * extends the fed text appends its delta; a non-append candidate reseeds
 * only when it is still the latest value (a buffered frame overtaken by a
 * newer feed is ignored instead of reseeding with stale text).
 */
private class MarkdownAppendFeeder(
    private val appendDelta: suspend (String) -> Unit,
) {
    suspend fun feed(
        candidate: String,
        fedMarkdown: String,
        isLatestValue: Boolean,
    ): Pair<MarkdownFeedOutcome, String> =
        when {
            candidate == fedMarkdown -> MarkdownFeedOutcome.Ignored to fedMarkdown
            candidate.startsWith(fedMarkdown) -> {
                candidate.removePrefix(fedMarkdown).takeIf { it.isNotEmpty() }?.let { appendDelta(it) }
                MarkdownFeedOutcome.Fed to candidate
            }
            isLatestValue -> MarkdownFeedOutcome.Reseeded to ""
            else -> MarkdownFeedOutcome.Ignored to fedMarkdown
        }
}

private fun appendCooldownElapsed(lastFeedNanos: Long?): Boolean =
    lastFeedNanos == null || (System.nanoTime() - lastFeedNanos) / NANOS_PER_MS >= SNAPSHOT_COALESCE_WINDOW_MS

private fun appendCooldownRemainingMs(lastFeedNanos: Long?): Long =
    SNAPSHOT_COALESCE_WINDOW_MS - ((System.nanoTime() - (lastFeedNanos ?: 0L)) / NANOS_PER_MS)

@Composable
private fun rememberStreamableTheme(
    bodyStyle: TextStyle?,
    themeFactory: MarkdownThemeFactory?,
    spec: EnclaveThemeSpec,
    resolvedBodyStyle: TextStyle,
): EnclaveMarkdownTheme =
    remember(bodyStyle, themeFactory, spec) {
        if (themeFactory != null) {
            themeFactory.create()
        } else {
            // ENC-422: one spec-driven entry point for both families/modes;
            // body color is tinted from the spec.
            markdownTheme(
                spec = spec,
                bodyStyle = resolvedBodyStyle.copy(color = spec.colors.textPrimary),
            )
        }
    }
