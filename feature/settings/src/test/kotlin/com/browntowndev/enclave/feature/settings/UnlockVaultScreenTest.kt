package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.component.vault.VaultUserUiState
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.settings.components.UnlockVaultScreen
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class UnlockVaultScreenTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun unauthenticatedUserSeesPasswordUnlockAndOptionalGoogleSync() {
        composeExtension.setContent {
            EnclaveTheme {
                UnlockVaultScreen(
                    authState = VaultAuthUiState.Unauthenticated,
                    errorMessage = null,
                    onLoginClick = {},
                    onSubmitVaultPassword = { _, _ -> },
                )
            }
        }

        composeExtension.onNodeWithText("Sign in with Google for sync").assertIsDisplayed()
        composeExtension.onNodeWithText("Enclave Password").assertExists()
        composeExtension.onNodeWithText("Unlock").assertExists()
        composeExtension.onNodeWithText("Skip for now").assertDoesNotExist()
    }

    @Test
    fun authenticatedUserStillMustUnlockWithPassword() {
        composeExtension.setContent {
            EnclaveTheme {
                UnlockVaultScreen(
                    authState =
                        VaultAuthUiState.Authenticated(
                            VaultUserUiState(
                                uid = "user-1",
                                displayName = "Ada",
                                email = "ada@example.com",
                                photoUrl = null,
                            ),
                        ),
                    errorMessage = null,
                    onLoginClick = {},
                    onSubmitVaultPassword = { _, _ -> },
                )
            }
        }

        composeExtension.onNodeWithText("Welcome back, Ada").assertIsDisplayed()
        composeExtension.onNodeWithText("Enclave Password").assertExists()
        composeExtension.onNodeWithText("Sign in with Google for sync").assertDoesNotExist()
    }

    @Test
    fun unlockingStateShowsLoadingWhileUnlockingThenReturnsToPasswordForm() {
        var isUnlocking by mutableStateOf(true)

        composeExtension.setContent {
            EnclaveTheme {
                UnlockVaultScreen(
                    authState =
                        VaultAuthUiState.Authenticated(
                            VaultUserUiState(
                                uid = "user-1",
                                displayName = "Ada",
                                email = "ada@example.com",
                                photoUrl = null,
                            ),
                        ),
                    errorMessage = null,
                    isUnlocking = isUnlocking,
                    onLoginClick = {},
                    onSubmitVaultPassword = { _, _ -> },
                )
            }
        }

        composeExtension.onNodeWithText("Signing In...").assertExists()
        composeExtension.onAllNodesWithText("Enclave Password").assertCountEquals(0)

        composeExtension.runOnIdle {
            isUnlocking = false
        }

        composeExtension.onNodeWithText("Signing In...").assertDoesNotExist()
        composeExtension.onNodeWithText("Enclave Password").assertExists()
    }

    @Test
    fun configuredBiometricsShowUseBiometricsActionInsteadOfToggle() {
        composeExtension.setContent {
            EnclaveTheme {
                UnlockVaultScreen(
                    authState =
                        VaultAuthUiState.Authenticated(
                            VaultUserUiState(
                                uid = "user-1",
                                displayName = "Ada",
                                email = "ada@example.com",
                                photoUrl = null,
                            ),
                        ),
                    errorMessage = null,
                    isBiometricUnlockConfigured = true,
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
    fun useBiometricsActionInvokesCallback() {
        var clicked = false
        composeExtension.setContent {
            EnclaveTheme {
                UnlockVaultScreen(
                    authState =
                        VaultAuthUiState.Authenticated(
                            VaultUserUiState(
                                uid = "user-1",
                                displayName = "Ada",
                                email = "ada@example.com",
                                photoUrl = null,
                            ),
                        ),
                    errorMessage = null,
                    isBiometricUnlockConfigured = true,
                    onLoginClick = {},
                    onSubmitVaultPassword = { _, _ -> },
                    onBiometricUnlockClick = { clicked = true },
                )
            }
        }

        composeExtension.onNodeWithTag("use_biometrics_button").performScrollTo().performClick()
        assertTrue(clicked)
    }
}
