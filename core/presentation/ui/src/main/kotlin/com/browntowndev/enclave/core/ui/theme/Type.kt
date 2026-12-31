package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.browntowndev.enclave.core.ui.R

/**
 * Assistant markdown / long-form replies (ENC-1391): Inter, bundled for
 * weights 400/500/600/700. Inter replaces the former Source Serif 4
 * reading family for Markdown content only; app UI type stays on the
 * gospel system-sans fallback (`FontFamily.Default`, see
 * `EnclaveTypography.uiFontFamily`).
 */
val EnclaveMarkdownFontFamily: FontFamily =
    FontFamily(
        Font(R.font.inter_regular, FontWeight.Normal),
        Font(R.font.inter_medium, FontWeight.Medium),
        Font(R.font.inter_semibold, FontWeight.SemiBold),
        Font(R.font.inter_bold, FontWeight.Bold),
    )

/**
 * The spec reading family (ENC-1391): the same Inter family under its
 * long-standing reading-style name. `spec.typography.readingTextStyle`
 * carries this family, so Markdown prose, headings, lists, tables,
 * and captions all render in Inter.
 */
val EnclaveReadingFontFamily: FontFamily = EnclaveMarkdownFontFamily

/** Body style for [com.browntowndev.enclave.core.ui.component.markdown.StreamableMarkdownText] and markdown theme: Inter 16sp/24sp (~1.5x), Regular, 0 letter spacing (ENC-1391). */
val LlmBodyTextStyle: TextStyle =
    TextStyle(
        fontFamily = EnclaveMarkdownFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp,
    )

/**
 * The former global `Typography` singleton that lived here was removed in
 * ENC-38: `EnclaveTheme` now derives Material typography from the spec
 * via `TypographyResolver`. The spec uses system sans with the Gospel
 * `ShippopotamusTypography` scale (`tonalTypography()`).
 * [LlmBodyTextStyle] is the single reading-style definition: the spec
 * bundle references this value directly (Chomp round 1), and feature code
 * (`feature/chat` `AssistantResponseTypography`) reads it as well.
 */
