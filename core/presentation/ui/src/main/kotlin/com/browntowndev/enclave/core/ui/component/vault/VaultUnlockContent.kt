@file:Suppress("LongMethod", "MagicNumber", "MaxLineLength")

package com.browntowndev.enclave.core.ui.component.vault

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePasswordVisibilityToggle
import com.browntowndev.enclave.core.ui.component.enclave.GoogleSignInButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveToggleRow
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveButtonShadowOffset
import com.browntowndev.enclave.core.ui.component.enclave.enclaveShadowColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Stateless vault-unlock UI body. Contains the full password + biometric-toggle + Google
 * sign-in UI used by both the full-screen `UnlockVaultScreen` and the `VaultReauthBottomSheet`
 * surfaced from Settings. Keeps `Surface` / `Scaffold` chrome to the host so the same body
 * can render fullscreen, inside a sheet, or anywhere else.
 *
 * Renders from the spec in both families (ENC-439): every color, shape,
 * and text style reads `EnclaveThemeAccessor.spec`, except the warning
 * row's `errorContainer`/`onErrorContainer` pair, which stays bridge-fed
 * (no spec role carries it; the ENC-445 settings precedent) — the sole
 * bridge exception, since the password field now renders through
 * `EnclaveOutlinedTextField` (ENC-794 slice B1-b), which carries the same
 * spec-fed `enclaveOutlinedTextFieldColors()` and `extraSmall` shape
 * internally. The two unlocking `LinearProgressIndicator`s stay raw
 * Material: no `Enclave*` linear indicator exists yet (gap recorded in
 * the B1-b PR). This is a
 * trust surface: no glass chrome is added over or behind the credential
 * field (glass law — never haze directly behind body text).
 *
 * The host is responsible for:
 *  - Outer background colour and system-bar / IME insets.
 *  - Wiring the [onSubmitVaultPassword] callback to a ViewModel.
 *
 * @param showGoogleSignInOnUnauth when true and `authState` is unauthenticated/loading/error,
 *   render the "Sign in with Google for sync" button. Set false in contexts where the user
 *   is guaranteed signed in (e.g. settings re-auth).
 * @param showBiometricToggle when true, render the biometric opt-in switch. Bottom-sheet
 *   re-auth flows hide this since biometric enrollment happens at first unlock only.
 * @param initialBiometricEnabled when true, biometrics are already enrolled: show a
 *   [onBiometricUnlockClick] action instead of the opt-in toggle.
 * @param onBiometricUnlockClick invoked when the user taps "Use Biometrics" on an enrolled device.
 */
@Composable
fun VaultUnlockContent(
    authState: VaultAuthUiState,
    errorMessage: String?,
    isUnlocking: Boolean = false,
    isVaultLocked: Boolean = true,
    isBiometricEnrollmentPending: Boolean = false,
    showGoogleSignInOnUnauth: Boolean = true,
    showBiometricToggle: Boolean = true,
    initialBiometricEnabled: Boolean = false,
    onLoginClick: () -> Unit,
    onSubmitVaultPassword: (password: String, enableBiometric: Boolean) -> Unit,
    onBiometricUnlockClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    unlockSyncProgress: Float? = null,
    unlockSyncStatus: String? = null,
) {
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    // Keyed remember: when the host reports biometric material exists (or not), reset local
    // toggle state. Plain `remember { mutableStateOf(initial) }` only used the first value and
    // stayed stale after AnimatedContent / unlocking transitions or prop corrections.
    var enableBiometric by remember(initialBiometricEnabled) { mutableStateOf(initialBiometricEnabled) }
    val showUnlockingUi =
        rememberUnlockingUiVisible(
            isUnlocking = isUnlocking,
            isVaultLocked = isVaultLocked,
            isBiometricEnrollmentPending = isBiometricEnrollmentPending,
            errorMessage = errorMessage,
        )

    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        when (authState) {
            is VaultAuthUiState.Authenticated -> VaultAuthenticatedHeader(user = authState.user)
            VaultAuthUiState.Unauthenticated, VaultAuthUiState.Loading, is VaultAuthUiState.Error ->
                VaultUnlockHeader(
                    authErrorMessage = (authState as? VaultAuthUiState.Error)?.message,
                    isLoading = authState is VaultAuthUiState.Loading,
                    showGoogleSignIn = showGoogleSignInOnUnauth && !showUnlockingUi,
                    onLoginClick = onLoginClick,
                )
        }

        Spacer(modifier = Modifier.height(32.dp))

        AnimatedContent(
            targetState = showUnlockingUi,
            transitionSpec = { fadeIn().togetherWith(fadeOut()) },
            label = "vault_unlocking_transition",
        ) { targetIsUnlocking ->
            if (targetIsUnlocking) {
                VaultUnlockingBody(
                    unlockSyncStatus = unlockSyncStatus,
                    errorMessage = errorMessage,
                    unlockSyncProgress = unlockSyncProgress,
                )
            } else {
                VaultPasswordFormBody(
                    vaultPasswordFormBodyArgs = VaultPasswordFormBodyArgs(
                        password = password,
                        onPasswordChange = { password = it },
                        passwordVisible = passwordVisible,
                        onPasswordVisibleChange = { passwordVisible = it },
                        enableBiometric = enableBiometric,
                        onEnableBiometricChange = { enableBiometric = it },
                        showBiometricToggle = showBiometricToggle,
                        initialBiometricEnabled = initialBiometricEnabled,
                        onBiometricUnlockClick = onBiometricUnlockClick,
                        errorMessage = errorMessage,
                        onSubmitVaultPassword = onSubmitVaultPassword,
                    ),
                )
            }
        }
    }
}


@Composable
private fun VaultAuthenticatedHeader(user: VaultUserUiState) {
    val spec = EnclaveThemeAccessor.spec
    val colors = spec.colors
    if (user.photoUrl != null) {
        AsyncImage(
            model = user.photoUrl,
            contentDescription = "Profile picture",
            modifier =
                Modifier
                    .size(80.dp)
                    .clip(spec.shapes.panel)
                    .border(
                        spec.surfacePolicy.outlinedBorderWidth,
                        enclaveBorderColor(),
                        spec.shapes.panel,
                    ),
        )
    } else {
        VaultAccountTile()
    }
    Spacer(modifier = Modifier.height(16.dp))
    Text(
        text = "Welcome back, ${user.displayName ?: "User"}",
        style = spec.typography.titleLarge.copy(letterSpacing = 0.5.sp),
        fontWeight = FontWeight.Bold,
        color = colors.textPrimary,
    )
    user.email?.let { email ->
        Text(
            text = email,
            style = spec.typography.bodyMedium,
            color = colors.textMuted,
        )
    }
}

@Composable
private fun VaultUnlockHeader(
    authErrorMessage: String?,
    isLoading: Boolean,
    showGoogleSignIn: Boolean,
    onLoginClick: () -> Unit,
) {
    val spec = EnclaveThemeAccessor.spec
    val colors = spec.colors
    VaultAccountTile()
    Spacer(modifier = Modifier.height(24.dp))
    Text(
        text = "Unlock Enclave",
        style = spec.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
        color = colors.textPrimary,
    )
    Spacer(modifier = Modifier.height(12.dp))
    Text(
        text = "Enter your Enclave password to decrypt local data. Google sign-in is optional and enables cloud sync.",
        style = spec.typography.bodyMedium,
        textAlign = TextAlign.Center,
        color = colors.textMuted,
    )

    if (authErrorMessage != null) {
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = authErrorMessage,
            style = spec.typography.bodySmall,
            color = colors.error,
            textAlign = TextAlign.Center,
        )
    }

    AnimatedVisibility(
        visible = showGoogleSignIn,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        Column {
            Spacer(modifier = Modifier.height(48.dp))
            GoogleSignInButton(
                onClick = onLoginClick,
                enabled = !isLoading,
                text = if (isLoading) "Signing in..." else "Sign in with Google for sync",
            )
        }
    }
}

@Composable
private fun VaultUnlockingBody(
    unlockSyncStatus: String?,
    errorMessage: String?,
    unlockSyncProgress: Float?,
) {
    val spec = EnclaveThemeAccessor.spec
    val colors = spec.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 48.dp),
    ) {
        VaultLockTile(contentDescription = "Signing in")
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = unlockSyncStatus ?: "Signing In...",
            style = spec.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = colors.textMuted,
            modifier = Modifier.testTag("unlock_sync_status_text"),
        )
        Spacer(modifier = Modifier.height(16.dp))
        if (errorMessage != null) {
            Text(
                text = errorMessage,
                style = spec.typography.bodySmall,
                color = colors.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("unlock_sync_error_text"),
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
        if (unlockSyncProgress != null) {
            val progressValue = unlockSyncProgress
            LinearProgressIndicator(
                progress = { progressValue },
                color = colors.accent,
                trackColor = colors.surfaceSunken,
                strokeCap = StrokeCap.Butt,
                gapSize = 0.dp,
                drawStopIndicator = {},
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(spec.shapes.panel)
                        .testTag("unlock_sync_progress_indicator"),
            )
        } else {
            LinearProgressIndicator(
                color = colors.accent,
                trackColor = colors.surfaceSunken,
                strokeCap = StrokeCap.Butt,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(spec.shapes.panel)
                        .testTag("unlock_sync_progress_indicator_indeterminate"),
            )
        }
    }
}

private data class VaultPasswordFormBodyArgs(
    val password: String,
    val onPasswordChange: (String) -> Unit,
    val passwordVisible: Boolean,
    val onPasswordVisibleChange: (Boolean) -> Unit,
    val enableBiometric: Boolean,
    val onEnableBiometricChange: (Boolean) -> Unit,
    val showBiometricToggle: Boolean,
    val initialBiometricEnabled: Boolean,
    val onBiometricUnlockClick: (() -> Unit)?,
    val errorMessage: String?,
    val onSubmitVaultPassword: (password: String, enableBiometric: Boolean) -> Unit,
)

@Composable
private fun VaultPasswordFormBody(
    vaultPasswordFormBodyArgs: VaultPasswordFormBodyArgs,
) {
    val spec = EnclaveThemeAccessor.spec
    val colors = spec.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth(),
    ) {
        VaultLockTile(contentDescription = "Vault Lock")
        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Unlock Your Vault",
            style = spec.typography.headlineSmall.copy(letterSpacing = 0.5.sp),
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
        )
        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Your password protects the local vault key.",
            style = spec.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = colors.textMuted,
        )
        Spacer(modifier = Modifier.height(24.dp))

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .enclaveSurface(
                        backgroundColor = MaterialTheme.colorScheme.errorContainer,
                        borderColor = colors.error,
                        withShadow = false,
                    ).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = colors.error,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = "Store your password in a secure place. Enclave does not store your password and it cannot be recovered if lost.",
                style = spec.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
        Spacer(modifier = Modifier.height(24.dp))

        VaultPasswordField(
            vaultPasswordFieldArgs = VaultPasswordFieldArgs(
                password = vaultPasswordFormBodyArgs.password,
                onPasswordChange = vaultPasswordFormBodyArgs.onPasswordChange,
                passwordVisible = vaultPasswordFormBodyArgs.passwordVisible,
                onPasswordVisibleChange = vaultPasswordFormBodyArgs.onPasswordVisibleChange,
                enableBiometric = vaultPasswordFormBodyArgs.enableBiometric,
                errorMessage = vaultPasswordFormBodyArgs.errorMessage,
                onSubmitVaultPassword = vaultPasswordFormBodyArgs.onSubmitVaultPassword,
            ),
        )

        VaultBiometricSection(
            showBiometricToggle = vaultPasswordFormBodyArgs.showBiometricToggle,
            initialBiometricEnabled = vaultPasswordFormBodyArgs.initialBiometricEnabled,
            onBiometricUnlockClick = vaultPasswordFormBodyArgs.onBiometricUnlockClick,
            enableBiometric = vaultPasswordFormBodyArgs.enableBiometric,
            onEnableBiometricChange = vaultPasswordFormBodyArgs.onEnableBiometricChange,
        )

        Spacer(modifier = Modifier.height(16.dp))

        EnclavePrimaryButton(
            text = "Unlock",
            onClick =
                { vaultPasswordFormBodyArgs
                    .onSubmitVaultPassword(vaultPasswordFormBodyArgs
                    
                    
                    .password, vaultPasswordFormBodyArgs
                    .enableBiometric) },
            enabled = vaultPasswordFormBodyArgs.password.isNotBlank(),
            withShadow = true,
        )
    }
}


private data class VaultPasswordFieldArgs(
    val password: String,
    val onPasswordChange: (String) -> Unit,
    val passwordVisible: Boolean,
    val onPasswordVisibleChange: (Boolean) -> Unit,
    val enableBiometric: Boolean,
    val errorMessage: String?,
    val onSubmitVaultPassword: (password: String, enableBiometric: Boolean) -> Unit,
)

@Composable
private fun VaultPasswordField(
    vaultPasswordFieldArgs: VaultPasswordFieldArgs,
) {
    EnclaveOutlinedTextField(
        value = vaultPasswordFieldArgs.password,
        onValueChange = vaultPasswordFieldArgs.onPasswordChange,
        label = { Text("Enclave Password") },
        visualTransformation = vaultPasswordTransformation(vaultPasswordFieldArgs.passwordVisible),
        trailingIcon = {
            EnclavePasswordVisibilityToggle(
                visible = vaultPasswordFieldArgs.passwordVisible,
                onToggle = { vaultPasswordFieldArgs.onPasswordVisibleChange(!vaultPasswordFieldArgs.passwordVisible) },
                contentDescription = vaultPasswordVisibilityDescription(vaultPasswordFieldArgs.passwordVisible),
            )
        },
        keyboardOptions =
            KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
        keyboardActions =
            KeyboardActions(
                onDone = {
                    if (vaultPasswordFieldArgs.password.isNotBlank()) {
                        vaultPasswordFieldArgs.onSubmitVaultPassword(vaultPasswordFieldArgs.password, vaultPasswordFieldArgs
                            .enableBiometric)
                    }
                },
            ),
        isError = vaultPasswordFieldArgs.errorMessage != null,
        supportingText =
            if (vaultPasswordFieldArgs.errorMessage != null) {
                { Text(vaultPasswordFieldArgs.errorMessage) }
            } else {
                null
            },
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun vaultPasswordTransformation(
    passwordVisible: Boolean,
): androidx.compose.ui.text.input.VisualTransformation =
    if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation()

private fun vaultPasswordVisibilityDescription(passwordVisible: Boolean): String =
    if (passwordVisible) "Hide password" else "Show password"

@Composable
private fun VaultBiometricSection(
    showBiometricToggle: Boolean,
    initialBiometricEnabled: Boolean,
    onBiometricUnlockClick: (() -> Unit)?,
    enableBiometric: Boolean,
    onEnableBiometricChange: (Boolean) -> Unit,
) {
    if (showBiometricToggle) {
        Spacer(modifier = Modifier.height(16.dp))

        if (initialBiometricEnabled && onBiometricUnlockClick != null) {
            VaultUseBiometricsButton(onBiometricUnlockClick = onBiometricUnlockClick)
        } else {
            EnclaveToggleRow(
                title = "Biometric Unlock",
                subtitle = "Use fingerprint next time",
                checked = enableBiometric,
                onCheckedChange = onEnableBiometricChange,
                icon = Icons.Default.Fingerprint,
            )
        }
    }
}

@Composable
private fun VaultUseBiometricsButton(onBiometricUnlockClick: () -> Unit) {
    val colors = EnclaveThemeAccessor.spec.colors
    EnclavePrimaryButton(
        text = "Use Biometrics",
        onClick = onBiometricUnlockClick,
        icon = Icons.Default.Fingerprint,
        backgroundColor = colors.surfaceBase,
        contentColor = colors.accent,
        modifier = Modifier.testTag("use_biometrics_button"),
    )
}

@Composable
private fun rememberUnlockingUiVisible(
    isUnlocking: Boolean,
    isVaultLocked: Boolean,
    isBiometricEnrollmentPending: Boolean,
    errorMessage: String?,
): Boolean {
    var unlockUiLatched by remember { mutableStateOf(false) }

    // Synchronous latch: inline assignment runs in the same composition frame so there is no
    // async gap where isUnlocking can flip back to false before the latch is set (which was
    // the cause of the brief flicker back to the form after biometric/password unlock).
    if (isUnlocking && !unlockUiLatched) unlockUiLatched = true
    when {
        errorMessage != null && unlockUiLatched -> unlockUiLatched = false
        !isUnlocking && isBiometricEnrollmentPending && unlockUiLatched -> unlockUiLatched = false
        shouldReleaseUnlockLatch(isUnlocking, isVaultLocked, isBiometricEnrollmentPending, unlockUiLatched) -> {
            unlockUiLatched = false
        }
    }

    return isUnlocking || unlockUiLatched
}

private fun shouldReleaseUnlockLatch(
    isUnlocking: Boolean,
    isVaultLocked: Boolean,
    isBiometricEnrollmentPending: Boolean,
    unlockUiLatched: Boolean,
): Boolean =
    !isUnlocking && isVaultLocked && !isBiometricEnrollmentPending && unlockUiLatched

/** 80.dp sunken AccountCircle tile shared by the photo fallback and the unlock header. */
@Composable
private fun VaultAccountTile() {
    val colors = EnclaveThemeAccessor.spec.colors
    Box(
        modifier =
            Modifier
                .size(80.dp)
                .enclaveSurface(
                    backgroundColor = colors.surfaceSunken,
                    borderColor = enclaveBorderColor(),
                ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.AccountCircle,
            contentDescription = null,
            modifier = Modifier.size(52.dp),
            tint = colors.textMuted,
        )
    }
}

/** 64.dp accent shadowed Lock tile shared by the locked and unlocking states. */
@Composable
private fun VaultLockTile(contentDescription: String) {
    val colors = EnclaveThemeAccessor.spec.colors
    Box(
        modifier =
            Modifier
                .size(64.dp)
                .enclaveSurface(
                    backgroundColor = colors.accent,
                    borderColor = enclaveBorderColor(),
                    withShadow = true,
                    shadowColor = enclaveShadowColor(),
                    shadowOffset = enclaveButtonShadowOffset(),
                ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.Lock,
            contentDescription = contentDescription,
            tint = colors.onAccent,
            modifier = Modifier.size(32.dp),
        )
    }
}
