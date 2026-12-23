package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

/**
 * API key entry with label on the field border and encryption hints rendered below the box.
 */
// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveApiKeyField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    keyPresent: Boolean,
    modifier: Modifier = Modifier,
    onClearKey: (() -> Unit)? = null,
    hintWhenEmpty: String? = null,
    enabled: Boolean = true,
) {
    var passwordVisible by remember { mutableStateOf(false) }
    val showSavedIndicator = keyPresent && value.isEmpty()
    val hintText = apiKeyHintText(value = value, keyPresent = keyPresent, hintWhenEmpty = hintWhenEmpty)

    Column(modifier = modifier) {
        EnclaveOutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { ApiKeyFieldLabel(label = label, showSavedIndicator = showSavedIndicator) },
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            singleLine = true,
            placeholder = { ApiKeyFieldPlaceholder(showSavedIndicator = showSavedIndicator, keyPresent = keyPresent) },
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                EnclavePasswordVisibilityToggle(
                    visible = passwordVisible,
                    onToggle = { passwordVisible = !passwordVisible },
                    contentDescription = "Toggle key visibility",
                    enabled = enabled,
                )
            },
        )
        if (hintText != null) {
            Text(
                text = hintText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 4.dp, end = 16.dp),
            )
        }
        if (keyPresent && onClearKey != null) {
            TextButton(
                onClick = onClearKey,
                enabled = enabled,
                modifier = Modifier.align(Alignment.End),
            ) {
                Text("Clear Saved Key", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private fun apiKeyHintText(
    value: String,
    keyPresent: Boolean,
    hintWhenEmpty: String?,
): String? =
    when {
        hintWhenEmpty != null && !keyPresent -> hintWhenEmpty
        keyPresent && value.isEmpty() ->
            "The stored key stays encrypted and hidden. Typing here switches back to a new key."
        keyPresent ->
            "You are entering a new key. The previously stored key will be replaced upon saving."
        else -> null
    }

@Composable
private fun ApiKeyFieldLabel(
    label: String,
    showSavedIndicator: Boolean,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label)
        if (showSavedIndicator) {
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = "Key saved",
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun ApiKeyFieldPlaceholder(
    showSavedIndicator: Boolean,
    keyPresent: Boolean,
) {
    when {
        showSavedIndicator -> Text("Saved securely")
        keyPresent -> Text("••••••••••••••••")
    }
}
