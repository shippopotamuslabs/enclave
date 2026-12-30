package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@Composable
internal fun EnabledModelsCountSectionHeader(
    title: String,
    count: Int? = null,
    caption: String? = null,
    modifier: Modifier = Modifier,
) {
    val primaryColor = EnclaveThemeAccessor.colors.textPrimary
    val mutedColor = EnclaveThemeAccessor.colors.textMuted
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text =
                buildAnnotatedString {
                    withStyle(SpanStyle(color = primaryColor, fontWeight = FontWeight.SemiBold)) {
                        append(title)
                    }
                    if (count != null) {
                        withStyle(SpanStyle(color = mutedColor, fontWeight = FontWeight.Normal)) {
                            append(" · $count")
                        }
                    }
                },
            style = EnclaveThemeAccessor.spec.typography.titleSmall,
        )
        caption?.let { text ->
            Text(
                text = text,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = mutedColor,
            )
        }
    }
}
