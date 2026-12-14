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

    @Test
    fun flagsConstructorPropertyExposures() {
        val count =
            findings(
                "feature/settings/src/main/kotlin/CtorBadViewModel.kt",
                """
                class CtorBadViewModel(
                    val uiState: StateFlow<String>,
                    val secondState: StateFlow<Int>,
                    val leakedMutable: MutableStateFlow<Boolean>,
                ) : ViewModel()
                """.trimIndent(),
            )
        assertEquals(2, count)
    }

    @Test
    fun flagsUntypedDelegationToPrivateBackingFlows() {
        val count =
            findings(
                "feature/settings/src/main/kotlin/DelegatingBadViewModel.kt",
                """
                class DelegatingBadViewModel : ViewModel() {
                    private val _mutable = MutableStateFlow(false)
                    private val _state: StateFlow<Int> = otherFlow
                    val leaked = _mutable
                    val delegatedState = _state
                    val uiState: StateFlow<String> = flowA
                }
                """.trimIndent(),
            )
        // leaked (MutableStateFlow via delegation) + one extra public StateFlow (delegatedState)
        assertEquals(2, count)
    }

    @Test
    fun flagsGetterOnlyExposures() {
        val count =
            findings(
                "feature/settings/src/main/kotlin/GetterBadViewModel.kt",
                """
                class GetterBadViewModel : ViewModel() {
                    private val _mutable = MutableStateFlow(false)
                    val leaked get() = _mutable
                    val uiState: StateFlow<String> get() = flowA
                    val secondState: StateFlow<Int> get() = flowB
                }
                """.trimIndent(),
            )
        assertEquals(2, count)
    }

    @Test
    fun allowsAsStateFlowDelegationAndSingleStateFlow() {
        val count =
            findings(
                "feature/settings/src/main/kotlin/GoodDelegateViewModel.kt",
                """
                class GoodDelegateViewModel : ViewModel() {
                    private val _uiState = MutableStateFlow("init")
                    val uiState = _uiState.asStateFlow()
                    private val delegated get() = _uiState.asStateFlow()
                }
                """.trimIndent(),
            )
        assertEquals(0, count)
    }

    @Test
    fun flagsViewModelsExtendingIntermediateBases() {
        val namedBaseCount =
            findings(
                "feature/settings/src/main/kotlin/NamedBaseBadViewModel.kt",
                """
                class NamedBaseBadViewModel : BaseViewModel() {
                    val uiState: StateFlow<String> = flowA
                    val secondState: StateFlow<Int> = flowB
                }
                """.trimIndent(),
            )
        val sameFileBaseCount =
            findings(
                "feature/settings/src/main/kotlin/SameFileBaseBadViewModel.kt",
                """
                abstract class Base : ViewModel()
                class SameFileBaseBadViewModel : Base() {
                    val uiState: StateFlow<String> = flowA
                    val leaked = MutableStateFlow(false)
                }
                """.trimIndent(),
            )
        assertEquals(1, namedBaseCount)
        assertEquals(1, sameFileBaseCount)
    }
}
