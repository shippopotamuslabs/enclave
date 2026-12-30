package com.browntowndev.enclave.core.ui.component.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.browntowndev.enclave.core.ui.theme.EnclaveCodeAccentColor
import com.browntowndev.enclave.core.ui.theme.EnclaveCodeBlockBackground
import com.browntowndev.enclave.core.ui.theme.EnclaveCodeTextColor
import com.browntowndev.enclave.core.ui.theme.LocalEnclaveTheme
import com.browntowndev.enclave.core.ui.theme.compactMarkdownPadding
import com.browntowndev.enclave.core.ui.util.rememberCopyToClipboard
import com.mikepenz.markdown.compose.LocalMarkdownColors
import com.mikepenz.markdown.compose.LocalMarkdownComponents
import com.mikepenz.markdown.compose.LocalMarkdownDimens
import com.mikepenz.markdown.compose.Markdown
import com.mikepenz.markdown.compose.MarkdownElement
import com.mikepenz.markdown.compose.components.MarkdownComponentModel
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownBlockQuote
import com.mikepenz.markdown.compose.elements.MarkdownHeader
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCodeBlock
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCodeFence
import com.mikepenz.markdown.utils.getUnescapedTextInNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.SyntaxThemes
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Enclave markdown components: math-aware paragraphs, highlighted code
 * fences on the Atom One Dark token theme in both modes (the successor
 * of the former OneDarkPro exception) with the restored language/copy
 * header, GitHub admonitions restored as a custom blockquote, and the
 * Material 3 checkbox.
 */
fun enclaveMarkdownComponents() =
    markdownComponents(
        heading1 = { model -> EnclaveHeading(model, model.typography.h1) },
        heading2 = { model -> EnclaveHeading(model, model.typography.h2) },
        heading3 = { model -> EnclaveHeading(model, model.typography.h3) },
        heading4 = { model -> EnclaveHeading(model, model.typography.h4) },
        heading5 = { model -> EnclaveHeading(model, model.typography.h5) },
        heading6 = { model -> EnclaveHeading(model, model.typography.h6) },
        paragraph = { model -> EnclaveMathParagraph(model) },
        blockQuote = { model -> EnclaveBlockQuote(model) },
        codeFence = { model ->
            EnclaveCodeFence(
                model = model,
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
        // Bare `[!TYPE]` lines parse as GFM ALERT nodes, not blockquotes.
        custom = { type, model ->
            if (type == GFMElementTypes.ALERT) {
                EnclaveAlert(model)
            } else {
                model.node.children.forEach { child ->
                    MarkdownElement(
                        node = child,
                        components = LocalMarkdownComponents.current,
                        content = model.content,
                    )
                }
            }
        },
    )

@Composable
private fun rememberAtomHighlightsBuilder(): Highlights.Builder =
    remember {
        Highlights.Builder().theme(SyntaxThemes.atom(darkMode = true))
    }

internal data class Admonition(
    val type: String,
    val title: String,
    val body: String,
)

internal val AdmonitionPattern =
    Regex(
        """^\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION|INFO|DANGER)\][ \t]*(.*)$""",
        RegexOption.IGNORE_CASE,
    )

/**
 * Parses a GitHub admonition from the blockquote plain text: the first
 * line carries `[!TYPE]` plus an optional custom title, the remaining
 * lines are the body. Returns null for plain blockquotes.
 */
internal fun parseAdmonition(plainText: String): Admonition? {
    val lines =
        plainText.lines().map { line ->
            line.trimStart(' ', '\t').removePrefix(">").removePrefix(" ")
        }
    val first = lines.firstOrNull() ?: return null
    val match = AdmonitionPattern.matchEntire(first) ?: return null
    val type = match.groupValues[1].uppercase(Locale.ROOT)
    val customTitle = match.groupValues[2].trim()
    val body =
        lines
            .drop(1)
            .joinToString("\n")
            .trim('\n', '\r', ' ')
    return Admonition(
        type = type,
        title = customTitle.ifBlank { type.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) } },
        body = body,
    )
}

/**
 * Heading with its pre-heading gap (ENC-1391): the library spacer before
 * a block is 8dp, so 8dp of top padding here brings the gap before a
 * heading to 16dp. The gap after a heading stays the 8dp spacer before
 * the following block.
 */
@Composable
private fun EnclaveHeading(
    model: MarkdownComponentModel,
    style: TextStyle,
) {
    Column(modifier = Modifier.padding(top = 8.dp)) {
        MarkdownHeader(
            content = model.content,
            node = model.node,
            style = style,
        )
    }
}

@Composable
private fun EnclaveBlockQuote(model: MarkdownComponentModel) {
    val admonition =
        remember(model.content, model.node) {
            parseAdmonition(model.node.getUnescapedTextInNode(model.content))
        }
    if (admonition == null) {
        MarkdownBlockQuote(
            content = model.content,
            node = model.node,
        )
        return
    }
    AdmonitionContent(
        admonition = admonition,
        typography = model.typography,
    )
}

@Composable
private fun EnclaveAlert(model: MarkdownComponentModel) {
    val admonition =
        remember(model.content, model.node) {
            parseAdmonition(model.node.getUnescapedTextInNode(model.content))
        }
    if (admonition == null) {
        model.node.children.forEach { child ->
            MarkdownElement(
                node = child,
                components = LocalMarkdownComponents.current,
                content = model.content,
            )
        }
        return
    }
    AdmonitionContent(
        admonition = admonition,
        typography = model.typography,
    )
}

@Composable
private fun AdmonitionContent(
    admonition: Admonition,
    typography: com.mikepenz.markdown.model.MarkdownTypography,
) {
    val spec = LocalEnclaveTheme.current
    val colors = spec.colors
    val (icon, borderColor) =
        when (admonition.type) {
            "TIP" -> "✨" to colors.accent
            "WARNING" -> "⚠️" to colors.accentMuted
            "DANGER" -> "❌" to colors.error
            "INFO" -> "ℹ️" to colors.borderStrong
            else -> "📝" to colors.textMuted
        }
    val titleStyle =
        typography.text.copy(
            color = colors.textPrimary,
            fontWeight = FontWeight.Bold,
        )
    // ENC-1391: nested admonition bodies use scoped compact padding
    // (8dp block gap), not the top-level padding.
    val compactPadding = remember { compactMarkdownPadding() }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surfaceRaised)
                .drawBehind {
                    drawRect(
                        color = borderColor,
                        size = Size(2.dp.toPx(), size.height),
                    )
                }.padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = icon,
                style = typography.text.copy(color = colors.textPrimary),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = admonition.title,
                style = titleStyle,
            )
        }
        if (admonition.body.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Markdown(
                content = admonition.body,
                modifier = Modifier.height(IntrinsicSize.Min),
                colors = LocalMarkdownColors.current,
                typography = typography,
                padding = compactPadding,
                dimens = LocalMarkdownDimens.current,
                components = LocalMarkdownComponents.current,
                immediate = true,
            )
        }
    }
}

internal data class CodeFenceParts(
    val language: String,
    val code: String,
)

/** Splits a fenced code block plain text into its info-string language and code body. */
internal fun parseCodeFence(plainText: String): CodeFenceParts {
    val lines = plainText.lines()
    val info = lines.firstOrNull()?.trim()?.trimStart('`', '~').orEmpty()
    val language = info.split(Regex("\\s+")).firstOrNull().orEmpty()
    val bodyLines =
        lines.drop(1).let { rest ->
            val last = rest.lastOrNull()?.trimStart()
            if (last != null && (last.startsWith("```") || last.startsWith("~~~"))) {
                rest.dropLast(1)
            } else {
                rest
            }
        }
    return CodeFenceParts(
        language = language,
        code = bodyLines.joinToString("\n"),
    )
}

@Composable
private fun EnclaveCodeFence(
    model: MarkdownComponentModel,
    highlightsBuilder: Highlights.Builder,
) {
    val parts =
        remember(model.content, model.node) {
            parseCodeFence(model.node.getUnescapedTextInNode(model.content))
        }
    val copyToClipboard = rememberCopyToClipboard("code")
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_500)
            copied = false
        }
    }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(EnclaveCodeBlockBackground),
    ) {
        // ENC-1391: the copy action shows even when the fence has no
        // language label.
        CodeFenceHeader(
            language = parts.language,
            copied = copied,
            onCopy = {
                copyToClipboard(parts.code)
                copied = true
            },
        )
        MarkdownHighlightedCodeFence(
            content = model.content,
            node = model.node,
            style = model.typography.code,
            highlightsBuilder = highlightsBuilder,
        )
    }
}

@Composable
private fun CodeFenceHeader(
    language: String,
    copied: Boolean,
    onCopy: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = language,
            style =
                TextStyle(
                    color = EnclaveCodeTextColor,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.sp,
                ),
        )
        Spacer(modifier = Modifier.weight(1f))
        IconButton(
            onClick = onCopy,
            modifier = Modifier.size(32.dp),
        ) {
            Icon(
                imageVector = if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                contentDescription = if (copied) "Copied" else "Copy code",
                tint = EnclaveCodeAccentColor,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
