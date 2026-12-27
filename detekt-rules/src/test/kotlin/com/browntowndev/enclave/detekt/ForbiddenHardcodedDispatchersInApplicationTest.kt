package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// ENC-780: per-rule tests for ForbiddenHardcodedDispatchersInApplication.
class ForbiddenHardcodedDispatchersInApplicationTest {
    private fun findings(
        relativePath: String,
        code: String,
    ): Int = countFindings(ForbiddenHardcodedDispatchersInApplication(Config.empty), relativePath, code)

    @Test
    fun dispatchers_flagsIoInApplicationMain() {
        val findings =
            findings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                suspend fun f() { withContext(Dispatchers.IO) { } }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun dispatchers_flagsIoInTelemetryGateMain() {
        val findings =
            findings(
                "core/telemetry-gate/src/main/kotlin/Probe.kt",
                """
                suspend fun f() { withContext(Dispatchers.IO) { } }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun dispatchers_flagsDefaultInDomainMain() {
        val findings =
            findings(
                "core/domain/src/main/kotlin/Probe.kt",
                """
                fun f() = Dispatchers.Default
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun dispatchers_flagsMainAndUnconfinedInApplicationMain() {
        val findings =
            findings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                fun f() = listOf(Dispatchers.Main, Dispatchers.Unconfined)
                """.trimIndent(),
            )
        assertEquals(2, findings)
    }

    @Test
    fun dispatchers_flagsFullyQualifiedReference() {
        val findings =
            findings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                suspend fun f() { withContext(kotlinx.coroutines.Dispatchers.IO) { } }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun dispatchers_flagsMemberImportInApplicationMain() {
        val findings =
            findings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                import kotlinx.coroutines.Dispatchers.IO
                fun f() = Unit
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun dispatchers_allowsInjectedDispatcher() {
        val findings =
            findings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                class Probe(private val ioDispatcher: CoroutineDispatcher) {
                    suspend fun f() { withContext(ioDispatcher) { } }
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun dispatchers_allowsReferencesInInfrastructureMain() {
        val findings =
            findings(
                "core/infrastructure/data/src/main/kotlin/Probe.kt",
                """
                suspend fun f() { withContext(Dispatchers.IO) { } }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun dispatchers_allowsReferencesInFeatureMain() {
        val findings =
            findings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                fun f() = Dispatchers.Main
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun dispatchers_allowsReferencesInApplicationTests() {
        val findings =
            findings(
                "core/application/src/test/kotlin/ProbeTest.kt",
                """
                suspend fun f() { withContext(Dispatchers.IO) { } }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }
}
