package com.browntowndev.enclave.application.theme

import com.browntowndev.enclave.application.port.repository.ThemePreferencesPort
import com.browntowndev.enclave.domain.theme.ColorMode
import com.browntowndev.enclave.domain.theme.ThemePreferences
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class ObserveThemePreferencesUseCase
    @Inject
    constructor(
        private val repository: ThemePreferencesPort,
    ) {
        operator fun invoke(): Flow<ThemePreferences> = repository.observe()
    }

class SetThemeColorModeUseCase
    @Inject
    constructor(
        private val repository: ThemePreferencesPort,
    ) {
        suspend operator fun invoke(colorMode: ColorMode) = repository.setColorMode(colorMode)
    }
