package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ForbiddenCombinePyramidInViewModelTest {
    private fun findings(
        relativePath: String,
        code: String,
    ): Int = countFindings(ForbiddenCombinePyramidInViewModel(Config.empty), relativePath, code)

    private fun viewModel(body: String): String =
        """
        import kotlinx.coroutines.flow.combine
        abstract class ViewModel
        class ProbeViewModel : ViewModel() {
            $body
        }
        """.trimIndent()

    @Test
    fun flagsAFourthCombineCall() {
        val code =
            viewModel(
                """
                fun load() {
                    combine(1, 2) { a, b -> a + b }
                    combine(1, 2) { a, b -> a + b }
                    combine(1, 2) { a, b -> a + b }
                    combine(1, 2) { a, b -> a + b }
                }
                """.trimIndent(),
            )
        assertEquals(
            1,
            findings("feature/download/src/main/kotlin/com/browntowndev/enclave/feature/download/ProbeViewModel.kt", code),
        )
    }

    @Test
    fun allowsThreeCombineCallsAndCountsANestedCall() {
        val atCap =
            viewModel(
                """
                fun load() {
                    combine(1, 2) { a, b -> a + b }
                    combine(1, 2) { a, b -> a + b }
                    combine(1, 2) { a, b -> a + b }
                }
                """.trimIndent(),
            )
        val nested =
            viewModel(
                """
                fun load() {
                    combine(
                        combine(1, 2) { a, b -> a },
                        combine(combine(1, 2) { a, b -> b }, 3) { a, b -> a },
                    ) { a, b -> a }
                }
                """.trimIndent(),
            )
        val path = "feature/download/src/main/kotlin/com/browntowndev/enclave/feature/download/ProbeViewModel.kt"
        assertEquals(0, findings(path, atCap))
        assertEquals(1, findings(path, nested))
    }

    @Test
    fun flagsAliasedCombineAndImportedReceiverCombine() {
        val aliased =
            """
            import kotlinx.coroutines.flow.combine as pyramid
            abstract class ViewModel
            class ProbeViewModel : ViewModel() {
                fun load() {
                    pyramid(1, 2) { a: Int, b: Int -> a }
                    pyramid(1, 2) { a: Int, b: Int -> a }
                    pyramid(1, 2) { a: Int, b: Int -> a }
                    pyramid(1, 2) { a: Int, b: Int -> a }
                }
            }
            """.trimIndent()
        val receiver =
            """
            import kotlinx.coroutines.flow.combine
            abstract class ViewModel
            class ProbeViewModel : ViewModel() {
                fun load(upstream: kotlinx.coroutines.flow.Flow<Int>) {
                    upstream.combine(1) { a: Int, b: Int -> a }
                    upstream.combine(1) { a: Int, b: Int -> a }
                    upstream.combine(1) { a: Int, b: Int -> a }
                    upstream.combine(1) { a: Int, b: Int -> a }
                }
            }
            """.trimIndent()
        val path = "feature/history/src/main/kotlin/com/browntowndev/enclave/feature/history/ProbeViewModel.kt"
        assertEquals(1, findings(path, aliased))
        assertEquals(1, findings(path, receiver))
    }

    @Test
    fun allowsAllowlistedDebtAndIgnoresOutOfScopeClasses() {
        val many =
            viewModel(
                """
                fun load() {
                    combine(1, 2) { a, b -> a }
                    combine(1, 2) { a, b -> a }
                    combine(1, 2) { a, b -> a }
                    combine(1, 2) { a, b -> a }
                }
                """.trimIndent(),
            )
        assertEquals(
            0,
            findings("feature/chat/src/main/kotlin/com/browntowndev/enclave/feature/chat/ChatViewModel.kt", many),
        )
        assertEquals(
            1,
            findings(
                "feature/studio/src/main/kotlin/com/browntowndev/enclave/feature/studio/MultimodalViewModel.kt",
                many,
            ),
        )
        val service =
            """
            class ChatInferenceService {
                fun load() {
                    combine(1, 2) { a, b -> a }
                    combine(1, 2) { a, b -> a }
                    combine(1, 2) { a, b -> a }
                    combine(1, 2) { a, b -> a }
                }
            }
            """.trimIndent()
        assertEquals(
            0,
            findings("feature/chat/src/main/kotlin/com/browntowndev/enclave/feature/chat/ChatInferenceService.kt", service),
        )
        assertEquals(
            0,
            findings("feature/download/src/test/kotlin/com/browntowndev/enclave/feature/download/ProbeViewModelTest.kt", many),
        )
    }

    @Test
    fun ignoresAnUnimportedCombineName() {
        val code =
            """
            abstract class ViewModel
            class ProbeViewModel : ViewModel() {
                fun load() {
                    combine(1, 2) { a: Int, b: Int -> a }
                    combine(1, 2) { a: Int, b: Int -> a }
                    combine(1, 2) { a: Int, b: Int -> a }
                    combine(1, 2) { a: Int, b: Int -> a }
                }
                fun combine(left: Int, right: Int, body: (Int, Int) -> Int) = body(left, right)
            }
            """.trimIndent()
        assertEquals(
            0,
            findings("feature/download/src/main/kotlin/com/browntowndev/enclave/feature/download/ProbeViewModel.kt", code),
        )
    }

    @Test
    fun flagsCombineBroughtInByAStarImport() {
        val code =
            """
            import kotlinx.coroutines.flow.*
            abstract class ViewModel
            class ProbeViewModel : ViewModel() {
                fun load() {
                    combine(1, 2) { a: Int, b: Int -> a }
                    combine(1, 2) { a: Int, b: Int -> a }
                    combine(1, 2) { a: Int, b: Int -> a }
                    combine(1, 2) { a: Int, b: Int -> a }
                }
            }
            """.trimIndent()
        assertEquals(
            1,
            findings("feature/download/src/main/kotlin/com/browntowndev/enclave/feature/download/ProbeViewModel.kt", code),
        )
    }

    @Test
    fun flagsFullyQualifiedFlowCombine() {
        val code =
            """
            abstract class ViewModel
            class ProbeViewModel : ViewModel() {
                fun load() {
                    kotlinx.coroutines.flow.combine(1, 2) { a: Int, b: Int -> a }
                    kotlinx.coroutines.flow.combine(1, 2) { a: Int, b: Int -> a }
                    kotlinx.coroutines.flow.combine(1, 2) { a: Int, b: Int -> a }
                    kotlinx.coroutines.flow.combine(1, 2) { a: Int, b: Int -> a }
                }
            }
            """.trimIndent()
        assertEquals(
            1,
            findings("feature/history/src/main/kotlin/com/browntowndev/enclave/feature/history/ProbeViewModel.kt", code),
        )
    }
}
