package com.browntowndev.enclave.presentation

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.component.vault.VaultMismatchConfirmDialog
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.download.DownloadPlanRefresher
import com.browntowndev.enclave.presentation.navigation.EnclaveNavGraphArgs
import com.browntowndev.enclave.presentation.navigation.Routes
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : androidx.fragment.app.FragmentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private val appViewModel: EnclaveAppViewModel by viewModels()

    private var latestIntent by mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        latestIntent = intent

        // Gatekeeper: Keeps the native splash screen visible while state is Loading
        splashScreen.setKeepOnScreenCondition {
            viewModel.startupState.value is AppStartupState.Loading
        }

        setContent {
            val themeState by appViewModel.uiState.collectAsStateWithLifecycle()
            val theme = themeState.theme
            val state by viewModel.startupState.collectAsStateWithLifecycle()

            EnclaveTheme(
                darkTheme = theme.darkTheme,
                dynamicColor = theme.dynamicColor,
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(EnclaveThemeAccessor.colors.surfaceBase),
                ) {
                    StartupContent(state = state)
                }
            }
        }
    }

    @Composable
    private fun StartupContent(state: AppStartupState) {
        when (val currentState = state) {
            is AppStartupState.Loading -> {
                // Placeholder while splash screen transition completes
                Box(modifier = Modifier.Companion.fillMaxSize())
            }
            is AppStartupState.Ready -> {
                if (currentState.isVaultLocked) {
                    VaultLockedContent(
                        errorMessage = currentState.vaultErrorMessage,
                        onRetryClick = { viewModel.unlockVault() },
                        onSignInClick =
                            if (
                                currentState.authState !is VaultAuthUiState.Authenticated &&
                                !currentState.pendingAccountSwitchWipe
                            ) {
                                { viewModel.loginWithGoogle() }
                            } else {
                                null
                            },
                    )
                } else {
                    VaultUnlockedContent(currentState)
                }
                // The wipe confirmation must stay reachable while locked: a UID change
                // locks the vault and raises the wipe flag in the same state update.
                if (currentState.pendingAccountSwitchWipe) {
                    VaultMismatchConfirmDialog(
                        isWipeInProgress = currentState.isUnlocking,
                        onConfirm = { viewModel.confirmAccountSwitchWipe() },
                        onCancel = { viewModel.cancelAccountSwitchWipe() },
                        localDataMayBeDeleted = currentState.localDataMayBeDeleted,
                    )
                }
            }
        }
    }

    @Composable
    private fun VaultUnlockedContent(currentState: AppStartupState.Ready) {
        // App renders only after initialRoute is verified and vault is unlocked
        EnclaveApp(
            navArgs =
                EnclaveNavGraphArgs(
                    startDestination = currentState.initialRoute,
                    modelsResult = currentState.modelsResult,
                    errorMessage = currentState.initializationError,
                    hasProvidedDefault = currentState.hasProvidedDefault,
                    refreshDownloadPlan =
                        DownloadPlanRefresher {
                            viewModel.refreshDownloadModels()
                        },
                    isSharedChatImportAllowed = Routes.isSharedChatDeepLinkAllowed(currentState.initialRoute),
                ),
            navigationIntent = latestIntent,
            updateNotice =
                EnclaveAppUpdateNotice(
                    availableVersionName = currentState.availableVersionName,
                    downloadUrl = currentState.updateDownloadUrl,
                    onDownloadClick = { downloadUrl ->
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)))
                    },
                    onDismissed = { viewModel.dismissAppUpdate() },
                ),
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        latestIntent = intent
    }
}

/**
 * Locked pane (ENC-1369): the device key is unavailable, so the app shows no content.
 * The user can retry the unlock or, when signed out with no adoption pending, sign in.
 */
@Composable
fun VaultLockedContent(
    errorMessage: String?,
    onRetryClick: () -> Unit,
    onSignInClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding, vertical = ShippopotamusSpacing.s24),
        contentAlignment = Alignment.Center,
    ) {
        EnclavePanel(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(ShippopotamusSpacing.s16)) {
                Text(
                    text = errorMessage ?: "The vault is locked.",
                    style = EnclaveThemeAccessor.spec.typography.titleMedium,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
                Text(
                    text =
                        "Your data is still on this device, but it is not shown. " +
                            "Tap Try again to open it.",
                    style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
                Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
                EnclavePrimaryButton(text = "Try again", onClick = onRetryClick)
                if (onSignInClick != null) {
                    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
                    EnclaveTextButton(text = "Sign in", onClick = onSignInClick)
                }
            }
        }
    }
}

@Preview(name = "Vault Locked Tonal Light", showBackground = true)
@Composable
private fun VaultLockedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        VaultLockedContent(
            errorMessage = "The device key is unavailable. Your data is not shown.",
            onRetryClick = {},
            onSignInClick = {},
        )
    }
}

@Preview(name = "Vault Locked Tonal Dark", showBackground = true)
@Composable
private fun VaultLockedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        VaultLockedContent(
            errorMessage = "The device key is unavailable. Your data is not shown.",
            onRetryClick = {},
            onSignInClick = {},
        )
    }
}

@Preview(name = "Vault Locked No Error Tonal Light", showBackground = true)
@Composable
private fun VaultLockedNoErrorTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        VaultLockedContent(errorMessage = null, onRetryClick = {}, onSignInClick = null)
    }
}

@Preview(name = "Vault Locked No Error Tonal Dark", showBackground = true)
@Composable
private fun VaultLockedNoErrorTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        VaultLockedContent(errorMessage = null, onRetryClick = {}, onSignInClick = {})
    }
}

