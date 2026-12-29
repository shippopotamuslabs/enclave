package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import io.github.detekt.parser.KtCompiler
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files

class EnclaveRulesTest {
    @Test
    fun provider_registersAllThirtyThreeRules() {
        val ruleSet = EnclaveRuleSetProvider().instance(Config.empty)
        assertEquals(33, ruleSet.rules.size)
        assertEquals("enclave", ruleSet.id)
        val ruleIds = ruleSet.rules.map { it.ruleId }.toSet()
        assertTrue(ForbiddenSharedGraphViewModel.RULE_ID in ruleIds)
        assertTrue(ForbiddenMultiplePublicStateFlowsInViewModel.RULE_ID in ruleIds)
        assertTrue(ForbiddenEagerStateInInViewModel.RULE_ID in ruleIds)
        assertTrue(ForbiddenManualFlowMirroringInViewModel.RULE_ID in ruleIds)
        assertTrue(ForbiddenCombinePyramidInViewModel.RULE_ID in ruleIds)
        assertTrue(ForbiddenThreadSleepAndGlobalScope.RULE_ID in ruleIds)
        assertTrue(ForbiddenMutableUiState.RULE_ID in ruleIds)
        assertTrue(ForbiddenAndroidTypesInUiState.RULE_ID in ruleIds)
        assertTrue(ForbiddenNonLifecycleCollectAsState.RULE_ID in ruleIds)
        assertTrue(ForbiddenSharedFlowForEvents.RULE_ID in ruleIds)
        assertTrue(RequireStableKeysInLazyLists.RULE_ID in ruleIds)
        assertTrue(ForbiddenJUnit4InTests.RULE_ID in ruleIds)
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
    ): Int = countFindings(ForbiddenMaterialComposeInFeatures(Config.empty), "$relativeDir/Probe.kt", code)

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

    private fun jsonEncodingFindings(code: String): Int =
        countFindings(ForbiddenJsonEncodingInApplication(Config.empty), "core/application/src/main/kotlin/Encoder.kt", code)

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
    fun portInViewModel_rejectsRemovedExceptionalFailurePort() {
        val ktFile =
            compileSnippet(
                "app/src/main/kotlin/AutomaticErrorTrackingGateImpl.kt",
                """
                class AutomaticErrorTrackingCoordinator(private val exceptionalFailurePort: ExceptionalFailurePort)
                """.trimIndent(),
            )
        val rule = ForbiddenPortInViewModel(Config.empty)
        rule.visitFile(ktFile)
        assertEquals(1, rule.findings.size)
    }

    @Test
    fun portInViewModel_allowsExemptLocalLoggingPort() {
        val ktFile =
            compileSnippet(
                "app/src/main/kotlin/TelemetryLoggingAdapter.kt",
                """
                class TelemetryLoggingAdapter(private val localLoggingPort: LocalLoggingPort)
                """.trimIndent(),
            )
        val rule = ForbiddenPortInViewModel(Config.empty)
        rule.visitFile(ktFile)
        assertTrue(rule.findings.isEmpty())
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
    ): Int = countFindings(ForbiddenNonNullAssertion(Config.empty), relativePath, code)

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
    ): Int = countFindings(ForbiddenSystemClockInCore(Config.empty), relativePath, code)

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
    fun systemClock_flagsCurrentTimeMillisInTelemetryGateMain() {
        val findings =
            systemClockFindings(
                "core/telemetry-gate/src/main/kotlin/Probe.kt",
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
    ): Int = countFindings(ForbiddenDirectAndroidLog(Config.empty), relativePath, code)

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
    ): Int = countFindings(ForbiddenBlanketSuppression(Config.empty), relativePath, code)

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

    // ---- ENC-775 SwallowedCancellationInSuspend ----

    private fun swallowedCancellationFindings(code: String): Int {
        val ktFile = compileSnippet("feature/chat/src/main/kotlin/Probe.kt", code)
        val rule = SwallowedCancellationInSuspend(Config.empty)
        rule.visitFile(ktFile)
        return rule.findings.size
    }

    @Test
    fun swallowedCancellation_flagsRunCatchingInSuspendFun() {
        val findings =
            swallowedCancellationFindings(
                """
                suspend fun f(): Int {
                    val r = runCatching { g() }
                    return r.getOrNull() ?: 0
                }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun swallowedCancellation_flagsCatchExceptionWithoutRethrowInSuspendFun() {
        val findings =
            swallowedCancellationFindings(
                """
                suspend fun f() {
                    try { g() } catch (e: Exception) { h(e) }
                }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun swallowedCancellation_flagsRunCatchingInLaunchLambda() {
        val findings =
            swallowedCancellationFindings(
                """
                fun f(scope: Scope) {
                    scope.launch { runCatching { g() } }
                }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun swallowedCancellation_flagsCatchThrowableInAsyncLambda() {
        val findings =
            swallowedCancellationFindings(
                """
                fun f(scope: Scope) {
                    scope.async {
                        try { g() } catch (t: Throwable) { h(t) }
                    }
                }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun swallowedCancellation_allowsSuspendRunCatchingInSuspendFun() {
        val findings =
            swallowedCancellationFindings(
                """
                suspend fun f(): Int {
                    val r = suspendRunCatching { g() }
                    return r.getOrNull() ?: 0
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun swallowedCancellation_allowsCatchExceptionWithCancellationCatchFirst() {
        val findings =
            swallowedCancellationFindings(
                """
                suspend fun f() {
                    try {
                        g()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        h(e)
                    }
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun swallowedCancellation_allowsCatchExceptionWithIsGuardRethrow() {
        val findings =
            swallowedCancellationFindings(
                """
                suspend fun f() {
                    try {
                        g()
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        h(e)
                    }
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun swallowedCancellation_allowsCatchIOExceptionInSuspendFun() {
        val findings =
            swallowedCancellationFindings(
                """
                suspend fun f() {
                    try { g() } catch (e: IOException) { h(e) }
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun swallowedCancellation_allowsRunCatchingInNonSuspendFun() {
        val findings =
            swallowedCancellationFindings(
                """
                fun f(): Int {
                    val r = runCatching { g() }
                    return r.getOrNull() ?: 0
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun swallowedCancellation_allowsCatchExceptionInNonSuspendFun() {
        val findings =
            swallowedCancellationFindings(
                """
                fun f() {
                    try { g() } catch (e: Exception) { h(e) }
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    // ---- ENC-281 ForbiddenTelemetrySdkOutsideRouter ----

    private fun telemetrySdkFindings(
        relativePath: String,
        code: String,
    ): Int {
        val ktFile = compileSnippet(relativePath, code)
        val rule = ForbiddenTelemetrySdkOutsideRouter(Config.empty)
        rule.visitFile(ktFile)
        return rule.findings.size
    }

    @Test
    fun telemetrySdk_flagsCrashlyticsImportInFeatureMain() {
        val findings =
            telemetrySdkFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                import com.google.firebase.crashlytics.FirebaseCrashlytics
                fun f() { FirebaseCrashlytics.getInstance() }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun telemetrySdk_flagsOtelImportInInferenceMain() {
        val findings =
            telemetrySdkFindings(
                "core/infrastructure/inference/src/main/kotlin/Probe.kt",
                """
                import io.opentelemetry.api.GlobalOpenTelemetry
                fun f() { GlobalOpenTelemetry.get() }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun telemetrySdk_allowsCrashlyticsImportInDataTelemetryRouter() {
        val findings =
            telemetrySdkFindings(
                "core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/core/infrastructure/data/telemetry/TelemetryRouter.kt",
                """
                import com.google.firebase.crashlytics.FirebaseCrashlytics
                fun f() { FirebaseCrashlytics.getInstance() }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun crashBoundaryImpl_isAllowlistedForCrashlyticsAndAppShellPorts() {
        val suffix = "/app/src/main/kotlin/com/browntowndev/enclave/app/telemetry/CrashBoundaryImpl.kt"
        assertTrue(suffix in TelemetryPolicyAllowlists.CRASHLYTICS_ALLOWED_SUFFIXES)
        assertTrue(suffix in ForbiddenPortInViewModel.ALLOWLISTED_FILE_SUFFIXES)
    }

    @Test
    fun telemetrySdk_allowsOtelImportInDataRemoteTelemetryEmitter() {
        val findings =
            telemetrySdkFindings(
                "core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/core/infrastructure/data/remote/telemetry/OtelTelemetryEmitter.kt",
                """
                import io.opentelemetry.api.GlobalOpenTelemetry
                fun f() { GlobalOpenTelemetry.get() }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun telemetrySdk_flagsCrashlyticsImportInSiblingEmitterPackageFile() {
        val findings =
            telemetrySdkFindings(
                "core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/core/infrastructure/data/remote/telemetry/OtelTelemetryEmitter.kt",
                """
                import com.google.firebase.crashlytics.FirebaseCrashlytics
                fun f() { FirebaseCrashlytics.getInstance() }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun telemetrySdk_flagsOtelImportInRouterFile() {
        val findings =
            telemetrySdkFindings(
                "core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/core/infrastructure/data/telemetry/TelemetryRouter.kt",
                """
                import io.opentelemetry.api.GlobalOpenTelemetry
                fun f() { GlobalOpenTelemetry.get() }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun telemetrySdk_flagsCrashlyticsImportInBootstrapFile() {
        val findings =
            telemetrySdkFindings(
                "app/src/main/kotlin/com/browntowndev/enclave/app/telemetry/OtelSdkInitializer.kt",
                """
                import com.google.firebase.crashlytics.FirebaseCrashlytics
                fun f() { FirebaseCrashlytics.getInstance() }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun telemetrySdk_allowsOtelImportInOtelSdkInitializerBootstrap() {
        val findings =
            telemetrySdkFindings(
                "app/src/main/kotlin/com/browntowndev/enclave/app/telemetry/OtelSdkInitializer.kt",
                """
                import io.opentelemetry.android.agent.OpenTelemetryRumInitializer
                fun f() { OpenTelemetryRumInitializer.initialize }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun telemetrySdk_skipsCrashlyticsImportInTestSources() {
        val findings =
            telemetrySdkFindings(
                "feature/chat/src/test/kotlin/ProbeTest.kt",
                """
                import com.google.firebase.crashlytics.FirebaseCrashlytics
                fun f() { FirebaseCrashlytics.getInstance() }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    // ---- ENC-777 ForbiddenDirectAndroidLog ----

    @Test
    fun directAndroidLog_flagsLogCallInFeatureMain() {
        val findings =
            directAndroidLogFindings(
                "feature/download/src/main/kotlin/Probe.kt",
                """
                import android.util.Log
                fun f() { Log.d("Probe", "hello") }
                """.trimIndent(),
            )
        assertEquals(2, findings)
    }

    @Test
    fun directAndroidLog_flagsAndroidLogImportInInfraMain() {
        val findings =
            directAndroidLogFindings(
                "core/infrastructure/data/src/main/kotlin/Probe.kt",
                """
                import android.util.Log
                fun f(): Int = Log.hashCode()
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun directAndroidLog_flagsFullyQualifiedLogCallInMain() {
        val findings =
            directAndroidLogFindings(
                "core/infrastructure/inference/src/main/kotlin/Probe.kt",
                """
                fun f() { android.util.Log.w("Probe", "hello") }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun directAndroidLog_allowsLoggingPortCallInMain() {
        val findings =
            directAndroidLogFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                fun f(loggingPort: LoggingPort) { loggingPort.error("Probe", "hello") }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun directAndroidLog_allowsAllowlistedAdapterFiles() {
        val adapterFindings =
            directAndroidLogFindings(
                "core/infrastructure/inference/src/main/kotlin/com/browntowndev/enclave/core/infrastructure/inference/AndroidLoggingAdapter.kt",
                """
                import android.util.Log
                fun f() { Log.e("Probe", "hello") }
                """.trimIndent(),
            )
        assertEquals(0, adapterFindings)
        val handlerFindings =
            directAndroidLogFindings(
                "core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/error/GlobalErrorHandler.kt",
                """
                import android.util.Log
                fun f() { Log.e("Probe", "hello") }
                """.trimIndent(),
            )
        assertEquals(0, handlerFindings)
    }

    @Test
    fun directAndroidLog_skipsLogCallInTestSources() {
        val findings =
            directAndroidLogFindings(
                "feature/chat/src/test/kotlin/ProbeTest.kt",
                """
                import android.util.Log
                fun f() { Log.d("Probe", "hello") }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    // ---- ENC-781 ForbiddenPortInViewModel: field injection + legacy names ----

    private fun portInViewModelFindings(
        relativePath: String,
        code: String,
    ): Int {
        val ktFile = compileSnippet(relativePath, code)
        val rule = ForbiddenPortInViewModel(Config.empty)
        rule.visitFile(ktFile)
        return rule.findings.size
    }

    @Test
    fun portInViewModel_flagsInjectPropertyWithPortType() {
        val findings =
            portInViewModelFindings(
                "feature/chat/src/main/kotlin/ChatViewModel.kt",
                """
                import javax.inject.Inject
                class ChatViewModel {
                    @Inject lateinit var chatPort: ChatPort
                }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun portInViewModel_flagsPortConstructorParams() {
        val findings =
            portInViewModelFindings(
                "feature/chat/src/main/kotlin/ChatViewModel.kt",
                """
                class ChatViewModel(private val authManager: AuthManagerPort)
                class VoiceViewModel(private val session: LiveVoiceSessionPort)
                """.trimIndent(),
            )
        assertEquals(2, findings)
    }

    @Test
    fun portInViewModel_allowsExemptPortInjectProperty() {
        val findings =
            portInViewModelFindings(
                "feature/chat/src/main/kotlin/ChatViewModel.kt",
                """
                import javax.inject.Inject
                class ChatViewModel {
                    @Inject lateinit var loggingPort: LoggingPort
                    @Inject lateinit var localLoggingPort: LocalLoggingPort
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun portInViewModel_allowsInjectUseCaseProperty() {
        val findings =
            portInViewModelFindings(
                "feature/chat/src/main/kotlin/ChatViewModel.kt",
                """
                import javax.inject.Inject
                class ChatViewModel {
                    @Inject lateinit var sendMessage: SendMessageUseCase
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    // ---- ENC-781 ForbiddenDomainLogging: application scope ----

    @Test
    fun domainLogging_flagsLoggingPortInApplicationMain() {
        val findings =
            run {
                val ktFile =
                    compileSnippet(
                        "core/application/src/main/kotlin/SecretLogger.kt",
                        """
                        import com.browntowndev.enclave.core.logging.LoggingPort
                        class SecretLogger(private val loggingPort: LoggingPort)
                        """.trimIndent(),
                    )
                val rule = ForbiddenDomainLogging(Config.empty)
                rule.visitFile(ktFile)
                rule.findings.size
            }
        assertEquals(2, findings)
    }

    @Test
    fun domainLogging_flagsLoggingPortInTelemetryGateMain() {
        val findings =
            run {
                val ktFile =
                    compileSnippet(
                        "core/telemetry-gate/src/main/kotlin/SecretLogger.kt",
                        """
                        import com.browntowndev.enclave.core.logging.LoggingPort
                        class SecretLogger(private val loggingPort: LoggingPort)
                        """.trimIndent(),
                    )
                val rule = ForbiddenDomainLogging(Config.empty)
                rule.visitFile(ktFile)
                rule.findings.size
            }
        assertEquals(2, findings)
    }

    // ---- ENC-781 ForbiddenDomainTypeInComposable: component scope + bodies ----

    private fun domainTypeInComposableFindings(
        relativePath: String,
        code: String,
    ): Int {
        val ktFile = compileSnippet(relativePath, code)
        val rule = ForbiddenDomainTypeInComposable(Config.empty)
        rule.visitFile(ktFile)
        return rule.findings.size
    }

    @Test
    fun domainTypeInComposable_flagsDomainParamInCoreUiComponent() {
        val findings =
            domainTypeInComposableFindings(
                "core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/component/FullscreenMediaViewer.kt",
                """
                import androidx.compose.runtime.Composable
                import com.browntowndev.enclave.domain.model.download.DownloadState
                @Composable
                fun FullscreenMediaViewer(state: DownloadState) {}
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun domainTypeInComposable_flagsDomainReferenceInFeatureBody() {
        val findings =
            domainTypeInComposableFindings(
                "feature/studio/src/main/kotlin/GalleryScreen.kt",
                """
                import androidx.compose.runtime.Composable
                import com.browntowndev.enclave.domain.model.download.DownloadState
                @Composable
                fun GalleryScreen() {
                    val current = DownloadState.Ready
                }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun domainTypeInComposable_allowsExemptMediaCapabilityInComponent() {
        val findings =
            domainTypeInComposableFindings(
                "core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/component/FullscreenMediaViewer.kt",
                """
                import androidx.compose.runtime.Composable
                import com.browntowndev.enclave.domain.model.config.MediaCapability
                @Composable
                fun FullscreenMediaViewer(mediaType: MediaCapability) {
                    val isVideo = mediaType == MediaCapability.VIDEO
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun domainTypeInComposable_flagsDomainTypeInDefaultValue() {
        val findings =
            domainTypeInComposableFindings(
                "feature/settings/src/main/kotlin/LiveVoiceConfigureScreen.kt",
                """
                import androidx.compose.runtime.Composable
                import com.browntowndev.enclave.domain.model.download.DownloadState
                @Composable
                fun ConfigureScreen(label: String = DownloadState.Ready.name) {}
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun domainTypeInComposable_flagsDomainConstructorInDefaultValue() {
        val findings =
            domainTypeInComposableFindings(
                "feature/download/src/main/kotlin/ModelDownloadScreen.kt",
                """
                import androidx.compose.runtime.Composable
                import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
                @Composable
                fun ModelDownloadScreen(state: Any = DownloadModelsResult(emptyMap())) {}
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun domainTypeInComposable_allowsDomainReferenceInNonComposable() {
        val findings =
            domainTypeInComposableFindings(
                "feature/studio/src/main/kotlin/GalleryScreen.kt",
                """
                import com.browntowndev.enclave.domain.model.config.MediaCapability
                fun helper(): MediaCapability = MediaCapability.VIDEO
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    // ---- ENC-781 ForbiddenJsonEncodingInApplication: decode + domain + feature ----

    private fun jsonWireFindings(
        relativePath: String,
        code: String,
    ): Int {
        val ktFile = compileSnippet(relativePath, code)
        val rule = ForbiddenJsonEncodingInApplication(Config.empty)
        rule.visitFile(ktFile)
        return rule.findings.size
    }

    @Test
    fun jsonWire_flagsParseToJsonElementInApplicationMain() {
        val findings =
            jsonWireFindings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                import kotlinx.serialization.json.Json
                fun decode(raw: String): Any = Json.parseToJsonElement(raw)
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun jsonWire_flagsBuildJsonObjectInTelemetryGateMain() {
        val findings =
            jsonWireFindings(
                "core/telemetry-gate/src/main/kotlin/Probe.kt",
                """
                import kotlinx.serialization.json.buildJsonObject
                import kotlinx.serialization.json.put
                fun encode(): Any = buildJsonObject { put("key", "value") }
                """.trimIndent(),
            )
        assertEquals(2, findings)
    }

    @Test
    fun jsonWire_flagsDecodeFromStringInApplicationMain() {
        val findings =
            jsonWireFindings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                import kotlinx.serialization.decodeFromString
                import kotlinx.serialization.json.Json
                fun decode(raw: String): String = Json.decodeFromString(raw)
                """.trimIndent(),
            )
        assertEquals(2, findings)
    }

    @Test
    fun jsonWire_flagsBuildJsonObjectInDomainMainOutsideAllowlist() {
        val findings =
            jsonWireFindings(
                "core/domain/src/main/kotlin/com/browntowndev/enclave/domain/util/Probe.kt",
                """
                import kotlinx.serialization.json.buildJsonObject
                import kotlinx.serialization.json.put
                fun encode(): Any = buildJsonObject { put("key", "value") }
                """.trimIndent(),
            )
        assertEquals(2, findings)
    }

    @Test
    fun jsonWire_allowsToolParametersInDomainMain() {
        val findings =
            jsonWireFindings(
                "core/domain/src/main/kotlin/com/browntowndev/enclave/domain/model/inference/ToolParameters.kt",
                """
                import kotlinx.serialization.json.buildJsonObject
                import kotlinx.serialization.json.put
                fun encode(): Any = buildJsonObject { put("key", "value") }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun jsonWire_flagsBuildJsonObjectInFeatureMain() {
        val findings =
            jsonWireFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                import kotlinx.serialization.json.buildJsonObject
                import kotlinx.serialization.json.put
                fun encode(): Any = buildJsonObject { put("key", "value") }
                """.trimIndent(),
            )
        assertEquals(2, findings)
    }

    @Test
    fun jsonWire_flagsParseToJsonElementInFeatureMain() {
        val findings =
            jsonWireFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                import kotlinx.serialization.json.Json
                fun decode(raw: String): Any = Json.parseToJsonElement(raw)
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun jsonWire_allowsParseToJsonElementInInfrastructureMain() {
        val findings =
            jsonWireFindings(
                "core/infrastructure/data/src/main/kotlin/Probe.kt",
                """
                import kotlinx.serialization.json.Json
                fun decode(raw: String): Any = Json.parseToJsonElement(raw)
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun directAndroidLog_flagsTypealiasAndAllowsDebugLog() {
        val aliasFindings =
            directAndroidLogFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                typealias ALog = android.util.Log
                """.trimIndent(),
            )
        assertEquals(1, aliasFindings)

        val debugLogFindings =
            directAndroidLogFindings(
                "core/support/debuglog/src/main/kotlin/com/browntowndev/enclave/core/support/debuglog/DebugLog.kt",
                """
                import android.util.Log
                fun f() { Log.d("Tag", "ok") }
                """.trimIndent(),
            )
        assertEquals(0, debugLogFindings)

        val wildcardFindings =
            directAndroidLogFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                import android.util.*
                """.trimIndent(),
            )
        assertEquals(1, wildcardFindings)

        val androidPrintPkgFindings =
            directAndroidLogFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                package android.print
                class Doc
                """.trimIndent(),
            )
        assertEquals(0, androidPrintPkgFindings)
    }

    @Test
    fun domainLogging_flagsDebugLogAndTelemetryInDomainAndDebugLogInApplication() {
        val domainFile =
            compileSnippet(
                "core/domain/src/main/kotlin/Probe.kt",
                """
                import com.browntowndev.enclave.core.support.debuglog.DebugLog
                import com.browntowndev.enclave.core.support.debuglog.DebugLog.d
                import com.browntowndev.enclave.application.telemetry.*
                import com.browntowndev.enclave.application.telemetry.Telemetry
                class Probe(val telemetry: Telemetry) {
                    fun run() { DebugLog.d("t", "m") }
                }
                """.trimIndent(),
            )
        val domainRule = ForbiddenDomainLogging(Config.empty)
        domainRule.visitFile(domainFile)
        assertEquals(6, domainRule.findings.size)

        val appFile =
            compileSnippet(
                "core/application/src/main/kotlin/Probe.kt",
                """
                import com.browntowndev.enclave.core.support.debuglog.*
                import com.browntowndev.enclave.core.support.debuglog.DebugLog
                import com.browntowndev.enclave.application.telemetry.Telemetry
                class Probe(val telemetry: Telemetry)
                """.trimIndent(),
            )
        val appRule = ForbiddenDomainLogging(Config.empty)
        appRule.visitFile(appFile)
        assertEquals(2, appRule.findings.size)
    }
}
