package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ForbiddenEagerStateInInViewModelTest {
    private fun findings(
        relativePath: String,
        code: String,
    ): Int = countFindings(ForbiddenEagerStateInInViewModel(Config.empty), relativePath, code)

    @Test
    fun allowsWhileSubscribed() {
        val count =
            findings(
                "feature/settings/src/main/kotlin/GoodViewModel.kt",
                """
                class GoodViewModel : ViewModel() {
                    val uiState = flow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Unit)
                }
                """.trimIndent(),
            )
        assertEquals(0, count)
    }

    @Test
    fun flagsQualifiedAndImportedEagerly() {
        val qualifiedCount =
            findings(
                "feature/settings/src/main/kotlin/BadViewModel.kt",
                """
                class BadViewModel : ViewModel() {
                    val a = flow.stateIn(viewModelScope, SharingStarted.Eagerly, Unit)
                    val b = flow.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, Unit)
                }
                """.trimIndent(),
            )
        val importedCount =
            findings(
                "feature/settings/src/main/kotlin/ImportedBadViewModel.kt",
                """
                import kotlinx.coroutines.flow.SharingStarted.Companion.Eagerly
                class ImportedBadViewModel : ViewModel() {
                    val a = flow.stateIn(viewModelScope, Eagerly, Unit)
                }
                """.trimIndent(),
            )
        assertEquals(2, qualifiedCount)
        assertEquals(1, importedCount)
    }

    @Test
    fun allowsAllowlistedDebtAndIgnoresNonViewModel() {
        val allowlisted =
            findings(
                "feature/chat/src/main/kotlin/feature/chat/ChatViewModel.kt",
                """
                class ChatViewModel : ViewModel() {
                    val a = flow.stateIn(viewModelScope, SharingStarted.Eagerly, Unit)
                }
                """.trimIndent(),
            )
        val nonVm =
            findings(
                "feature/chat/src/main/kotlin/feature/chat/SomeService.kt",
                """
                class SomeService {
                    val a = flow.stateIn(scope, SharingStarted.Eagerly, Unit)
                }
                """.trimIndent(),
            )
        assertEquals(0, allowlisted)
        assertEquals(0, nonVm)
    }
}
