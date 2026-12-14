package com.browntowndev.enclave.feature.chat.components.assistantresponse

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import com.browntowndev.enclave.core.ui.theme.LlmBodyTextStyle

/** Slightly larger body for assistant markdown in chat (default [LlmBodyTextStyle] is 16/26). */
// ENC-782: 18.sp/29.sp is a deliberate reading-body override of LlmBodyTextStyle (16/26); no token carries it.
@Suppress("ForbiddenRawTypographyAndShapeLiteralsInFeatures")
internal val AssistantResponseBodyTextStyle: TextStyle =
    LlmBodyTextStyle.copy(
        fontSize = 18.sp,
        lineHeight = 29.sp,
    )
