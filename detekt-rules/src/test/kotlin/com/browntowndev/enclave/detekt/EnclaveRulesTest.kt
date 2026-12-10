package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import io.github.detekt.parser.KtCompiler
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files

class EnclaveRulesTest {
    @Test
    fun provider_registersAllTenRules() {
        val ruleSet = EnclaveRuleSetProvider().instance(Config.empty)
        assertEquals(10, ruleSet.rules.size)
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
    fun domainTypeInUiState_flagsDomainParamInAssignmentModel() {
        val dir = Files.createTempDirectory("enclave-detekt")
        val file =
            dir.resolve(
                "core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/presentation/ui/component/assignment/AssignmentSelectionModels.kt",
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
                "core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/presentation/ui/component/assignment/AssignmentSelectionModels.kt",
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
}
