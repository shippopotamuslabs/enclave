package com.browntowndev.enclave.core.infrastructure.data.security

import android.content.Context
import com.browntowndev.enclave.application.port.security.BiometricPort
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidBiometricManager
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : BiometricPort {
        private val sharedPrefs = context.getSharedPreferences("biometric_prefs", Context.MODE_PRIVATE)

        override fun clearSecureValue(key: String) {
            DebugLog.i(TAG, "clearSecureValue: key=$key")
            sharedPrefs
                .edit()
                .remove("${key}_data")
                .remove("${key}_iv")
                .apply()
        }

        private companion object {
            private const val TAG = "BiometricManager"
        }
    }
