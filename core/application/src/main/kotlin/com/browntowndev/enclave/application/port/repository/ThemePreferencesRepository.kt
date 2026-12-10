package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.theme.ThemePreferences

import com.browntowndev.enclave.domain.theme.ThemeFamily

import com.browntowndev.enclave.domain.theme.ColorMode

import kotlinx.coroutines.flow.Flow

interface ThemePreferencesRepository {
    fun observe(): Flow<ThemePreferences>

    suspend fun setFamily(family: ThemeFamily)

    suspend fun setColorMode(colorMode: ColorMode)
}
