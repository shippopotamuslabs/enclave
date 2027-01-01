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
    fun flagsFormerlyAllowlistedChatViewModelAndIgnoresNonViewModel() {
        val formerlyAllowlisted =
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
        assertEquals(1, formerlyAllowlisted)
        assertEquals(0, nonVm)
    }

    @Test
    fun flagsCompanionAliasWhitespaceAndIndirectEagerly() {
        val companionCount =
            findings(
                "feature/settings/src/main/kotlin/CompanionBadViewModel.kt",
                """
                class CompanionBadViewModel : ViewModel() {
                    val a = flow.stateIn(viewModelScope, SharingStarted.Companion.Eagerly, Unit)
                    val b = flow.stateIn(viewModelScope, SharingStarted . Eagerly, Unit)
                }
                """.trimIndent(),
            )
        val aliasCount =
            findings(
                "feature/settings/src/main/kotlin/AliasBadViewModel.kt",
                """
                import kotlinx.coroutines.flow.SharingStarted as Started
                class AliasBadViewModel : ViewModel() {
                    val a = flow.stateIn(viewModelScope, Started.Eagerly, Unit)
                }
                """.trimIndent(),
            )
        val aliasedMemberCount =
            findings(
                "feature/settings/src/main/kotlin/AliasedMemberBadViewModel.kt",
                """
                import kotlinx.coroutines.flow.SharingStarted.Companion.Eagerly as Hot
                class AliasedMemberBadViewModel : ViewModel() {
                    val a = flow.stateIn(viewModelScope, Hot, Unit)
                }
                """.trimIndent(),
            )
        val indirectCount =
            findings(
                "feature/settings/src/main/kotlin/IndirectBadViewModel.kt",
                """
                import kotlinx.coroutines.flow.SharingStarted.Companion.Eagerly
                class IndirectBadViewModel : ViewModel() {
                    val a = run {
                        val started = Eagerly
                        flow.stateIn(viewModelScope, started, Unit)
                    }
                }
                """.trimIndent(),
            )
        assertEquals(2, companionCount)
        assertEquals(1, aliasCount)
        assertEquals(1, aliasedMemberCount)
        assertEquals(1, indirectCount)
    }

    @Test
    fun flagsLazilyAndCustomStartedValues() {
        val lazilyCount =
            findings(
                "feature/settings/src/main/kotlin/LazyBadViewModel.kt",
                """
                class LazyBadViewModel : ViewModel() {
                    val a = flow.stateIn(viewModelScope, SharingStarted.Lazily, Unit)
                }
                """.trimIndent(),
            )
        val customCount =
            findings(
                "feature/settings/src/main/kotlin/CustomBadViewModel.kt",
                """
                class CustomBadViewModel : ViewModel() {
                    val customStarted = makeStarted()
                    val a = flow.stateIn(viewModelScope, customStarted, Unit)
                }
                """.trimIndent(),
            )
        assertEquals(1, lazilyCount)
        assertEquals(1, customCount)
    }

    @Test
    fun allowsWhileSubscribedThroughLocalVal() {
        val count =
            findings(
                "feature/settings/src/main/kotlin/WrappedGoodViewModel.kt",
                """
                class WrappedGoodViewModel : ViewModel() {
                    val a = run {
                        val started = SharingStarted.WhileSubscribed(5_000)
                        flow.stateIn(viewModelScope, started, Unit)
                    }
                }
                """.trimIndent(),
            )
        assertEquals(0, count)
    }

    @Test
    fun allowsResettingWhileSubscribedOnlyForChatViewModelUiState() {
        val sanctionedCount =
            findings(
                "feature/chat/src/main/kotlin/com/browntowndev/enclave/feature/chat/ChatViewModel.kt",
                """
                class ChatViewModel : ViewModel() {
                    val uiState =
                        flow.stateIn(
                            scope = viewModelScope,
                            started = ResettingWhileSubscribedSharingStarted(SUBSCRIBE_TIMEOUT_MS),
                            initialValue = Unit,
                        )
                }
                """.trimIndent(),
            )
        val otherViewModelCount =
            findings(
                "feature/settings/src/main/kotlin/OtherViewModel.kt",
                """
                class OtherViewModel : ViewModel() {
                    val uiState = flow.stateIn(viewModelScope, ResettingWhileSubscribedSharingStarted(5_000), Unit)
                }
                """.trimIndent(),
            )
        assertEquals(0, sanctionedCount)
        assertEquals(1, otherViewModelCount)
    }

    @Test
    fun flagsEagerlyInViewModelExtendingIntermediateBase() {
        val sameFileBaseCount =
            findings(
                "feature/settings/src/main/kotlin/BaseBadViewModel.kt",
                """
                abstract class Base : ViewModel()
                class BaseBadViewModel : Base() {
                    val a = flow.stateIn(viewModelScope, SharingStarted.Eagerly, Unit)
                }
                """.trimIndent(),
            )
        val namedBaseCount =
            findings(
                "feature/settings/src/main/kotlin/NamedBaseBadViewModel.kt",
                """
                class NamedBaseBadViewModel : BaseViewModel() {
                    val a = flow.stateIn(viewModelScope, SharingStarted.Eagerly, Unit)
                }
                """.trimIndent(),
            )
        assertEquals(1, sameFileBaseCount)
        assertEquals(1, namedBaseCount)
    }
}
