package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.theme.ColorMode
import com.browntowndev.enclave.domain.theme.ThemePreferences
import kotlinx.coroutines.flow.Flow

interface ThemePreferencesPort {
    fun observe(): Flow<ThemePreferences>

    suspend fun setColorMode(colorMode: ColorMode)
}
