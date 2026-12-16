package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ForbiddenThreadSleepAndGlobalScopeTest {
    private val rule = ForbiddenThreadSleepAndGlobalScope(Config.empty)

    @Test
    fun flagsThreadSleepInProduction() {
        assertEquals(
            1,
            countFindings(
                rule,
                "core/infrastructure/inference/src/main/kotlin/Probe.kt",
                """
                class Probe {
                    fun wait() {
                        Thread.sleep(1_000)
                    }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsFullyQualifiedThreadSleep() {
        assertEquals(
            1,
            countFindings(
                rule,
                "core/infrastructure/inference/src/main/kotlin/Probe.kt",
                """
                class Probe {
                    fun wait() {
                        java.lang.Thread.sleep(1_000)
                    }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsAliasedThreadSleepImportAndCall() {
        assertEquals(
            2,
            countFindings(
                rule,
                "core/infrastructure/inference/src/main/kotlin/Probe.kt",
                """
                import java.lang.Thread.sleep as pause

                class Probe {
                    fun wait() {
                        pause(1_000)
                    }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresLocalFunctionNamedSleep() {
        assertEquals(
            0,
            countFindings(
                rule,
                "core/infrastructure/inference/src/main/kotlin/Probe.kt",
                """
                class Probe {
                    fun wait() {
                        fun sleep(millis: Long) = Unit
                        sleep(1_000)
                    }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsGlobalScopeReference() {
        assertEquals(
            1,
            countFindings(
                rule,
                "core/infrastructure/inference/src/main/kotlin/Probe.kt",
                """
                class Probe {
                    fun start() {
                        kotlinx.coroutines.GlobalScope
                    }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsGlobalScopeImport() {
        assertEquals(
            1,
            countFindings(
                rule,
                "core/infrastructure/inference/src/main/kotlin/Probe.kt",
                """
                import kotlinx.coroutines.GlobalScope

                class Probe
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresGlobalScopeMentionedInAString() {
        assertEquals(
            0,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatModels.kt",
                """
                class ChatModels {
                    val prompt = "never launch on GlobalScope"
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresDeclarationNamedGlobalScope() {
        assertEquals(
            0,
            countFindings(
                rule,
                "core/infrastructure/inference/src/main/kotlin/Probe.kt",
                """
                class Probe {
                    val GlobalScope = 1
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
                "core/infrastructure/data/src/test/kotlin/Probe.kt",
                """
                class Probe {
                    fun wait() {
                        Thread.sleep(20)
                        kotlinx.coroutines.GlobalScope
                    }
                }
                """.trimIndent(),
            ),
        )
    }
}
