package com.browntowndev.enclave.core.ui.component.vault

import androidx.compose.ui.test.assertIsDisplayed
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
class VaultUnlockContentTddRedTest {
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
    fun `SCENARIO-18 LinearProgressIndicator renders with visual purity and correct test tags`() {
        composeExtension.setContent {
            EnclaveTheme {
                VaultUnlockContent(
                    authState = authenticatedUser,
                    errorMessage = null,
                    isUnlocking = true,
                    showGoogleSignInOnUnauth = false,
                    showBiometricToggle = false,
                    onLoginClick = {},
                    onSubmitVaultPassword = { _, _ -> },
                    unlockSyncProgress = 0.75f,
                    unlockSyncStatus = "Syncing updates...",
                )
            }
        }

        // Progress indicator with determinate progress should be shown
        composeExtension.onNodeWithTag("unlock_sync_progress_indicator").assertExists()
        // Status text should be displayed
        composeExtension.onNodeWithText("Syncing updates...").assertIsDisplayed()
        // Indeterminate indicator should NOT be shown when progress is known
        composeExtension.onNodeWithTag("unlock_sync_progress_indicator_indeterminate").assertDoesNotExist()
    }

    @Test
    fun `SCENARIO-18b Indeterminate indicator renders when progress fraction is null`() {
        composeExtension.setContent {
            EnclaveTheme {
                VaultUnlockContent(
                    authState = authenticatedUser,
                    errorMessage = null,
                    isUnlocking = true,
                    showGoogleSignInOnUnauth = false,
                    showBiometricToggle = false,
                    onLoginClick = {},
                    onSubmitVaultPassword = { _, _ -> },
                    unlockSyncProgress = null, // indeterminate
                    unlockSyncStatus = "Checking for updates...",
                )
            }
        }

        // Indeterminate progress indicator should be shown
        composeExtension.onNodeWithTag("unlock_sync_progress_indicator_indeterminate").assertExists()
        // Determinate indicator should NOT be shown when progress is unknown
        composeExtension.onNodeWithTag("unlock_sync_progress_indicator").assertDoesNotExist()
        // Status text should show the status message
        composeExtension.onNodeWithText("Checking for updates...").assertIsDisplayed()
    }

    @Test
    fun `SCENARIO-18c Progress indicator is hidden when not unlocking`() {
        composeExtension.setContent {
            EnclaveTheme {
                VaultUnlockContent(
                    authState = authenticatedUser,
                    errorMessage = null,
                    isUnlocking = false,
                    showGoogleSignInOnUnauth = false,
                    showBiometricToggle = false,
                    onLoginClick = {},
                    onSubmitVaultPassword = { _, _ -> },
                    unlockSyncProgress = 0.5f,
                    unlockSyncStatus = "Syncing...",
                )
            }
        }

        // No progress indicators should be shown when not unlocking
        composeExtension.onNodeWithTag("unlock_sync_progress_indicator").assertDoesNotExist()
        composeExtension.onNodeWithTag("unlock_sync_progress_indicator_indeterminate").assertDoesNotExist()
    }
}
