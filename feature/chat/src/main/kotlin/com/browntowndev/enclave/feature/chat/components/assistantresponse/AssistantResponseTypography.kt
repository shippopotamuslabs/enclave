package com.browntowndev.enclave.feature.chat.components.assistantresponse

import androidx.compose.ui.text.TextStyle
import com.browntowndev.enclave.core.ui.theme.LlmBodyTextStyle

/**
 * Assistant Markdown body in chat (ENC-1391): the spec-backed Inter
 * Markdown token directly (16sp/24sp, Regular). No raw size override
 * and no Detekt suppression.
 */
internal val AssistantResponseBodyTextStyle: TextStyle = LlmBodyTextStyle
