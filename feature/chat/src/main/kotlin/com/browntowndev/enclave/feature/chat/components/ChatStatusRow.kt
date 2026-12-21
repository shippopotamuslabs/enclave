package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.ShimmerText
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * The shared chat status row (ENC-793): the animated orb plus a status
 * label slot, unified from the four indicator rows (thinking,
 * processing, generating, engine loading) that each hand-rolled the
 * same orb + offset + spacing.
 */
@Composable
fun ChatStatusRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .offset(x = (-11).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DynamicThinkingAnimation(
            modifier = Modifier.size(46.dp),
        )

        Spacer(modifier = Modifier.width(5.dp))

        content()
    }
}

/**
 * The indicators' shimmering status label (ENC-793): muted text with a
 * 30% highlight in the chat indicator style, as all four status rows
 * configured [ShimmerText] identically.
 */
@Composable
fun ChatStatusLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    val grayColor = EnclaveThemeAccessor.colors.textMuted
    ShimmerText(
        text = text,
        baseColor = grayColor,
        highlightColor = grayColor.copy(alpha = 0.3f),
        style = EnclaveThemeAccessor.spec.typography.chatIndicator,
        modifier = modifier,
    )
}
