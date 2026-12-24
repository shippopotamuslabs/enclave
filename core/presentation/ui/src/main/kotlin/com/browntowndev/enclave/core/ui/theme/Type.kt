package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.browntowndev.enclave.core.ui.R

/**
 * Assistant markdown / long-form replies. Source Serif 4 — lighter than Merriweather,
 * still distinct from UI sans.
 */
val EnclaveReadingFontFamily: FontFamily =
    FontFamily(
        Font(R.font.source_serif4_regular, FontWeight.Normal),
        Font(R.font.source_serif4_bold, FontWeight.Bold),
    )

/** Body style for [com.browntowndev.enclave.core.ui.component.markdown.StreamableMarkdownText] and markdown theme. */
val LlmBodyTextStyle: TextStyle =
    TextStyle(
        fontFamily = EnclaveReadingFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 26.sp,
        letterSpacing = 0.sp,
    )

/** Assistant-response reading body (ENC-782): [LlmBodyTextStyle] enlarged to 18/29 for chat replies. */
val LlmAssistantBodyTextStyle: TextStyle =
    LlmBodyTextStyle.copy(
        fontSize = 18.sp,
        lineHeight = 29.sp,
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
