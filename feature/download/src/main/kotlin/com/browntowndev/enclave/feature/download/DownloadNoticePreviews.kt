package com.browntowndev.enclave.feature.download

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Preview(name = "Background Notice")
@Composable
private fun PreviewBackgroundNotice() {
    EnclaveTheme {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("With Permission", style = EnclaveThemeAccessor.spec.typography.titleMedium)
            BackgroundNotice(hasPermission = true)
            EnclaveDivider()
            Text("Without Permission", style = EnclaveThemeAccessor.spec.typography.titleMedium)
            BackgroundNotice(hasPermission = false)
        }
    }
}

@Preview(name = "Notification Permission Dialog")
@Composable
private fun PreviewNotificationPermissionDialog() {
    EnclaveTheme {
        NotificationPermissionRationaleDialog(onRequestPermission = {}, onDismiss = {})
    }
}
