package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ForbiddenMultiplePublicStateFlowsInViewModelTest {
    private fun findings(
        relativePath: String,
        code: String,
    ): Int = countFindings(ForbiddenMultiplePublicStateFlowsInViewModel(Config.empty), relativePath, code)

    @Test
    fun allowsSinglePublicStateFlowAndPrivateStateFlows() {
        val count =
            findings(
                "feature/settings/src/main/kotlin/CacConfigureViewModel.kt",
                """
                class CacConfigureViewModel : ViewModel() {
                    private val _draft = MutableStateFlow("")
                    private val helperFlow = _draft.stateIn(scope, started, "")
                    val uiState: StateFlow<String> = helperFlow
                }

                class ProfileBuilderViewModel : ViewModel() {
                    private val _uiState = MutableStateFlow("init")
                    val uiState = _uiState.asStateFlow()
                }
                """.trimIndent(),
            )
        assertEquals(0, count)
    }

    @Test
    fun flagsExtraPublicStateFlowsAndExposedMutableStateFlow() {
        val count =
            findings(
                "feature/settings/src/main/kotlin/BadViewModel.kt",
                """
                class BadViewModel : ViewModel() {
                    val uiState: StateFlow<String> = flow.stateIn(scope, started, "")
                    val secondState: StateFlow<Int> = flow2.stateIn(scope, started, 0)
                    val thirdState = _third.asStateFlow()
                    val leakedMutable = MutableStateFlow(false)
                }
                """.trimIndent(),
            )
        assertEquals(3, count)
    }

    @Test
    fun ignoresNonViewModelClasses() {
        val count =
            findings(
                "feature/settings/src/main/kotlin/Helper.kt",
                """
                class Helper {
                    val a: StateFlow<String> = flowA
                    val b: StateFlow<String> = flowB
                }
                """.trimIndent(),
            )
        assertEquals(0, count)
    }
}
