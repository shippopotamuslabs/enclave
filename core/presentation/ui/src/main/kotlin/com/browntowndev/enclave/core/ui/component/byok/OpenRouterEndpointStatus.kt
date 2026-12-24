package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelPricingFormat
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/** Operational status of one OpenRouter endpoint, derived once for every surface. */
enum class OpenRouterEndpointStatus {
    ONLINE,
    DOWN,
    UNKNOWN,
}

/**
 * The single status derivation for [OpenRouterModelEndpointUi]: a negative
 * status is down, status 0 is online, and an absent status falls back to
 * [OpenRouterModelEndpointUi.isOperational] (operational = online, not
 * operational = down). Any other status is unknown.
 */
fun OpenRouterModelEndpointUi.endpointStatus(): OpenRouterEndpointStatus =
    when {
        status != null && status < 0 -> OpenRouterEndpointStatus.DOWN
        status == 0 -> OpenRouterEndpointStatus.ONLINE
        status == null && isOperational -> OpenRouterEndpointStatus.ONLINE
        status == null -> OpenRouterEndpointStatus.DOWN
        else -> OpenRouterEndpointStatus.UNKNOWN
    }

/** Detail-surface label for [endpointStatus]: Online / Down / Unknown. */
fun OpenRouterModelEndpointUi.endpointStatusLabel(): String =
    when (endpointStatus()) {
        OpenRouterEndpointStatus.ONLINE -> "Online"
        OpenRouterEndpointStatus.DOWN -> "Down"
        OpenRouterEndpointStatus.UNKNOWN -> "Unknown"
    }

/**
 * Shared provider name/slug block for one endpoint (ENC-1077). Callers keep
 * their surrounding layout and pass their name style; the slug line is the
 * muted bodySmall treatment both surfaces already use.
 */
@Composable
fun OpenRouterEndpointNameSlug(
    endpoint: OpenRouterModelEndpointUi,
    nameStyle: TextStyle,
    modifier: Modifier = Modifier,
    nameFontWeight: FontWeight? = null,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
) {
    Column(
        modifier = modifier,
        verticalArrangement = verticalArrangement,
    ) {
        Text(
            text = endpoint.providerName,
            style = nameStyle,
            fontWeight = nameFontWeight,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
        Text(
            text = endpoint.providerSlug,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

/**
 * Combined input/output price line for one endpoint, routed through
 * [ApiModelPricingFormat] like every other price the app shows.
 */
fun endpointPricingLabel(endpoint: OpenRouterModelEndpointUi): String {
    val prompt = ApiModelPricingFormat.formatUsdPerMillion(endpoint.promptPriceUsdPerMillion) ?: "0"
    val completion = ApiModelPricingFormat.formatUsdPerMillion(endpoint.completionPriceUsdPerMillion) ?: "0"
    return "$$prompt in / $$completion out per 1M tokens"
}
