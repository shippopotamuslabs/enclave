package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// ENC-782 tests for ForbiddenInlineJsonCreation, in its own per-rule file.
class ForbiddenInlineJsonCreationTest {
    private fun inlineJsonFindings(
        relativePath: String,
        code: String,
    ): Int = countFindings(ForbiddenInlineJsonCreation(Config.empty), relativePath, code)

    private val mainPath = "core/application/src/main/kotlin/Probe.kt"

    @Test
    fun inlineJson_flagsBuilderInsideFunctionBody() {
        val findings =
            inlineJsonFindings(
                mainPath,
                """
                import kotlinx.serialization.json.Json
                fun f(): Any = Json { ignoreUnknownKeys = true }.parseToJsonElement("{}")
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun inlineJson_flagsBuilderInRegularClassProperty() {
        val findings =
            inlineJsonFindings(
                mainPath,
                """
                import kotlinx.serialization.json.Json
                class Probe {
                    private val json = Json { ignoreUnknownKeys = true }
                }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun inlineJson_flagsBuilderInLocalPropertyInsideFunction() {
        val findings =
            inlineJsonFindings(
                mainPath,
                """
                import kotlinx.serialization.json.Json
                fun f(): Any {
                    val json = Json { ignoreUnknownKeys = true }
                    return json
                }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun inlineJson_allowsTopLevelSingletonProperty() {
        val findings =
            inlineJsonFindings(
                mainPath,
                """
                import kotlinx.serialization.json.Json
                private val json = Json { ignoreUnknownKeys = true }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun inlineJson_allowsCompanionObjectSingletonProperty() {
        val findings =
            inlineJsonFindings(
                mainPath,
                """
                import kotlinx.serialization.json.Json
                class Probe {
                    companion object {
                        private val json = Json { ignoreUnknownKeys = true }
                    }
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun inlineJson_allowsObjectSingletonProperty() {
        val findings =
            inlineJsonFindings(
                mainPath,
                """
                import kotlinx.serialization.json.Json
                object Probe {
                    private val json = Json { ignoreUnknownKeys = true }
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun inlineJson_ignoresLocalTypeNamedJsonWithoutKotlinxImport() {
        val findings =
            inlineJsonFindings(
                mainPath,
                """
                class Json(block: () -> Unit)
                fun f(): Any = Json { }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun inlineJson_allowsBuilderInTestSources() {
        val findings =
            inlineJsonFindings(
                "core/application/src/test/kotlin/ProbeTest.kt",
                """
                import kotlinx.serialization.json.Json
                fun f(): Any = Json { ignoreUnknownKeys = true }.parseToJsonElement("{}")
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun inlineJson_flagsFullyQualifiedBuilderWithoutImport() {
        val findings =
            inlineJsonFindings(
                mainPath,
                """
                fun f(): Any = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.parseToJsonElement("{}")
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun inlineJson_allowsFullyQualifiedBuilderInCompanionSingleton() {
        val findings =
            inlineJsonFindings(
                mainPath,
                """
                class Probe {
                    companion object {
                        private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                    }
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun inlineJson_flagsBuilderInLocalObjectInsideFunction() {
        val findings =
            inlineJsonFindings(
                mainPath,
                """
                import kotlinx.serialization.json.Json
                fun f(): Any {
                    object Holder {
                        val json = Json { ignoreUnknownKeys = true }
                    }
                    return Holder.json
                }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun inlineJson_flagsBuilderInAnonymousObjectInsideFunction() {
        val findings =
            inlineJsonFindings(
                mainPath,
                """
                import kotlinx.serialization.json.Json
                fun f(): Any {
                    val holder =
                        object {
                            val json = Json { ignoreUnknownKeys = true }
                        }
                    return holder.json
                }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun inlineJson_flagsBuilderInObjectPropertyWithCustomGetter() {
        val findings =
            inlineJsonFindings(
                mainPath,
                """
                import kotlinx.serialization.json.Json
                object Probe {
                    private val json: Json
                        get() = Json { ignoreUnknownKeys = true }
                }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun inlineJson_flagsBuilderInCompanionPropertyWithCustomGetter() {
        val findings =
            inlineJsonFindings(
                mainPath,
                """
                import kotlinx.serialization.json.Json
                class Probe {
                    companion object {
                        private val json: Json
                            get() = Json { ignoreUnknownKeys = true }
                    }
                }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }
}
