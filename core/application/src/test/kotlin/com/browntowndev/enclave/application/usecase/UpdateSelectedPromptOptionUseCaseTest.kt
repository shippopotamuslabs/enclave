package com.browntowndev.enclave.application.usecase

import com.browntowndev.enclave.application.usecase.settings.UpdateSelectedPromptOptionUseCase
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.settings.SystemPromptOption
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class UpdateSelectedPromptOptionUseCaseTest {
    private lateinit var fakeRepository: FakeSettingsPort
    private lateinit var updateSelectedPromptOptionUseCase: UpdateSelectedPromptOptionUseCase

    @BeforeEach
    fun setup() {
        fakeRepository = FakeSettingsPort()
        updateSelectedPromptOptionUseCase = UpdateSelectedPromptOptionUseCase(fakeRepository)
    }

    @Test
    fun `invoke updates selected prompt option to CUSTOM`() =
        runTest {
            // When
            updateSelectedPromptOptionUseCase(SystemPromptOption.CUSTOM)

            // Then
            fakeRepository.verifyUpdateSelectedPromptOptionCalled(1, SystemPromptOption.CUSTOM)
        }

    @Test
    fun `invoke updates selected prompt option to CONCISE`() =
        runTest {
            // When
            updateSelectedPromptOptionUseCase(SystemPromptOption.CONCISE)

            // Then
            fakeRepository.verifyUpdateSelectedPromptOptionCalled(1, SystemPromptOption.CONCISE)
        }

    @Test
    fun `invoke updates selected prompt option to FORMAL`() =
        runTest {
            // When
            updateSelectedPromptOptionUseCase(SystemPromptOption.FORMAL)

            // Then
            fakeRepository.verifyUpdateSelectedPromptOptionCalled(1, SystemPromptOption.FORMAL)
        }

    @Test
    fun `invoke updates selected prompt option to RIGOROUS`() =
        runTest {
            // When
            updateSelectedPromptOptionUseCase(SystemPromptOption.RIGOROUS)

            // Then
            fakeRepository.verifyUpdateSelectedPromptOptionCalled(1, SystemPromptOption.RIGOROUS)
        }

    @Test
    fun `invoke can change prompt option multiple times`() =
        runTest {
            // When
            updateSelectedPromptOptionUseCase(SystemPromptOption.CUSTOM)
            updateSelectedPromptOptionUseCase(SystemPromptOption.RIGOROUS)
            updateSelectedPromptOptionUseCase(SystemPromptOption.FORMAL)

            // Then
            fakeRepository.verifyUpdateSelectedPromptOptionCalled(3, SystemPromptOption.FORMAL)
        }

    @Test
    fun `invoke throws exception when repository fails`() =
        runTest {
            // Given
            fakeRepository.shouldThrowOnUpdateSelectedPromptOption = true

            // When/Then
            assertThrows(RuntimeException::class.java) {
                runTest { updateSelectedPromptOptionUseCase(SystemPromptOption.CONCISE) }
            }
        }
}
