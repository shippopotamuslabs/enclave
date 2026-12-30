package com.browntowndev.enclave.core.ui.component.markdown

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCodeBlock
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCodeFence
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.SyntaxThemes

/**
 * Enclave markdown components: math-aware paragraphs, highlighted code
 * fences on the Atom One Dark token theme in both modes (the successor
 * of the former OneDarkPro exception), and the Material 3 checkbox.
 */
fun enclaveMarkdownComponents() =
    markdownComponents(
        paragraph = { model -> EnclaveMathParagraph(model) },
        codeFence = { model ->
            MarkdownHighlightedCodeFence(
                content = model.content,
                node = model.node,
                style = model.typography.code,
                highlightsBuilder = rememberAtomHighlightsBuilder(),
            )
        },
        codeBlock = { model ->
            MarkdownHighlightedCodeBlock(
                content = model.content,
                node = model.node,
                style = model.typography.code,
                highlightsBuilder = rememberAtomHighlightsBuilder(),
            )
        },
        checkbox = { model ->
            com.mikepenz.markdown.m3.elements.MarkdownCheckBox(
                content = model.content,
                node = model.node,
                style = model.typography.text,
            )
        },
    )

@Composable
private fun rememberAtomHighlightsBuilder(): Highlights.Builder =
    remember {
        Highlights.Builder().theme(SyntaxThemes.atom(darkMode = true))
    }
