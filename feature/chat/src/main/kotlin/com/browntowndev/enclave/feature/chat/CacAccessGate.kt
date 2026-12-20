package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Paywall and access-check chrome shared by CAC routes. */
@Composable
internal fun CacAccessGate(
    access: CacAccessUi,
    title: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    when (access) {
        CacAccessUi.Paywall -> CacPaywallDialog(onDismiss = onBack)
        CacAccessUi.Hidden ->
            Scaffold(
                topBar = {
                    EnclaveBackScreenHeader(
                        title = title,
                        onBackClick = onBack,
                    )
                },
            ) { innerPadding ->
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(ShippopotamusSpacing.s16),
                ) {
                    Text(text = stringResource(R.string.cac_access_loading))
                }
            }
        CacAccessUi.Live -> content()
    }
}

@Preview(showBackground = true, name = "CAC access gate — light")
@Composable
private fun CacAccessGateLightPreview() {
    EnclaveTheme(darkTheme = false) {
        CacAccessGate(
            access = CacAccessUi.Hidden,
            title = "Workbench",
            onBack = {},
            content = {},
        )
    }
}

@Preview(showBackground = true, name = "CAC access gate — dark")
@Composable
private fun CacAccessGateDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        CacAccessGate(
            access = CacAccessUi.Hidden,
            title = "Workbench",
            onBack = {},
            content = {},
        )
    }
}
