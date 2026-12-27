package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Source badge next to the header model name (ENC-1273, superseding the
 * ENC-593 badge set): Enclave Cloud renders nothing — no logo mark, pill,
 * or text; the model name alone carries it. BYOK is a bare 16dp Material
 * Key icon tinted with the theme warning role, with no chip fill or text;
 * its content description carries the "BYOK" string for accessibility.
 * Local keeps the solid chip on the success role with onAccent text (the
 * solid fill passes in both modes). The bare Key is a graphic, not text,
 * so the 3:1 non-text contrast bar applies, not the 4.5:1 text bar: the
 * light Warning token is the deepened amber (about 4.2:1 on the light bar
 * surface) and the dark Warning token is pale amber (about 8.6:1 or
 * better on dark surfaces), so the icon stays legible in both modes with
 * no fill behind it. Null renders nothing (no model, council mode, or
 * decrypt-failed name).
 */
@Composable
internal fun ChatTopBarSourceIndicator(source: ChatModelSourceUi?) {
    when (source) {
        null, ChatModelSourceUi.ENCLAVE_CLOUD -> Unit

        ChatModelSourceUi.BYOK ->
            Icon(
                imageVector = Icons.Default.Key,
                contentDescription = stringResource(R.string.model_source_byok),
                tint = EnclaveThemeAccessor.colors.warning,
                modifier = Modifier.size(16.dp),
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
                .background(color = color, shape = CircleShape)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = EnclaveThemeAccessor.spec.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = EnclaveThemeAccessor.colors.onAccent,
        )
    }
}
