package com.browntowndev.enclave.core.ui.component.vault

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class VaultUnlockContentTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    private val authenticatedUser =
        VaultAuthUiState.Authenticated(
            VaultUserUiState(
                uid = "user-1",
                displayName = "Ada",
                email = "ada@example.com",
                photoUrl = null,
            ),
        )

    @Test
    fun unlockingLatchReleasesWhenVaultStaysLockedAfterUnlockWork() {
        composeExtension.setContent {
            EnclaveTheme {
                VaultUnlockContent(
                    authState = authenticatedUser,
                    errorMessage = null,
                    isUnlocking = false,
                    isVaultLocked = true,
                    showGoogleSignInOnUnauth = false,
                    showBiometricToggle = true,
                    onLoginClick = {},
                    onSubmitVaultPassword = { _, _ -> },
                )
            }
        }

        composeExtension.onNodeWithText("Signing In...").assertDoesNotExist()
        composeExtension.onNodeWithText("Enclave Password").assertExists()
    }

    @Test
    fun configuredBiometricsShowUseBiometricsActionInsteadOfToggle() {
        composeExtension.setContent {
            EnclaveTheme {
                VaultUnlockContent(
                    authState = authenticatedUser,
                    errorMessage = null,
                    showGoogleSignInOnUnauth = false,
                    showBiometricToggle = true,
                    initialBiometricEnabled = true,
                    onLoginClick = {},
                    onSubmitVaultPassword = { _, _ -> },
                    onBiometricUnlockClick = {},
                )
            }
        }

        composeExtension.onNodeWithText("Use Biometrics").assertExists()
        composeExtension.onAllNodesWithText("Biometric Unlock").assertCountEquals(0)
        composeExtension.onNode(isToggleable()).assertDoesNotExist()
    }

    @Test
    fun biometricToggleStartsOffWhenBiometricsNotYetConfigured() {
        var initial by mutableStateOf(false)
        composeExtension.setContent {
            EnclaveTheme {
                VaultUnlockContent(
                    authState = authenticatedUser,
                    errorMessage = null,
                    showGoogleSignInOnUnauth = false,
                    showBiometricToggle = true,
                    initialBiometricEnabled = initial,
                    onLoginClick = {},
                    onSubmitVaultPassword = { _, _ -> },
                )
            }
        }

        composeExtension.onNodeWithText("Biometric Unlock").assertExists()
        composeExtension.onNode(isToggleable()).assertIsOff()
    }

    @Test
    fun biometricToggleResyncsWhenInitialBiometricEnabledChangesToFalse() {
        var initial by mutableStateOf(true)
        composeExtension.setContent {
            EnclaveTheme {
                VaultUnlockContent(
                    authState = authenticatedUser,
                    errorMessage = null,
                    showGoogleSignInOnUnauth = false,
                    showBiometricToggle = true,
                    initialBiometricEnabled = initial,
                    onLoginClick = {},
                    onSubmitVaultPassword = { _, _ -> },
                    onBiometricUnlockClick = if (initial) ({}) else null,
                )
            }
        }

        composeExtension.onNodeWithText("Use Biometrics").assertExists()

        composeExtension.runOnIdle { initial = false }
        composeExtension.onNodeWithText("Biometric Unlock").assertExists()
        composeExtension.onNode(isToggleable()).assertIsOff()
    }

    @Test
    fun biometricEnrollmentPendingReleasesUnlockingLatchAndShowsPasswordForm() {
        composeExtension.setContent {
            EnclaveTheme {
                VaultUnlockContent(
                    authState = authenticatedUser,
                    errorMessage = null,
                    isUnlocking = false,
                    isBiometricEnrollmentPending = true,
                    showGoogleSignInOnUnauth = false,
                    showBiometricToggle = true,
                    onLoginClick = {},
                    onSubmitVaultPassword = { _, _ -> },
                )
            }
        }

        composeExtension.onNodeWithText("Signing In...").assertDoesNotExist()
        composeExtension.onNodeWithText("Enclave Password").assertExists()
    }

    @Test
    fun decryptionErrorResetsUnlockingStateAndShowsError() {
        var isUnlocking by mutableStateOf(true)
        var errorMessage by mutableStateOf<String?>(null)

        composeExtension.setContent {
            EnclaveTheme {
                VaultUnlockContent(
                    authState = authenticatedUser,
                    errorMessage = errorMessage,
                    isUnlocking = isUnlocking,
                    showGoogleSignInOnUnauth = false,
                    showBiometricToggle = true,
                    onLoginClick = {},
                    onSubmitVaultPassword = { _, _ -> },
                )
            }
        }

        // Initially in unlocking state (Signing In... or similar is visible)
        composeExtension.onNodeWithTag("unlock_sync_status_text").assertExists()

        // Decryption fails: set error message and clear unlocking flag
        composeExtension.runOnIdle {
            isUnlocking = false
            errorMessage = "Decryption failed: Incorrect password"
        }

        // Latch should release and the error message should be displayed along with password fields
        composeExtension.onNodeWithText("Decryption failed: Incorrect password").assertExists()
        composeExtension.onNodeWithText("Enclave Password").assertExists()
    }
}
