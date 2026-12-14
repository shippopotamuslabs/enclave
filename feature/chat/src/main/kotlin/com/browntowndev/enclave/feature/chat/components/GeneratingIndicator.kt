package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.browntowndev.enclave.core.ui.component.ShimmerText
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Generating indicator for Council mode non-final steps.
 * Shows a shimmering "Generating..." text with the animated orb,
 * styled to match the Thinking indicator.
 */
// ENC-782: 15.sp is off-scale (the titleMedium token is 16.sp in both families); preserve-mode, suppressed here only.
@Suppress("ForbiddenRawTypographyAndShapeLiteralsInFeatures")
@Composable
fun GeneratingIndicator(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(top = 8.dp, bottom = 8.dp).fillMaxWidth(),
    ) {
        // Header Row: Orb + "Generating" text
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .offset(x = (-11).dp),
        ) {
            // Dynamic molten-lava orb (same as Thinking)
            DynamicThinkingAnimation(
                modifier = Modifier.size(46.dp),
            )

            Spacer(modifier = Modifier.width(5.dp))

            // "Responding" text with shimmer
            val grayColor = EnclaveThemeAccessor.colors.textMuted
            val highlightColor = grayColor.copy(alpha = 0.3f)

            ShimmerText(
                text = "Responding...",
                baseColor = grayColor,
                highlightColor = highlightColor,
                style =
                    EnclaveThemeAccessor.spec.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                    ),
            )
        }
    }
}
