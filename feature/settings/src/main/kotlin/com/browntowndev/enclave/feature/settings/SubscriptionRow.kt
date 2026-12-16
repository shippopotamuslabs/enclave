package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Subscription row in the account area. Only [SubscriptionUiState.Subscribed] and
 * [SubscriptionUiState.NotSubscribed] render an action; [SubscriptionUiState.Error] shows the
 * status alone and [SubscriptionUiState.Hidden] renders nothing.
 */
@Composable
fun SubscriptionRow(
    subscription: SubscriptionUiState,
    onOpenSubscription: () -> Unit,
) {
    when (subscription) {
        SubscriptionUiState.Hidden -> Unit
        is SubscriptionUiState.Subscribed -> {
            SubscriptionPanel(
                statusText = subscription.expiryLabel ?: "Subscribed",
                actionText = "Manage subscription",
                onOpenSubscription = onOpenSubscription,
            )
        }
        SubscriptionUiState.NotSubscribed -> {
            SubscriptionPanel(
                statusText = "Not subscribed",
                actionText = "Subscribe",
                onOpenSubscription = onOpenSubscription,
            )
        }
        SubscriptionUiState.Error -> {
            SubscriptionPanel(
                statusText = "Could not load subscription status.",
                actionText = null,
                onOpenSubscription = onOpenSubscription,
            )
        }
    }
}

@Composable
private fun SubscriptionPanel(
    statusText: String,
    actionText: String?,
    onOpenSubscription: () -> Unit,
) {
    EnclavePanel {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Enclave subscription",
                    style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = statusText,
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                )
            }
            if (actionText != null) {
                EnclaveTextButton(
                    text = actionText,
                    onClick = onOpenSubscription,
                )
            }
        }
    }
}
