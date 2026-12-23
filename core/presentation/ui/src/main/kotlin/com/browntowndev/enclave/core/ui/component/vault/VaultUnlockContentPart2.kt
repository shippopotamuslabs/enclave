package com.browntowndev.enclave.core.ui.component.vault

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveButtonShadowOffset
import com.browntowndev.enclave.core.ui.component.enclave.enclaveShadowColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun rememberUnlockingUiVisible(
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
internal fun VaultAccountTile() {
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
internal fun VaultLockTile(contentDescription: String) {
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
