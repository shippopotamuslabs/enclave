package com.browntowndev.enclave.core.ui.component.markdown

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.mikepenz.markdown.annotator.annotatorSettings
import com.mikepenz.markdown.annotator.buildMarkdownAnnotatedString
import com.mikepenz.markdown.compose.LocalMarkdownColors
import com.mikepenz.markdown.compose.LocalMarkdownInlineContent
import com.mikepenz.markdown.compose.components.MarkdownComponentModel
import com.mikepenz.markdown.compose.elements.MarkdownText
import com.mikepenz.markdown.model.DefaultMarkdownInlineContent

/**
 * Paragraph renderer with LaTeX math. The annotated paragraph text is
 * split with [MathSegmentSplitter]; math outside inline-code spans
 * renders as formula images. A paragraph holding one display formula
 * renders it as a centered block. Formulas that fail to render stay as
 * literal source text. Paragraphs without math render unchanged.
 */
@Composable
internal fun EnclaveMathParagraph(model: MarkdownComponentModel) {
    val style = model.typography.paragraph
    val annotated =
        buildAnnotatedString {
            buildMarkdownAnnotatedString(model.content, model.node, annotatorSettings())
        }
    // The upstream annotator drops math nodes: annotated text lacks
    // every $...$ / $$...$$ segment that the raw source holds. When a
    // raw-source segment (outside inline code) is missing from the
    // annotated text, fall back to the raw paragraph source so the
    // splitter can find it. Inner formatting is lost in that case.
    val rawSegments = findRawMathSegments(model.content)
    // Single-paragraph sources only: in preview/immediate mode a
    // paragraph model can carry several blocks, and annotating it
    // (not raw fallback) is what keeps its formatting.
    val singleParagraph = !model.content.replace("\r\n", "\n").contains("\n\n")
    val useRawSource =
        singleParagraph &&
            rawSegments.isNotEmpty() &&
            rawSegments.any { segment -> model.content.substring(segment.start, segment.end) !in annotated.text }
    val styled =
        buildAnnotatedString {
            withStyle(style.toSpanStyle()) {
                if (useRawSource) append(model.content) else append(annotated)
            }
        }
    val mathSegments =
        remember(styled.text) {
            if (useRawSource) rawSegments else findMathOutsideCodeSpans(styled)
        }
    if (mathSegments.isEmpty()) {
        MarkdownText(content = styled, node = model.node, style = style, sourceContent = model.content)
        return
    }
    val density = LocalDensity.current
    val rendered = renderMathSegments(mathSegments, style)
    if (rendered.all { it == null }) {
        MarkdownText(content = styled, node = model.node, style = style, sourceContent = model.content)
        return
    }
    val displayBlock = displayOnlySegment(styled, mathSegments, rendered)
    if (displayBlock != null) {
        DisplayMathBlock(displayBlock.first, displayBlock.second, density)
        return
    }
    val inline = buildInlineMath(styled, mathSegments, rendered, density)
    CompositionLocalProvider(
        LocalMarkdownInlineContent provides DefaultMarkdownInlineContent(inline.second),
    ) {
        MarkdownText(
            content = inline.first,
            node = model.node,
            style = style,
            sourceContent = model.content,
        )
    }
}

/** Math segments in raw source, excluding inline-code backtick spans. */
private fun findRawMathSegments(source: String): List<MathSegmentSplitter.MathSegment> {
    val codeRanges = inlineCodeRanges(source)
    return MathSegmentSplitter.findMath(source).filter { segment ->
        codeRanges.none { range -> range.first < segment.end && segment.start < range.second }
    }
}

private fun inlineCodeRanges(source: String): List<Pair<Int, Int>> {
    val ranges = mutableListOf<Pair<Int, Int>>()
    var i = 0
    while (i < source.length) {
        if (source[i] != '`') {
            i++
            continue
        }
        var runEnd = i
        while (runEnd < source.length && source[runEnd] == '`') runEnd++
        val run = runEnd - i
        val closingEnd = findClosingRun(source, i + run, '`', run)
        if (closingEnd != null) {
            ranges += i to closingEnd
            i = closingEnd
        } else {
            i += run
        }
    }
    return ranges
}

private fun findClosingRun(source: String, start: Int, marker: Char, run: Int): Int? {
    var i = start
    var result: Int? = null
    while (i < source.length && result == null) {
        if (source[i] == marker) {
            var runEnd = i
            while (runEnd < source.length && source[runEnd] == marker) runEnd++
            val length = runEnd - i
            result = if (length == run) i + length else null
            i += length
        } else {
            i++
        }
    }
    return result
}

private fun findMathOutsideCodeSpans(styled: AnnotatedString): List<MathSegmentSplitter.MathSegment> =
    MathSegmentSplitter.findMath(styled.text).filter { segment ->
        styled.spanStyles.none { span ->
            span.item.fontFamily == FontFamily.Monospace &&
                span.start < segment.end && segment.start < span.end
        }
    }

/**
 * Prepares formulas memoized by segment, color, and pixel size.
 * Synchronous on the composition path: the screenshot/preview
 * harness captures the first frame, so async prepare would record
 * literal source instead of formulas.
 */
@Composable
private fun renderMathSegments(
    segments: List<MathSegmentSplitter.MathSegment>,
    style: androidx.compose.ui.text.TextStyle,
): List<PreparedMath?> {
    val argb = LocalMarkdownColors.current.text.toArgb()
    val density = LocalDensity.current
    val baseSizePx =
        with(density) {
            (if (style.fontSize.isSpecified) style.fontSize else 16.sp).toPx()
        }
    return remember(segments, argb, baseSizePx) {
        segments.map { segment ->
            LatexMathRenderer.prepare(
                tex = segment.tex,
                argb = argb,
                sizePx = baseSizePx * if (segment.display) 1.2f else 1f,
                display = segment.display,
            )
        }
    }
}

private fun displayOnlySegment(
    styled: AnnotatedString,
    segments: List<MathSegmentSplitter.MathSegment>,
    rendered: List<PreparedMath?>,
): Pair<MathSegmentSplitter.MathSegment, PreparedMath>? {
    val segment = segments.singleOrNull() ?: return null
    val image = rendered.singleOrNull() ?: return null
    val beforeBlank = styled.text.substring(0, segment.start).isBlank()
    val afterBlank = styled.text.substring(segment.end).isBlank()
    return if (segment.display && beforeBlank && afterBlank) segment to image else null
}

@Composable
private fun DisplayMathBlock(
    segment: MathSegmentSplitter.MathSegment,
    rendered: PreparedMath,
    density: androidx.compose.ui.unit.Density,
) {
    val widthDp = with(density) { rendered.widthPx.toDp() }
    val heightDp = with(density) { rendered.heightPx.toDp() }
    // ENC-1391: no extra vertical padding; the container block spacer
    // provides the gap around a display formula.
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(widthDp, heightDp).semantics { contentDescription = segment.tex }) {
            LatexMathRenderer.paint(rendered, drawContext.canvas.nativeCanvas)
        }
    }
}

private fun buildInlineMath(
    styled: AnnotatedString,
    segments: List<MathSegmentSplitter.MathSegment>,
    rendered: List<PreparedMath?>,
    density: androidx.compose.ui.unit.Density,
): Pair<AnnotatedString, Map<String, InlineTextContent>> {
    val inlineContent = mutableMapOf<String, InlineTextContent>()
    val builder = AnnotatedString.Builder()
    var cursor = 0
    segments.forEachIndexed { index, segment ->
        if (segment.start > cursor) builder.append(styled, cursor, segment.start)
        val image = rendered[index]
        if (image == null) {
            builder.append(styled, segment.start, segment.end)
        } else {
            val id = "enclave-math-$index-${segment.start}"
            inlineContent[id] = mathInlineContent(image, segment.tex, density)
            builder.appendInlineContent(id, segment.tex)
        }
        cursor = segment.end
    }
    if (styled.text.length > cursor) builder.append(styled, cursor, styled.text.length)
    return builder.toAnnotatedString() to inlineContent
}

private fun mathInlineContent(image: PreparedMath, tex: String, density: androidx.compose.ui.unit.Density): InlineTextContent {
    val widthDp = with(density) { image.widthPx.toDp() }
    val heightDp = with(density) { image.heightPx.toDp() }
    return InlineTextContent(
        Placeholder(
            width = with(density) { widthDp.toSp() },
            height = with(density) { heightDp.toSp() },
            placeholderVerticalAlign = PlaceholderVerticalAlign.AboveBaseline,
        ),
    ) {
        Canvas(modifier = Modifier.size(widthDp, heightDp).semantics { contentDescription = tex }) {
            LatexMathRenderer.paint(image, drawContext.canvas.nativeCanvas)
        }
    }
}
