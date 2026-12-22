package com.browntowndev.enclave.presentation.security

import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.browntowndev.enclave.application.port.security.BiometricCipherHandle
import kotlinx.coroutines.CompletableDeferred
import javax.crypto.Cipher

/**
 * Shows the biometric prompt. This helper is the single unwrap point for
 * [BiometricCipherHandle]: it alone casts the opaque token back to a live
 * cipher for `BiometricPrompt.CryptoObject` and returns the same handle,
 * now authenticated, to the caller. No other presentation code touches the
 * cipher behind a handle.
 */
class BiometricPromptHelper(
    private val activity: FragmentActivity,
) {
    suspend fun showPrompt(
        title: String,
        subtitle: String,
        cipherHandle: BiometricCipherHandle? = null,
    ): Result<BiometricCipherHandle?> {
        val deferred = CompletableDeferred<Result<BiometricCipherHandle?>>()

        val executor = ContextCompat.getMainExecutor(activity)
        val callback =
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationError(
                    errorCode: Int,
                    errString: CharSequence,
                ) {
                    deferred.complete(Result.failure(Exception("Biometric error: $errString ($errorCode)")))
                }

                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    deferred.complete(Result.success(result.cryptoObject?.let { cipherHandle }))
                }

                override fun onAuthenticationFailed() {
                    // User failed but can try again, don't complete deferred yet unless max attempts reached
                }
            }

        val prompt = BiometricPrompt(activity, executor, callback)
        val info =
            BiometricPrompt.PromptInfo
                .Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setNegativeButtonText("Cancel")
                .setConfirmationRequired(false)
                .build()

        if (cipherHandle != null) {
            val cipher =
                cipherHandle.cipherToken as? Cipher
                    ?: return Result.failure(ClassCastException("BiometricCipherHandle token is not a Cipher"))
            prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
        } else {
            prompt.authenticate(info)
        }

        return deferred.await()
    }
}
