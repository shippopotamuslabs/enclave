package com.browntowndev.enclave.core.ui.component.vault

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onNodeWithText
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class VaultReauthBottomSheetTest {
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
    fun bottomSheetShowsPasswordFieldButHidesGoogleSignIn() {
        composeExtension.setContent {
            EnclaveTheme {
                VaultReauthBottomSheet(
                    authState = authenticatedUser,
                    errorMessage = null,
                    isUnlocking = false,
                    showConfirmDialog = false,
                    isReconciling = false,
                    onSubmitVaultPassword = {},
                    onConfirmAdoptCloud = {},
                    onCancelReconciliation = {},
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithText("Welcome back, Ada").assertExists()
        composeExtension.onNodeWithText("Enclave Password").assertExists()
        composeExtension.onNodeWithText("Unlock").assertExists()
        composeExtension.onNodeWithText("Sign in with Google for sync").assertDoesNotExist()
    }

    @Test
    fun bottomSheetHidesBiometricToggle() {
        composeExtension.setContent {
            EnclaveTheme {
                VaultReauthBottomSheet(
                    authState = authenticatedUser,
                    errorMessage = null,
                    isUnlocking = false,
                    showConfirmDialog = false,
                    isReconciling = false,
                    onSubmitVaultPassword = {},
                    onConfirmAdoptCloud = {},
                    onCancelReconciliation = {},
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithText("Biometric Unlock").assertDoesNotExist()
    }

    @Test
    fun bottomSheetSurfacesInlineErrorMessage() {
        composeExtension.setContent {
            EnclaveTheme {
                VaultReauthBottomSheet(
                    authState = authenticatedUser,
                    errorMessage = "Incorrect Vault Password",
                    isUnlocking = false,
                    showConfirmDialog = false,
                    isReconciling = false,
                    onSubmitVaultPassword = {},
                    onConfirmAdoptCloud = {},
                    onCancelReconciliation = {},
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithText("Incorrect Vault Password").assertExists()
    }

    @Test
    fun confirmDialogOverlaysSheetAndShowsReplaceLocalLabel() {
        composeExtension.setContent {
            EnclaveTheme {
                VaultReauthBottomSheet(
                    authState = authenticatedUser,
                    errorMessage = null,
                    isUnlocking = false,
                    showConfirmDialog = true,
                    isReconciling = false,
                    onSubmitVaultPassword = {},
                    onConfirmAdoptCloud = {},
                    onCancelReconciliation = {},
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithText("Replace local data with cloud?").assertIsDisplayed()
        composeExtension.onNodeWithText("Replace local").assertIsDisplayed()
        composeExtension.onNodeWithText("Cancel").assertIsDisplayed()
    }

    @Test
    fun confirmDialogShowsReplacingSpinnerWhileReconciling() {
        composeExtension.setContent {
            EnclaveTheme {
                VaultReauthBottomSheet(
                    authState = authenticatedUser,
                    errorMessage = null,
                    isUnlocking = false,
                    showConfirmDialog = true,
                    isReconciling = true,
                    onSubmitVaultPassword = {},
                    onConfirmAdoptCloud = {},
                    onCancelReconciliation = {},
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithText("  Replacing...").assertIsDisplayed()
        composeExtension.onNodeWithText("Replace local").assertIsNotDisplayed()
    }
}
