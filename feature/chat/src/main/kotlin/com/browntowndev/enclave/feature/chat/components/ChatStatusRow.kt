package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.ShimmerText
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * The shared chat status row (ENC-793): a 46dp leading slot (the
 * animated orb by default), the -11dp offset, 5dp gap, and the shared
 * 8dp vertical padding, unified from the status rows (thinking,
 * processing, generating, engine loading, thought-for header) that each
 * hand-rolled the same chrome. The caller's [modifier] applies after
 * the offset, so click targets and ripples align with the shifted
 * content, as the original rows ordered it.
 */
@Composable
fun ChatStatusRow(
    modifier: Modifier = Modifier,
    verticalPadding: Dp = 8.dp,
    leading: @Composable () -> Unit = {
        DynamicThinkingAnimation(
            modifier = Modifier.size(46.dp),
        )
    },
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier =
            Modifier
                .padding(vertical = verticalPadding)
                .fillMaxWidth()
                .offset(x = (-11).dp)
                .then(modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()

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
