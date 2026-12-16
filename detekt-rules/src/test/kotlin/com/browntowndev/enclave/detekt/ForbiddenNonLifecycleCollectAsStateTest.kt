package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ForbiddenNonLifecycleCollectAsStateTest {
    private val rule = ForbiddenNonLifecycleCollectAsState(Config.empty)

    @Test
    fun flagsCollectAsStateInAppMain() {
        assertEquals(
            1,
            countFindings(
                rule,
                "app/src/main/kotlin/EnclaveApp.kt",
                """
                fun screen(viewModel: Vm) {
                    val state = viewModel.themeUiState.collectAsState()
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsAliasedCollectAsState() {
        assertEquals(
            1,
            countFindings(
                rule,
                "app/src/main/kotlin/EnclaveApp.kt",
                """
                import androidx.compose.runtime.collectAsState as grab

                fun screen(viewModel: Vm) {
                    val state = viewModel.themeUiState.grab()
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun allowsCollectAsStateWithLifecycle() {
        assertEquals(
            0,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatRoute.kt",
                """
                fun route(viewModel: Vm) {
                    val state = viewModel.uiState.collectAsStateWithLifecycle()
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresTestSources() {
        assertEquals(
            0,
            countFindings(
                rule,
                "app/src/test/kotlin/EnclaveAppTest.kt",
                """
                fun screen(viewModel: Vm) {
                    val state = viewModel.themeUiState.collectAsState()
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresInfrastructure() {
        assertEquals(
            0,
            countFindings(
                rule,
                "core/infrastructure/data/src/main/kotlin/Store.kt",
                """
                fun screen(viewModel: Vm) {
                    val state = viewModel.themeUiState.collectAsState()
                }
                """.trimIndent(),
            ),
        )
    }
}
