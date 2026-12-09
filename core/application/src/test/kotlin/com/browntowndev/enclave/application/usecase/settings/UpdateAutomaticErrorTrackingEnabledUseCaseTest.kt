package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.usecase.FakeSettingsPort
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class UpdateAutomaticErrorTrackingEnabledUseCaseTest {
    private lateinit var fakeRepository: FakeSettingsPort
    private lateinit var useCase: UpdateAutomaticErrorTrackingEnabledUseCase

    @BeforeEach
    fun setup() {
        fakeRepository = FakeSettingsPort()
        useCase = UpdateAutomaticErrorTrackingEnabledUseCase(fakeRepository)
    }

    @Test
    fun `invoke persists automatic error tracking preference`() =
        runTest {
            useCase(true)
            assertTrue(fakeRepository.settingsFlow.first().automaticErrorTrackingEnabled)
        }
}
