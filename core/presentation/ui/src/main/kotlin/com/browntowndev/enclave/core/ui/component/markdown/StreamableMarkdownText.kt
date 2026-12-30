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
import androidx.compose.runtime.setValue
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
import com.mikepenz.markdown.compose.Markdown
import com.mikepenz.markdown.model.rememberStreamingMarkdownState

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
// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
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

@Composable
private fun StreamableMarkdown(args: StreamableMarkdownArgs, modifier: Modifier) {
    val markdown = args.markdown
    val isStreaming = args.isStreaming
    val theme = args.theme
    var fedMarkdown by remember { mutableStateOf("") }
    var generation by remember { mutableIntStateOf(0) }

    key(generation) {
        val streamingState = rememberStreamingMarkdownState()
        LaunchedEffect(markdown, generation, isStreaming) {
            if (markdown == fedMarkdown) return@LaunchedEffect
            if (markdown.startsWith(fedMarkdown)) {
                val delta = markdown.removePrefix(fedMarkdown)
                if (delta.isNotEmpty()) {
                    streamingState.append(delta)
                }
                fedMarkdown = markdown
            } else {
                fedMarkdown = ""
                generation++
            }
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
