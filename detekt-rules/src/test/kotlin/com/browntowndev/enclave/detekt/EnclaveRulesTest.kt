package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import io.github.detekt.parser.KtCompiler
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files

class EnclaveRulesTest {
    @Test
    fun provider_registersAllFifteenRules() {
        val ruleSet = EnclaveRuleSetProvider().instance(Config.empty)
        assertEquals(15, ruleSet.rules.size)
        assertEquals("enclave", ruleSet.id)
    }

    @Test
    fun pathFilters_enforceFeatureAndApp_exemptCoreUiAndTests() {
        assertTrue(EnclavePathFilters.isEnforced("/repo/feature/chat/src/main/Foo.kt"))
        assertTrue(EnclavePathFilters.isEnforced("/repo/app/src/main/Foo.kt"))
        assertTrue(!EnclavePathFilters.isEnforced("/repo/core/presentation/ui/src/main/Foo.kt"))
        assertTrue(!EnclavePathFilters.isEnforced("/repo/feature/chat/src/test/Foo.kt"))
    }

    @Test
    fun repositoryInViewModel_flagsRepositoryConstructorParam() {
        val dir = Files.createTempDirectory("enclave-detekt")
        val file = dir.resolve("feature/chat/src/main/kotlin/ChatViewModel.kt")
        Files.createDirectories(file.parent)
        Files.writeString(
            file,
            """
            class ChatViewModel(private val repo: ChatRepository)
            """.trimIndent(),
        )
        val ktFile = KtCompiler().compile(file.parent, file)
        val rule = ForbiddenRepositoryInViewModel(Config.empty)
        rule.visitFile(ktFile)
        assertEquals(1, rule.findings.size)
    }

    private fun materialChromeFindings(
        relativeDir: String,
        code: String,
    ): Int {
        val dir = Files.createTempDirectory("enclave-detekt")
        val file = dir.resolve("$relativeDir/Probe.kt")
        Files.createDirectories(file.parent)
        Files.writeString(file, code)
        val ktFile = KtCompiler().compile(file.parent, file)
        val rule = ForbiddenMaterialComposeInFeatures(Config.empty)
        rule.visitFile(ktFile)
        return rule.findings.size
    }

    @Test
    fun materialChromeReads_flagChromeColorAndTypographyInFeatures() {
        val findings =
            materialChromeFindings(
                "feature/chat/src/main/kotlin",
                """
                fun f() {
                    val a = MaterialTheme.colorScheme.primary
                    val b = MaterialTheme.typography.bodyLarge
                    val c = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                }
                """.trimIndent(),
            )
        assertEquals(3, findings)
    }

    @Test
    fun materialChromeReads_flagBareSchemeCapture() {
        val findings =
            materialChromeFindings(
                "feature/chat/src/main/kotlin",
                """
                fun f() {
                    val colorScheme = MaterialTheme.colorScheme
                }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun materialChromeReads_allowBridgeFedContainerSlots() {
        val findings =
            materialChromeFindings(
                "feature/chat/src/main/kotlin",
                """
                fun f() {
                    val a = MaterialTheme.colorScheme.errorContainer
                    val b = MaterialTheme.colorScheme.onErrorContainer
                    val c = MaterialTheme.colorScheme.secondaryContainer
                    val d = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.5f)
                }
                """.trimIndent(),
            )
        assertTrue(findings == 0)
    }

    @Test
    fun materialChromeReads_exemptCoreUiImplementationZone() {
        val findings =
            materialChromeFindings(
                "core/presentation/ui/src/main/kotlin",
                """
                fun f() {
                    val a = MaterialTheme.colorScheme.primary
                }
                """.trimIndent(),
            )
        assertTrue(findings == 0)
    }

    // ---- ENC-779: expanded ForbiddenMaterialComposeInFeatures imports ----

    @Test
    fun materialImports_flagExpandedForbiddenImportsInFeatures() {
        val findings =
            materialChromeFindings(
                "feature/chat/src/main/kotlin",
                """
                import androidx.compose.material3.AlertDialog
                import androidx.compose.material3.CircularProgressIndicator
                import androidx.compose.material3.HorizontalDivider
                import androidx.compose.material3.Switch
                fun f() {}
                """.trimIndent(),
            )
        assertEquals(4, findings)
    }

    @Test
    fun materialImports_allowEnclavePrimitivesInFeatures() {
        val findings =
            materialChromeFindings(
                "feature/chat/src/main/kotlin",
                """
                import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
                import com.browntowndev.enclave.core.ui.component.enclave.EnclaveToggleRow
                fun f() {}
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun materialImports_allowExpandedImportsInCoreUiImplementationZone() {
        val findings =
            materialChromeFindings(
                "core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/component/enclave/Probe.kt",
                """
                import androidx.compose.material3.Switch
                fun f() {}
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    // ---- ENC-779: ForbiddenRawColorLiteralInFeatures named colors ----

    private fun rawColorFindings(
        relativePath: String,
        code: String,
    ): Int {
        val ktFile = compileSnippet(relativePath, code)
        val rule = ForbiddenRawColorLiteralInFeatures(Config.empty)
        rule.visitFile(ktFile)
        return rule.findings.size
    }

    @Test
    fun rawColor_flagsHexLiteralInFeatures() {
        val findings =
            rawColorFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                fun f(): Any = Color(0xFF112233)
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun rawColor_flagsNamedColorsInFeatures() {
        val findings =
            rawColorFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                fun f(): Any = listOf(Color.White, Color.Black, Color.Red, Color.Magenta, Color.LightGray)
                """.trimIndent(),
            )
        assertEquals(5, findings)
    }

    @Test
    fun rawColor_flagsFullyQualifiedNamedColorInFeatures() {
        val findings =
            rawColorFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                fun f(): Any = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.4f)
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun rawColor_allowsTransparentAndUnspecifiedInFeatures() {
        val findings =
            rawColorFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                fun f(): Any = listOf(Color.Transparent, Color.Unspecified)
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawColor_allowsNamedColorsInCoreUiTheme() {
        val findings =
            rawColorFindings(
                "core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/theme/Probe.kt",
                """
                fun f(): Any = Color.White
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawColor_allowsNamedColorsInScreenshotFixtures() {
        val findings =
            rawColorFindings(
                "feature/settings/src/screenshotTest/kotlin/ProbeScreenshotTest.kt",
                """
                fun f(): Any = listOf(Color.LightGray, Color.Gray)
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawColor_ignoresUnrelatedReceiverWithSameMemberName() {
        val findings =
            rawColorFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                class Palette { val White: Int = 1 }
                fun f(palette: Palette): Int = palette.White
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    // ---- ENC-779: ShieldOverlay sanctioned suppression (ENC-778 allowlist) ----

    @Test
    fun blanketSuppression_allowsRawColorSuppressionInShieldOverlay() {
        val findings =
            blanketSuppressionFindings(
                "feature/chat/src/main/kotlin/com/browntowndev/enclave/feature/chat/components/ShieldOverlay.kt",
                """
                @Suppress("ForbiddenRawColorLiteralInFeatures")
                class Probe
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun blanketSuppression_flagsRawColorSuppressionOutsideShieldOverlay() {
        val findings =
            blanketSuppressionFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                @Suppress("ForbiddenRawColorLiteralInFeatures")
                class Probe
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun repositoryInViewModel_allowsUseCaseConstructorParam() {
        val dir = Files.createTempDirectory("enclave-detekt")
        val file = dir.resolve("feature/chat/src/main/kotlin/ChatViewModel.kt")
        Files.createDirectories(file.parent)
        Files.writeString(
            file,
            """
            class ChatViewModel(private val send: SendMessageUseCase)
            """.trimIndent(),
        )
        val ktFile = KtCompiler().compile(file.parent, file)
        val rule = ForbiddenRepositoryInViewModel(Config.empty)
        rule.visitFile(ktFile)
        assertTrue(rule.findings.isEmpty())
    }

    @Test
    fun domainLogging_flagsLoggingPortImportInDomainMain() {
        val dir = Files.createTempDirectory("enclave-detekt")
        val file = dir.resolve("core/domain/src/main/kotlin/SecretLogger.kt")
        Files.createDirectories(file.parent)
        Files.writeString(
            file,
            """
            import com.browntowndev.enclave.core.logging.LoggingPort
            class SecretLogger(private val loggingPort: LoggingPort)
            """.trimIndent(),
        )
        val ktFile = KtCompiler().compile(file.parent, file)
        val rule = ForbiddenDomainLogging(Config.empty)
        rule.visitFile(ktFile)
        assertTrue(rule.findings.isNotEmpty())
    }

    @Test
    fun domainLogging_allowsLoggingPortOutsideDomainMain() {
        val dir = Files.createTempDirectory("enclave-detekt")
        val file = dir.resolve("feature/chat/src/main/kotlin/ChatLogger.kt")
        Files.createDirectories(file.parent)
        Files.writeString(
            file,
            """
            import com.browntowndev.enclave.core.logging.LoggingPort
            class ChatLogger(private val loggingPort: LoggingPort)
            """.trimIndent(),
        )
        val ktFile = KtCompiler().compile(file.parent, file)
        val rule = ForbiddenDomainLogging(Config.empty)
        rule.visitFile(ktFile)
        assertTrue(rule.findings.isEmpty())
    }

    @Test
    fun jsonEncoding_flagsBuildJsonObjectInApplicationMain() {
        val dir = Files.createTempDirectory("enclave-detekt")
        val file = dir.resolve("core/application/src/main/kotlin/Encoder.kt")
        Files.createDirectories(file.parent)
        Files.writeString(
            file,
            """
            import kotlinx.serialization.json.buildJsonObject
            import kotlinx.serialization.json.put
            fun encode(): Any = buildJsonObject { put("key", "value") }
            """.trimIndent(),
        )
        val ktFile = KtCompiler().compile(file.parent, file)
        val rule = ForbiddenJsonEncodingInApplication(Config.empty)
        rule.visitFile(ktFile)
        assertTrue(rule.findings.isNotEmpty())
    }

    @Test
    fun jsonEncoding_flagsBuildJsonArrayInApplicationMain() {
        val dir = Files.createTempDirectory("enclave-detekt")
        val file = dir.resolve("core/application/src/main/kotlin/Encoder.kt")
        Files.createDirectories(file.parent)
        Files.writeString(
            file,
            """
            import kotlinx.serialization.json.buildJsonArray
            fun encode(): Any = buildJsonArray { }
            """.trimIndent(),
        )
        val ktFile = KtCompiler().compile(file.parent, file)
        val rule = ForbiddenJsonEncodingInApplication(Config.empty)
        rule.visitFile(ktFile)
        assertTrue(rule.findings.isNotEmpty())
    }

    @Test
    fun jsonEncoding_allowsBuildJsonObjectInInfrastructureMain() {
        val dir = Files.createTempDirectory("enclave-detekt")
        val file = dir.resolve("core/infrastructure/data/src/main/kotlin/Mapper.kt")
        Files.createDirectories(file.parent)
        Files.writeString(
            file,
            """
            import kotlinx.serialization.json.buildJsonObject
            import kotlinx.serialization.json.put
            fun encode(): Any = buildJsonObject { put("key", "value") }
            """.trimIndent(),
        )
        val ktFile = KtCompiler().compile(file.parent, file)
        val rule = ForbiddenJsonEncodingInApplication(Config.empty)
        rule.visitFile(ktFile)
        assertTrue(rule.findings.isEmpty())
    }

    @Test
    fun jsonEncoding_allowsBuildJsonObjectInDomainMain() {
        val dir = Files.createTempDirectory("enclave-detekt")
        val file = dir.resolve("core/domain/src/main/kotlin/ToolParameters.kt")
        Files.createDirectories(file.parent)
        Files.writeString(
            file,
            """
            import kotlinx.serialization.json.buildJsonObject
            import kotlinx.serialization.json.put
            fun encode(): Any = buildJsonObject { put("key", "value") }
            """.trimIndent(),
        )
        val ktFile = KtCompiler().compile(file.parent, file)
        val rule = ForbiddenJsonEncodingInApplication(Config.empty)
        rule.visitFile(ktFile)
        assertTrue(rule.findings.isEmpty())
    }

    @Test
    fun jsonEncoding_allowsBuildJsonObjectInApplicationTests() {
        val dir = Files.createTempDirectory("enclave-detekt")
        val file = dir.resolve("core/application/src/test/kotlin/EncoderTest.kt")
        Files.createDirectories(file.parent)
        Files.writeString(
            file,
            """
            import kotlinx.serialization.json.buildJsonObject
            import kotlinx.serialization.json.put
            fun encode(): Any = buildJsonObject { put("key", "value") }
            """.trimIndent(),
        )
        val ktFile = KtCompiler().compile(file.parent, file)
        val rule = ForbiddenJsonEncodingInApplication(Config.empty)
        rule.visitFile(ktFile)
        assertTrue(rule.findings.isEmpty())
    }

    private fun jsonEncodingFindings(code: String): Int {
        val dir = Files.createTempDirectory("enclave-detekt")
        val file = dir.resolve("core/application/src/main/kotlin/Encoder.kt")
        Files.createDirectories(file.parent)
        Files.writeString(file, code)
        val ktFile = KtCompiler().compile(file.parent, file)
        val rule = ForbiddenJsonEncodingInApplication(Config.empty)
        rule.visitFile(ktFile)
        return rule.findings.size
    }

    @Test
    fun jsonEncoding_flagsJsonObjectConstructorInApplicationMain() {
        val findings =
            jsonEncodingFindings(
                """
                import kotlinx.serialization.json.JsonObject
                import kotlinx.serialization.json.JsonPrimitive
                fun encode(): Any = JsonObject(mapOf("key" to JsonPrimitive("value")))
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun jsonEncoding_flagsJsonArrayConstructorViaWildcardImport() {
        val findings =
            jsonEncodingFindings(
                """
                import kotlinx.serialization.json.*
                fun encode(): Any = JsonArray(listOf())
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun jsonEncoding_flagsEncodeToJsonElementInApplicationMain() {
        val findings =
            jsonEncodingFindings(
                """
                import kotlinx.serialization.json.Json
                import kotlinx.serialization.json.JsonElement
                fun encode(value: String): JsonElement = Json.encodeToJsonElement(value)
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun jsonEncoding_allowsLocalBuildJsonObjectHelper() {
        val findings =
            jsonEncodingFindings(
                """
                fun buildJsonObject(block: () -> Unit): Any { block(); return Any() }
                fun encode(): Any = buildJsonObject { }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun jsonEncoding_allowsJsonObjectTypeOnlyUsage() {
        val findings =
            jsonEncodingFindings(
                """
                import kotlinx.serialization.json.JsonObject
                fun read(value: Any): JsonObject? = value as? JsonObject
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun domainTypeInUiState_flagsDomainParamInAssignmentModel() {
        val dir = Files.createTempDirectory("enclave-detekt")
        val file =
            dir.resolve(
                "core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/component/assignment/AssignmentSelectionModels.kt",
            )
        Files.createDirectories(file.parent)
        Files.writeString(
            file,
            """
            import com.browntowndev.enclave.domain.model.inference.ApiProvider
            data class ApiModelAssetUi(val provider: ApiProvider)
            """.trimIndent(),
        )
        val ktFile = KtCompiler().compile(file.parent, file)
        val rule = ForbiddenDomainTypeInUiState(Config.empty)
        rule.visitFile(ktFile)
        assertEquals(1, rule.findings.size)
    }

    @Test
    fun domainTypeInUiState_allowsMirrorAndStringParamsInAssignmentModel() {
        val dir = Files.createTempDirectory("enclave-detekt")
        val file =
            dir.resolve(
                "core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/component/assignment/AssignmentSelectionModels.kt",
            )
        Files.createDirectories(file.parent)
        Files.writeString(
            file,
            """
            data class ApiModelAssetUi(val credentialsId: String, val provider: ApiProviderUi)
            enum class ApiProviderUi { OPENAI }
            """.trimIndent(),
        )
        val ktFile = KtCompiler().compile(file.parent, file)
        val rule = ForbiddenDomainTypeInUiState(Config.empty)
        rule.visitFile(ktFile)
        assertTrue(rule.findings.isEmpty())
    }

    // ---- ENC-651 blind-spot fixes ----

    private fun compileSnippet(
        relativePath: String,
        code: String,
    ): org.jetbrains.kotlin.psi.KtFile {
        val dir = Files.createTempDirectory("enclave-detekt")
        val file = dir.resolve(relativePath)
        Files.createDirectories(file.parent)
        Files.writeString(file, code)
        return KtCompiler().compile(file.parent, file)
    }

    @Test
    fun pathFilters_exemptRealCoreUiThemeAndComponentPaths() {
        assertTrue(EnclavePathFilters.isExempt("/repo/core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/theme/Theme.kt"))
        assertTrue(EnclavePathFilters.isExempt("/repo/core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/component/Foo.kt"))
        assertTrue(!EnclavePathFilters.isExempt("/repo/core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/model/Album.kt"))
    }

    @Test
    fun domainTypeInUiState_flagsDomainParamInCoreUiModelPath() {
        val ktFile =
            compileSnippet(
                "core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/model/AlbumSelectionItem.kt",
                """
                import com.browntowndev.enclave.domain.model.MemoryCategory
                data class AlbumSelectionItem(val category: MemoryCategory)
                """.trimIndent(),
            )
        val rule = ForbiddenDomainTypeInUiState(Config.empty)
        rule.visitFile(ktFile)
        assertEquals(1, rule.findings.size)
    }

    @Test
    fun domainTypeInUiState_flagsFeatureModelsFile() {
        val ktFile =
            compileSnippet(
                "feature/settings/src/main/kotlin/SettingsModels.kt",
                """
                import com.browntowndev.enclave.domain.model.MemoryCategory
                data class StoredMemory(val category: MemoryCategory)
                """.trimIndent(),
            )
        val rule = ForbiddenDomainTypeInUiState(Config.empty)
        rule.visitFile(ktFile)
        assertEquals(1, rule.findings.size)
    }

    @Test
    fun domainTypeInUiState_flagsUiStateClassInNonMatchingFile() {
        val ktFile =
            compileSnippet(
                "feature/chat/src/main/kotlin/SomeScreen.kt",
                """
                import com.browntowndev.enclave.domain.model.MemoryCategory
                data class ChatUiState(val category: MemoryCategory)
                """.trimIndent(),
            )
        val rule = ForbiddenDomainTypeInUiState(Config.empty)
        rule.visitFile(ktFile)
        assertEquals(1, rule.findings.size)
    }

    @Test
    fun domainTypeInComposable_flagsPrivateComposableWithDomainParam() {
        val ktFile =
            compileSnippet(
                "feature/download/src/main/kotlin/ModelDownloadScreen.kt",
                """
                import androidx.compose.runtime.Composable
                import com.browntowndev.enclave.domain.model.DownloadState
                @Composable
                private fun Progress(state: DownloadState) {}
                """.trimIndent(),
            )
        val rule = ForbiddenDomainTypeInComposable(Config.empty)
        rule.visitFile(ktFile)
        assertEquals(1, rule.findings.size)
    }

    @Test
    fun domainTypeInComposable_flagsInternalComposableWithDomainParam() {
        val ktFile =
            compileSnippet(
                "feature/download/src/main/kotlin/ModelDownloadScreen.kt",
                """
                import androidx.compose.runtime.Composable
                import com.browntowndev.enclave.domain.model.DownloadState
                @Composable
                internal fun Progress(state: DownloadState) {}
                """.trimIndent(),
            )
        val rule = ForbiddenDomainTypeInComposable(Config.empty)
        rule.visitFile(ktFile)
        assertEquals(1, rule.findings.size)
    }

    @Test
    fun domainTypeInComposable_flagsLambdaParamWithDomainType() {
        val ktFile =
            compileSnippet(
                "feature/download/src/main/kotlin/ModelDownloadScreen.kt",
                """
                import androidx.compose.runtime.Composable
                import com.browntowndev.enclave.domain.model.DownloadState
                @Composable
                fun Progress(onSelect: (DownloadState) -> Unit) {}
                """.trimIndent(),
            )
        val rule = ForbiddenDomainTypeInComposable(Config.empty)
        rule.visitFile(ktFile)
        assertEquals(1, rule.findings.size)
    }

    @Test
    fun domainTypeInComposable_allowsLambdaParamWithString() {
        val ktFile =
            compileSnippet(
                "feature/download/src/main/kotlin/ModelDownloadScreen.kt",
                """
                import androidx.compose.runtime.Composable
                import com.browntowndev.enclave.domain.model.DownloadState
                @Composable
                fun Progress(onSelect: (String) -> Unit) {}
                """.trimIndent(),
            )
        val rule = ForbiddenDomainTypeInComposable(Config.empty)
        rule.visitFile(ktFile)
        assertTrue(rule.findings.isEmpty())
    }

    @Test
    fun portInDelegate_flagsNonViewModelCoordinatorWithPortParam() {
        val ktFile =
            compileSnippet(
                "feature/chat/src/main/kotlin/FooCoordinator.kt",
                """
                class FooCoordinator(private val chatPort: ChatPort)
                """.trimIndent(),
            )
        val rule = ForbiddenPortInViewModel(Config.empty)
        rule.visitFile(ktFile)
        assertEquals(1, rule.findings.size)
    }

    @Test
    fun portInViewModel_allowsExemptLoggingPort() {
        val ktFile =
            compileSnippet(
                "feature/chat/src/main/kotlin/ChatViewModel.kt",
                """
                class ChatViewModel(private val loggingPort: LoggingPort)
                """.trimIndent(),
            )
        val rule = ForbiddenPortInViewModel(Config.empty)
        rule.visitFile(ktFile)
        assertTrue(rule.findings.isEmpty())
    }

    // ---- ENC-776: ForbiddenNonNullAssertion ----

    private fun nonNullAssertionFindings(
        relativePath: String,
        code: String,
    ): Int {
        val ktFile = compileSnippet(relativePath, code)
        val rule = ForbiddenNonNullAssertion(Config.empty)
        rule.visitFile(ktFile)
        return rule.findings.size
    }

    @Test
    fun nonNullAssertion_flagsBangBangInMainSources() {
        val findings =
            nonNullAssertionFindings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                fun f(value: String?): String = value!!
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun nonNullAssertion_flagsEachOccurrence() {
        val findings =
            nonNullAssertionFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                fun f(a: String?, b: String?): String = a!! + b!!
                """.trimIndent(),
            )
        assertEquals(2, findings)
    }

    @Test
    fun nonNullAssertion_allowsBangBangInTestSources() {
        val findings =
            nonNullAssertionFindings(
                "core/application/src/test/kotlin/ProbeTest.kt",
                """
                fun f(value: String?): String = value!!
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun nonNullAssertion_allowsSafeCallsAndElvisInMainSources() {
        val findings =
            nonNullAssertionFindings(
                "core/domain/src/main/kotlin/Probe.kt",
                """
                fun f(value: String?): String = value?.trim() ?: "fallback"
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun nonNullAssertion_ignoresExclamationInsideStrings() {
        val findings =
            nonNullAssertionFindings(
                "core/domain/src/main/kotlin/Probe.kt",
                """
                fun f(): String = "something is very wrong!!"
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    // ---- ENC-776: ForbiddenSystemClockInCore ----

    private fun systemClockFindings(
        relativePath: String,
        code: String,
    ): Int {
        val ktFile = compileSnippet(relativePath, code)
        val rule = ForbiddenSystemClockInCore(Config.empty)
        rule.visitFile(ktFile)
        return rule.findings.size
    }

    @Test
    fun systemClock_flagsCurrentTimeMillisInDomainMain() {
        val findings =
            systemClockFindings(
                "core/domain/src/main/kotlin/Probe.kt",
                """
                fun now(): Long = System.currentTimeMillis()
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun systemClock_flagsCurrentTimeMillisInApplicationMain() {
        val findings =
            systemClockFindings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                fun now(): Long = System.currentTimeMillis()
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun systemClock_flagsInstantNowInApplicationMain() {
        val findings =
            systemClockFindings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                import java.time.Instant
                fun now(): Instant = Instant.now()
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun systemClock_flagsFullyQualifiedInstantNowInDomainMain() {
        val findings =
            systemClockFindings(
                "core/domain/src/main/kotlin/Probe.kt",
                """
                fun now(): Any = java.time.Instant.now()
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun systemClock_flagsLocalDateTimeNowInDomainMain() {
        val findings =
            systemClockFindings(
                "core/domain/src/main/kotlin/Probe.kt",
                """
                import java.time.LocalDateTime
                fun now(): LocalDateTime = LocalDateTime.now()
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun systemClock_allowsSystemClockInInfrastructureMain() {
        val findings =
            systemClockFindings(
                "core/infrastructure/data/src/main/kotlin/Probe.kt",
                """
                fun now(): Long = System.currentTimeMillis()
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun systemClock_allowsSystemClockInFeatureMain() {
        val findings =
            systemClockFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                fun now(): Long = System.currentTimeMillis()
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun systemClock_allowsInjectedClockInCoreMain() {
        val findings =
            systemClockFindings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                class Probe(private val clock: Clock) {
                    fun now(): Long = clock.currentTimeMillis()
                }
                interface Clock { fun currentTimeMillis(): Long }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun systemClock_exemptsClockDefinitionFile() {
        val findings =
            systemClockFindings(
                "core/domain/src/main/kotlin/com/browntowndev/enclave/domain/util/Clock.kt",
                """
                class SystemClock {
                    fun currentTimeMillis(): Long = System.currentTimeMillis()
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    // ---- ENC-777: ForbiddenDirectAndroidLog ----

    private fun directAndroidLogFindings(
        relativePath: String,
        code: String,
    ): Int {
        val ktFile = compileSnippet(relativePath, code)
        val rule = ForbiddenDirectAndroidLog(Config.empty)
        rule.visitFile(ktFile)
        return rule.findings.size
    }

    @Test
    fun directAndroidLog_flagsLogImportInMainSource() {
        val findings =
            directAndroidLogFindings(
                "core/infrastructure/data/src/main/kotlin/Probe.kt",
                """
                import android.util.Log
                fun f() { Log.d("Tag", "hello") }
                """.trimIndent(),
            )
        assertEquals(2, findings)
    }

    @Test
    fun directAndroidLog_flagsFullyQualifiedLogCallInMainSource() {
        val findings =
            directAndroidLogFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                fun f() { android.util.Log.w("Tag", "hello") }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun directAndroidLog_flagsEachLogLevelInMainSource() {
        val findings =
            directAndroidLogFindings(
                "core/infrastructure/inference/src/main/kotlin/Probe.kt",
                """
                import android.util.Log
                fun f(e: Exception) {
                    Log.v("T", "a")
                    Log.i("T", "b")
                    Log.e("T", "c", e)
                    Log.wtf("T", "d")
                }
                """.trimIndent(),
            )
        assertEquals(5, findings)
    }

    @Test
    fun directAndroidLog_allowsLoggingPortInMainSource() {
        val findings =
            directAndroidLogFindings(
                "core/infrastructure/data/src/main/kotlin/Probe.kt",
                """
                import com.browntowndev.enclave.core.logging.LoggingPort
                class Probe(private val loggingPort: LoggingPort) {
                    fun f() { loggingPort.debug("Tag", "hello") }
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun directAndroidLog_allowsLogInTestSource() {
        val findings =
            directAndroidLogFindings(
                "core/infrastructure/data/src/test/kotlin/ProbeTest.kt",
                """
                import android.util.Log
                fun f() { Log.d("Tag", "hello") }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun directAndroidLog_allowsAndroidLoggingAdapter() {
        val findings =
            directAndroidLogFindings(
                "core/infrastructure/inference/src/main/kotlin/com/browntowndev/enclave/core/" +
                    "infrastructure/inference/AndroidLoggingAdapter.kt",
                """
                import android.util.Log
                fun f() { Log.d("Tag", "hello") }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun directAndroidLog_allowsGlobalErrorHandler() {
        val findings =
            directAndroidLogFindings(
                "core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/error/GlobalErrorHandler.kt",
                """
                import android.util.Log
                fun f(e: Exception) { Log.e("Tag", "hello", e) }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun directAndroidLog_ignoresUnrelatedLogReceiverInMainSource() {
        val findings =
            directAndroidLogFindings(
                "core/infrastructure/data/src/main/kotlin/Probe.kt",
                """
                class AuditLog { fun d(tag: String, message: String) {} }
                fun f(log: AuditLog) { log.d("Tag", "hello") }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    // ---- ENC-778: ForbiddenBlanketSuppression ----

    private fun blanketSuppressionFindings(
        relativePath: String,
        code: String,
    ): Int {
        val ktFile = compileSnippet(relativePath, code)
        val rule = ForbiddenBlanketSuppression(Config.empty)
        rule.visitFile(ktFile)
        return rule.findings.size
    }

    @Test
    fun blanketSuppression_flagsFileHeaderWithMoreThanThreeRuleIds() {
        val findings =
            blanketSuppressionFindings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                @file:Suppress("MaxLineLength", "MagicNumber", "LongMethod", "LargeClass")

                package probe

                class Probe
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun blanketSuppression_allowsFileHeaderWithThreeOrFewerRuleIds() {
        val findings =
            blanketSuppressionFindings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                @file:Suppress("MaxLineLength", "MagicNumber", "LongMethod")

                package probe

                class Probe
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun blanketSuppression_flagsSplitFileHeadersExceedingCapInAggregate() {
        val findings =
            blanketSuppressionFindings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                @file:Suppress("MaxLineLength", "MagicNumber", "LongMethod")
                @file:Suppress("LargeClass", "LongParameterList", "TooManyFunctions")

                package probe

                class Probe
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun blanketSuppression_allowsSplitFileHeadersWithinCapInAggregate() {
        val findings =
            blanketSuppressionFindings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                @file:Suppress("MaxLineLength", "MagicNumber")
                @file:Suppress("LongMethod")

                package probe

                class Probe
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun blanketSuppression_flagsEnclaveRuleSuppressionInMainSources() {
        val findings =
            blanketSuppressionFindings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                @file:Suppress("ForbiddenNonNullAssertion")

                package probe

                class Probe
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun blanketSuppression_flagsEnclaveRuleSuppressionOnADeclarationInMainSources() {
        val findings =
            blanketSuppressionFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                @Suppress("ForbiddenDomainLogging")
                class Probe
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun blanketSuppression_allowsForbiddenMockKInTestsSuppressionInTestSources() {
        val findings =
            blanketSuppressionFindings(
                "core/infrastructure/data/src/test/kotlin/ProbeTest.kt",
                """
                @file:Suppress("ForbiddenMockKInTests")

                package probe

                class ProbeTest
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun blanketSuppression_flagsForbiddenMockKInTestsSuppressionInMainSources() {
        val findings =
            blanketSuppressionFindings(
                "core/infrastructure/data/src/main/kotlin/Probe.kt",
                """
                @file:Suppress("ForbiddenMockKInTests")

                package probe

                class Probe
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun blanketSuppression_allowsOrdinarySingleRuleSuppressionOnADeclaration() {
        val findings =
            blanketSuppressionFindings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                class Probe {
                    @Suppress("LongMethod")
                    fun f() {}
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun repositoryInDelegate_flagsNonViewModelClassWithRepositoryParam() {
        val ktFile =
            compileSnippet(
                "feature/chat/src/main/kotlin/FooDelegate.kt",
                """
                class FooDelegate(private val repo: ChatRepository)
                """.trimIndent(),
            )
        val rule = ForbiddenRepositoryInViewModel(Config.empty)
        rule.visitFile(ktFile)
        assertEquals(1, rule.findings.size)
    }
}
