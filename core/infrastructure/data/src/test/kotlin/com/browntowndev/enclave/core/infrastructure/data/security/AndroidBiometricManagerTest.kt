package com.browntowndev.enclave.core.infrastructure.data.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class AndroidBiometricManagerTest {
    private lateinit var context: Context
    private lateinit var subject: AndroidBiometricManager

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context
            .getSharedPreferences("biometric_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        subject = AndroidBiometricManager(context)
    }

    @Test
    fun clearSecureValue_removesDataAndIv() {
        val prefs = context.getSharedPreferences("biometric_prefs", Context.MODE_PRIVATE)
        prefs
            .edit()
            .putString("k_data", "enc")
            .putString("k_iv", "iv")
            .commit()
        subject.clearSecureValue("k")
        assertNull(prefs.getString("k_data", null))
        assertNull(prefs.getString("k_iv", null))
    }
}
