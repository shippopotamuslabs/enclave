package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/**
 * Screenshot goldens for the notification small icon (ENC-1343).
 *
 * The glyph renders white-on-dark in the status bar in both modes, so
 * the sample always sits on the dark scheme surface. Sizes step from
 * the true 24dp notification size up to a review size; the silhouette
 * must read at 24dp.
 */
@PreviewTest
@Preview(name = "NotificationIcon Tonal Light", showBackground = true)
@Composable
fun NotificationIconTonalLightPreview() {
    NotificationIconSample()
}

@PreviewTest
@Preview(name = "NotificationIcon Tonal Dark", showBackground = true)
@Composable
fun NotificationIconTonalDarkPreview() {
    NotificationIconSample()
}

@Composable
private fun NotificationIconSample() {
    EnclaveTheme(darkTheme = true) {
        Box(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(16.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_notification),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(24.dp),
                )
                Icon(
                    painter = painterResource(R.drawable.ic_notification),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(48.dp),
                )
                Icon(
                    painter = painterResource(R.drawable.ic_notification),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(96.dp),
                )
            }
        }
    }
}
