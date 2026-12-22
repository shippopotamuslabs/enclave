package com.browntowndev.enclave.core.ui.component.markdown

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.browntowndev.enclave.core.ui.theme.LlmBodyTextStyle
import com.browntowndev.enclave.core.ui.theme.LocalEnclaveTheme
import com.browntowndev.enclave.core.ui.theme.markdownTheme
import com.hrm.markdown.parser.MarkdownParser
import com.hrm.markdown.parser.ast.Document
import com.hrm.markdown.renderer.Markdown
import com.hrm.markdown.renderer.MarkdownInteractions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

private val boldRegex = Regex("\\*\\*(.+?)\\*\\*")
private val codeRegex = Regex("`([^`]+)`")

/**
 * Process-lifetime cache of pre-parsed markdown ASTs. Survives LazyColumn composition
 * cache eviction, so items re-entering the viewport render synchronously without the
 * async-parse spinner.
 */
private val markdownDocumentCache = ConcurrentHashMap<String, Document>(64)

/**
 * A composable that renders markdown text.
 * Uses the huarangmeng Markdown library for full markdown parsing and rendering.
 *
 * Features:
 * - Theme support (light/dark mode)
 * - Link handling with click callback
 *
 * @param markdown The markdown text to render
 * @param isStreaming Whether the text is currently being streamed
 * @param modifier Modifier for the composable
 * @param enableScroll Whether to enable internal scrolling. Set to false when placed inside
 *        another scrollable container (e.g., LazyColumn) to avoid nested scroll issues.
 * @param onLinkClick Optional callback for link clicks
 * @param isPreview When true, renders plain text instead of markdown (for Compose Preview compatibility)
 */
// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun StreamableMarkdownText(
    modifier: Modifier = Modifier,
    markdown: String,
    isStreaming: Boolean = false,
    enableScroll: Boolean = true,
    onLinkClick: ((String) -> Unit)? = null,
    isPreview: Boolean = false, // Default to false for production; pass true for previews
    bodyStyle: TextStyle? = null,
    // Allows tests to inject a tracked factory and assert it is called only once per lifetime.
    themeFactory: MarkdownThemeFactory? = null,
) {
    if (markdown.isEmpty()) return // Prevents spinner from showing when text is empty

    // ENC-38: reading style comes from the active spec (both families carry
    // Source Serif 4, so the value matches the former LlmBodyTextStyle).
    val spec = LocalEnclaveTheme.current
    val resolvedBodyStyle = bodyStyle ?: spec.typography.readingTextStyle

    // In preview mode, use SimpleMarkdownText to avoid library initialization issues
    if (isPreview) {
        SimpleMarkdownText(
            text = markdown,
            modifier = modifier,
            bodyStyle = resolvedBodyStyle,
        )
        return
    }

    val theme =
        rememberStreamableTheme(
            bodyStyle = bodyStyle,
            themeFactory = themeFactory,
            spec = spec,
            resolvedBodyStyle = resolvedBodyStyle,
        )

    // Read the cache at composition entry. Non-null on re-entry after LazyColumn eviction,
    // allowing synchronous render with no async-parse spinner.
    val cachedDocument = remember(markdown) { markdownDocumentCache[markdown] }

    // Always register the effect (unconditional placement avoids slot-order violations).
    // Populates the cache in the background without triggering a recompose, so there is no
    // subtree swap for the currently-visible item.
    LaunchedEffect(markdown, isStreaming) {
        if (!isStreaming && markdownDocumentCache[markdown] == null) {
            val parsed = withContext(Dispatchers.Default) { MarkdownParser().parse(markdown) }
            markdownDocumentCache[markdown] = parsed
        }
    }

    if (!isStreaming && cachedDocument != null) {
        // Fast path: pre-parsed document is available — renders synchronously, no spinner.
        StreamableCachedMarkdown(
            modifier = modifier,
            cachedDocument = cachedDocument,
            theme = theme,
            enableScroll = enableScroll,
            onLinkClick = onLinkClick,
        )
    } else {
        // Streaming or first render before cache is populated: library handles async parse.
        // Do not key the subtree on streaming vs complete: that disposal remeasures the
        // LazyColumn parent row and snaps scroll when streaming finishes.
        StreamableStreamingMarkdown(
            streamableStreamingMarkdownArgs = StreamableStreamingMarkdownArgs(
                markdown = markdown,
                isStreaming = isStreaming,
                theme = theme,
                enableScroll = enableScroll,
                onLinkClick = onLinkClick,
            ),
            modifier = modifier,
        )
    }
}

@Composable
private fun rememberStreamableTheme(
    bodyStyle: TextStyle?,
    themeFactory: MarkdownThemeFactory?,
    spec: com.browntowndev.enclave.core.ui.theme.EnclaveThemeSpec,
    resolvedBodyStyle: TextStyle,
): com.browntowndev.enclave.core.ui.theme.EnclaveMarkdownTheme =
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

@Composable
private fun StreamableCachedMarkdown(
    modifier: Modifier,
    cachedDocument: com.hrm.markdown.parser.ast.Document,
    theme: com.browntowndev.enclave.core.ui.theme.EnclaveMarkdownTheme,
    enableScroll: Boolean,
    onLinkClick: ((String) -> Unit)?,
) {
    SelectionContainer(modifier = modifier) {
        Markdown(
            document = cachedDocument,
            colors = theme.colors,
            typography = theme.typography,
            layout = theme.layout,
            codeColors = theme.codeColors,
            codeTypography = theme.codeTypography,
            codeLayout = theme.codeLayout,
            latexConfig = theme.latexConfig,
            components = theme.components,
            enableScroll = enableScroll,
            interactions = MarkdownInteractions(onLinkClick = onLinkClick),
        )
    }
}

private data class StreamableStreamingMarkdownArgs(
    val markdown: String,
    val isStreaming: Boolean,
    val theme: com.browntowndev.enclave.core.ui.theme.EnclaveMarkdownTheme,
    val enableScroll: Boolean,
    val onLinkClick: ((String) -> Unit)?,
)

@Composable
private fun StreamableStreamingMarkdown(
    streamableStreamingMarkdownArgs: StreamableStreamingMarkdownArgs,
    modifier: Modifier,
) {
    SelectionContainer(modifier = modifier) {
        Markdown(
            markdown = streamableStreamingMarkdownArgs.markdown,
            isStreaming = streamableStreamingMarkdownArgs.isStreaming,
            colors = streamableStreamingMarkdownArgs.theme.colors,
            typography = streamableStreamingMarkdownArgs.theme.typography,
            layout = streamableStreamingMarkdownArgs.theme.layout,
            codeColors = streamableStreamingMarkdownArgs.theme.codeColors,
            codeTypography = streamableStreamingMarkdownArgs.theme.codeTypography,
            codeLayout = streamableStreamingMarkdownArgs.theme.codeLayout,
            latexConfig = streamableStreamingMarkdownArgs.theme.latexConfig,
            components = streamableStreamingMarkdownArgs.theme.components,
            enableScroll = streamableStreamingMarkdownArgs.enableScroll,
            interactions = MarkdownInteractions(onLinkClick = streamableStreamingMarkdownArgs.onLinkClick),
        )
    }
}

/**
 * Simple markdown rendering using AnnotatedString.
 * Supports: **bold** and `code`
 *
 * This is a fallback renderer that doesn't require the external library.
 * Use this for previews when StreamingMarkdownText has initialization issues.
 */
@Composable
fun SimpleMarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    bodyStyle: TextStyle = LlmBodyTextStyle,
) {
    val annotatedString =
        remember(text) {
            parseSimpleMarkdown(text)
        }
    val spec = LocalEnclaveTheme.current
    Text(
        text = annotatedString,
        style =
            bodyStyle.copy(
                color = spec.colors.textPrimary,
            ),
        modifier = modifier,
    )
}

private fun parseSimpleMarkdown(text: String): AnnotatedString =
    buildAnnotatedString {
        var currentIndex = 0
        val processedText = text

        val allMatches = mutableListOf<Pair<IntRange, () -> Unit>>()

        boldRegex.findAll(processedText).forEach { match ->
            allMatches.add(
                match.range to {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(match.groupValues[1])
                    }
                },
            )
        }

        codeRegex.findAll(processedText).forEach { match ->
            allMatches.add(
                match.range to {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) {
                        append(match.groupValues[1])
                    }
                },
            )
        }

        allMatches.sortBy { it.first.first }

        for ((range, styleAction) in allMatches) {
            if (range.first >= currentIndex) {
                append(processedText.substring(currentIndex, range.first))
                styleAction()
                currentIndex = range.last + 1
            }
        }

        if (currentIndex < processedText.length) {
            append(processedText.substring(currentIndex))
        }
    }
