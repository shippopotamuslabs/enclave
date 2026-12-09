package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.browntowndev.enclave.core.ui.R

/**
 * Neo-brutalist UI chrome: labels, settings, user bubbles, input, "Thought for …".
 * IBM Plex Sans — technical, high legibility at small sizes.
 */
val EnclaveUiFontFamily: FontFamily =
    FontFamily(
        Font(R.font.ibm_plex_sans_regular, FontWeight.Normal),
        Font(R.font.ibm_plex_sans_medium, FontWeight.Medium),
        Font(R.font.ibm_plex_sans_semibold, FontWeight.SemiBold),
        Font(R.font.ibm_plex_sans_bold, FontWeight.Bold),
    )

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

/**
 * The former global `Typography` singleton that lived here was removed in
 * ENC-38: `EnclaveTheme` now derives Material typography from the active
 * spec via `TypographyResolver`. Neo scale values moved verbatim into
 * `neoTypography()` (`EnclaveThemeSpec.kt`); Tonal uses system sans with
 * the Gospel `ShippopotamusTypography` scale (`tonalTypography()`).
 * [LlmBodyTextStyle] stays because feature code (`feature/chat`
 * `AssistantResponseTypography`) reads it directly; its value (Source
 * Serif 4, 16sp/26sp) is identical to both specs' reading styles.
 */
