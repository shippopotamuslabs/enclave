package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Source badge next to the header model name (ENC-593): Enclave Cloud is the
 * bare 16dp logo mark (no pill, no text — the mark is the brand cue), tinted
 * with the theme accent role because the shipped vector's near-white stroke
 * vanishes on the Tonal Light bar (same paths, no new art); BYOK and Local
 * are tinted text chips on the Gospel warning/success roles. Null renders
 * nothing (no model, council mode, or decrypt-failed name).
 */
@Composable
internal fun ChatTopBarSourceIndicator(source: ChatModelSourceUi?) {
    when (source) {
        null -> Unit
        ChatModelSourceUi.ENCLAVE_CLOUD ->
            Icon(
                painter = painterResource(R.drawable.enclave_icon),
                contentDescription = stringResource(R.string.model_source_enclave_cloud),
                tint = EnclaveThemeAccessor.colors.accent,
                modifier = Modifier.size(16.dp),
            )

        ChatModelSourceUi.BYOK ->
            ChatTopBarSourceChip(
                text = stringResource(R.string.model_source_byok),
                color = EnclaveThemeAccessor.colors.warning,
            )

        ChatModelSourceUi.LOCAL ->
            ChatTopBarSourceChip(
                text = stringResource(R.string.model_source_local),
                color = EnclaveThemeAccessor.colors.success,
            )
    }
}

@Composable
private fun ChatTopBarSourceChip(
    text: String,
    color: Color,
) {
    Box(
        modifier =
            Modifier
                .background(color = color.copy(alpha = 0.18f), shape = CircleShape)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = EnclaveThemeAccessor.spec.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = color,
        )
    }
}
