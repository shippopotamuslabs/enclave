package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.KoModifier
import com.lemonappdev.konsist.api.container.KoScope
import com.lemonappdev.konsist.api.declaration.KoClassDeclaration
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Cross-module real-AST core checks for Enclave (ENC-784 slice 1).
 *
 * The `:core:domain` and application-class (`:core:application` plus
 * `:core:telemetry-gate`, ENC-1173) production sources are loaded
 * once with Konsist and every check below runs over that scope:
 * 1. Outbound port interfaces end with `*Port`.
 * 2. Single-operation `@Inject` use cases end with `*UseCase`.
 * 3. `:core:domain` stays free of `javax.inject` and `java.io.File`.
 * 4. Application-class modules (`:core:application` plus
 *    `:core:telemetry-gate`) stay free of `java.io.File` and `javax.crypto`.
 *
 * Scope definitions are deliberate and census-backed (pre-change counts):
 * - Ports: top-level non-sealed interfaces under `application/port/`
 *   (149 declarations). Sealed interfaces are event/state payload
 *   hierarchies, not outbound service contracts, and stay out of scope
 *   (5 today: `AuthState`, `AgentLoopEvent`, `InferenceEvent`,
 *   `LiveVoiceEvent`, `RealtimeCaptureEvent`). Nested interfaces stay
 *   out of scope (1 today: `FileDownloaderPort.ProgressCallback`).
 * - Use cases: only the clean subset is encoded — top-level concrete
 *   classes (not `data`/`sealed`/`enum`/`abstract`/`value`) whose primary
 *   constructor carries `@Inject` and which declare their own
 *   `operator fun invoke` (239 of 361 top-level classes). The remaining
 *   shapes are the open ENC-789 design question (stateful
 *   `@Inject` services without `invoke`, plural `*UseCases` facades and
 *   `*UseCaseImpl` interface implementations, invoke-only helpers
 *   without `@Inject`) and are reported in the PR body, not encoded.
 * - Forbidden imports: checked over import directives plus references
 *   in comment/string-stripped body text (template interpolations
 *   preserved), so no spelling slips past: fully-qualified
 *   (`java.io.File(...)`, `@javax.inject.Inject`), the `kotlin.io.File`
 *   typealias (also a default import, so unqualified `File` tokens are
 *   forbidden outright), and package aliases (`import java.io as io`,
 *   `import javax as j` — the bare package imports are forbidden).
 *   Forbidding `javax.inject.*` subsumes the `@Inject` / `@Named` /
 *   `@Singleton` annotations. Known violations live only in named
 *   exemptions below, each with its reason; removing an exemption entry
 *   passes automatically, adding a new violation anywhere else fails
 *   the architecture test.
 */
class CoreArchitectureKonsistTest {
    private val domainScope: KoScope by lazy {
        ArchitectureTestSupport.loadScope("core/domain/src/main/kotlin")
    }
    // ENC-1173: the application-like scope covers both application-class
    // modules' main sources (see ArchitectureTestSupport.APPLICATION_CLASS_MODULES).
    // The port/usecase slices below still key on the unchanged package paths.
    private val applicationScope: KoScope by lazy {
        ArchitectureTestSupport.loadModuleScopes(
            ArchitectureTestSupport.APPLICATION_CLASS_MODULES,
            includeTestSources = false,
        )
    }
    private val portScope: KoScope by lazy {
        applicationScope.slice { file ->
            ArchitectureTestSupport.normalizedPath(file.path).contains("/application/port/")
        }
    }
    private val useCaseScope: KoScope by lazy {
        applicationScope.slice { file ->
            ArchitectureTestSupport.normalizedPath(file.path).contains("/application/usecase/")
        }
    }

    @Test
    fun `core AST scopes load domain and application-class module sources`() {
        assertTrue(domainScope.files.isNotEmpty(), "Expected domain Kotlin files to be loaded")
        assertTrue(
            applicationScope.files.isNotEmpty(),
            "Expected application-class module Kotlin files to be loaded",
        )
        assertTrue(portScope.files.isNotEmpty(), "Expected application-class port files to be loaded")
        assertTrue(useCaseScope.files.isNotEmpty(), "Expected application-class usecase files to be loaded")
        assertTrue(
            applicationScope.files.any { file -> file.path.endsWith("ChatPort.kt") },
            "Expected ChatPort.kt in application-class scope",
        )
        assertTrue(
            applicationScope.files.any { file -> file.path.endsWith("TelemetryEventPort.kt") },
            "Expected TelemetryEventPort.kt in application-class scope",
        )
        assertTrue(
            applicationScope.files.any { file -> file.path.endsWith("EmitOperationOutcomeUseCase.kt") },
            "Expected EmitOperationOutcomeUseCase.kt in application-class scope",
        )
        assertTrue(
            portScope.files.any { file -> file.path.endsWith("TelemetryEventPort.kt") },
            "Expected TelemetryEventPort.kt in application-class port slice",
        )
        assertTrue(
            useCaseScope.files.any { file -> file.path.endsWith("EmitOperationOutcomeUseCase.kt") },
            "Expected EmitOperationOutcomeUseCase.kt in application-class usecase slice",
        )
    }

    @Test
    fun `outbound port interfaces end with Port`() {
        val ports =
            portScope
                .interfaces(includeNested = false)
                .filter { iface -> ArchitectureTestSupport.isTopLevelNonSealedInterface(iface) }
        assertTrue(
            ports.any { iface -> iface.name == "ChatPort" },
            "Expected ChatPort among port interfaces, found: ${ports.map { it.name }.sorted()}",
        )

        val violations =
            ports
                .filter { iface -> !iface.name.endsWith("Port") }
                .filter { iface -> (iface.fullyQualifiedName ?: iface.name) !in EXEMPT_NON_PORT_SUPPORT_TYPES }
                .map { iface ->
                    "${iface.fullyQualifiedName} (${ArchitectureTestSupport.relativePath(iface.containingFile)})"
                }
                .sorted()

        assertTrue(
            violations.isEmpty(),
            "Outbound interfaces in `application/port/` must end with `Port`:\n" +
                violations.joinToString("\n"),
        )
    }

    @Test
    fun `single operation inject use cases end with UseCase`() {
        val singleOpUseCases =
            useCaseScope
                .classes(includeNested = false, includeLocal = false)
                .filter { koClass -> koClass.isTopLevel }
                .filter { koClass ->
                    !koClass.hasModifier(
                        KoModifier.DATA,
                        KoModifier.SEALED,
                        KoModifier.ENUM,
                        KoModifier.ABSTRACT,
                        KoModifier.VALUE,
                    )
                }
                .filter { koClass -> koClass.hasInjectPrimaryConstructor() }
                .filter { koClass -> koClass.hasOperatorInvoke() }
        assertTrue(
            singleOpUseCases.size >= 100,
            "Expected the single-operation @Inject use-case subset to be loaded, found ${singleOpUseCases.size}",
        )
        assertTrue(
            singleOpUseCases.any { koClass -> koClass.name == "CreateChatUseCase" },
            "Expected CreateChatUseCase in the single-operation subset",
        )

        val violations =
            singleOpUseCases
                .filter { koClass -> !koClass.name.endsWith("UseCase") }
                .map { koClass ->
                    "${koClass.fullyQualifiedName} (${ArchitectureTestSupport.relativePath(koClass.containingFile)})"
                }
                .sorted()

        assertTrue(
            violations.isEmpty(),
            "Concrete `@Inject` classes with `operator fun invoke` in `application/usecase/` " +
                "must end with `UseCase` (broader shapes stay under ENC-789):\n" +
                violations.joinToString("\n"),
        )
    }

    @Test
    fun `domain contains no javax inject`() {
        val violations = forbiddenViolations(domainScope, emptySet(), ForbiddenKind.INJECT)
        assertTrue(
            violations.isEmpty(),
            "`:core:domain` must not use `javax.inject` (`@Inject`/`@Named`/`@Singleton`/`@Qualifier`):\n" +
                violations.joinToString("\n"),
        )
    }

    @Test
    fun `domain contains no java io File outside parked path probing`() {
        val violations = forbiddenViolations(domainScope, EXEMPT_DOMAIN_FILE_PATHS, ForbiddenKind.FILE)
        assertTrue(
            violations.isEmpty(),
            "`:core:domain` must not use `java.io.File` outside the parked exemptions:\n" +
                violations.joinToString("\n"),
        )
    }

    @Test
    fun `application-class modules contain no java io File outside parked domain probing`() {
        val violations = forbiddenViolations(applicationScope, EXEMPT_APPLICATION_FILE_PATHS, ForbiddenKind.FILE)
        assertTrue(
            violations.isEmpty(),
            "Application-class modules (${ArchitectureTestSupport.APPLICATION_CLASS_MODULE_LABEL}) " +
                "must not use `java.io.File` outside the parked exemptions:\n" +
                violations.joinToString("\n"),
        )
    }

    @Test
    fun `application-class modules contain no javax crypto`() {
        val violations = forbiddenViolations(applicationScope, EXEMPT_APPLICATION_CRYPTO_PATHS, ForbiddenKind.CRYPTO)
        assertTrue(
            violations.isEmpty(),
            "Application-class modules (${ArchitectureTestSupport.APPLICATION_CLASS_MODULE_LABEL}) " +
                "must not use `javax.crypto` outside the biometric cipher boundary:\n" +
                violations.joinToString("\n"),
        )
    }

    @Test
    fun `forbidden kinds reject alias kotlin io and unqualified spellings`() {
        assertTrue(ForbiddenKind.FILE.isForbiddenImport("kotlin.io.File"))
        assertTrue(ForbiddenKind.FILE.isForbiddenImport("kotlin.io.*"))
        assertTrue(ForbiddenKind.FILE.isForbiddenImport("java.io"))
        assertTrue(ForbiddenKind.INJECT.isForbiddenImport("javax"))
        assertTrue(ForbiddenKind.CRYPTO.isForbiddenImport("javax.crypto.*"))
        assertTrue(ForbiddenKind.FILE.bodyRegex.containsMatchIn("val f = File(\"x\")"))
        assertTrue(ForbiddenKind.FILE.bodyRegex.containsMatchIn("kotlin.io.File(\"x\")"))
        assertTrue(ForbiddenKind.INJECT.bodyRegex.containsMatchIn("@javax.inject.Inject"))
    }

    @Test
    fun `stripper preserves interpolation code but blanks nested literals`() {
        val interpolated =
            ArchitectureTestSupport.stripCommentsAndStrings("val s = \"" + '$' + "{java.io.File(\"x\")}\"")
        assertTrue(ForbiddenKind.FILE.bodyRegex.containsMatchIn(interpolated), interpolated)
        val nested =
            ArchitectureTestSupport.stripCommentsAndStrings("val s = \"" + '$' + "{\"javax.crypto.Cipher\"}")
        assertTrue(!ForbiddenKind.CRYPTO.bodyRegex.containsMatchIn(nested), nested)
    }

    /**
     * Each kind is the single definition of its matching rules: exact
     * forbidden imports (including the bare parent packages `java.io` /
     * `kotlin.io` / `javax`, which is what package-alias imports such
     * as `import java.io as io` or `import javax as j` look like once
     * the alias is stripped), forbidden import prefixes, and the body
     * regex. The `FILE` body regex is the single token `File`: it
     * matches `java.io.File` / `kotlin.io.File` (the `kotlin.io`
     * typealias, also reachable with no import via the default
     * `kotlin.io.*` import), aliased `io.File`, and unqualified `File`.
     */
    private enum class ForbiddenKind(
        val label: String,
        val forbiddenImports: Set<String>,
        val forbiddenImportPrefixes: List<String>,
        val bodyRegex: Regex,
    ) {
        INJECT(
            label = "javax.inject",
            forbiddenImports = setOf("javax.inject", "javax"),
            forbiddenImportPrefixes = listOf("javax.inject."),
            bodyRegex = Regex("""\bjavax\.inject\."""),
        ),
        FILE(
            label = "java.io.File",
            forbiddenImports = setOf("java.io.File", "kotlin.io.File", "java.io.*", "kotlin.io.*", "java.io", "kotlin.io"),
            forbiddenImportPrefixes = emptyList(),
            bodyRegex = Regex("""\bFile\b"""),
        ),
        CRYPTO(
            label = "javax.crypto",
            forbiddenImports = setOf("javax.crypto", "javax"),
            forbiddenImportPrefixes = listOf("javax.crypto."),
            bodyRegex = Regex("""\bjavax\.crypto\."""),
        ),
        ;

        fun isForbiddenImport(fqName: String): Boolean =
            fqName in forbiddenImports || forbiddenImportPrefixes.any { prefix -> fqName.startsWith(prefix) }
    }

    private fun KoClassDeclaration.hasInjectPrimaryConstructor(): Boolean =
        primaryConstructor?.annotations?.any { annotation -> annotation.name == "Inject" } == true

    private fun KoClassDeclaration.hasOperatorInvoke(): Boolean =
        functions().any { fn -> fn.name == "invoke" && fn.hasOperatorModifier }

    private fun forbiddenViolations(
        scope: KoScope,
        exemptPaths: Set<String>,
        kind: ForbiddenKind,
    ): List<String> {
        val violations = mutableListOf<String>()
        scope.files.forEach { file ->
            val relative = ArchitectureTestSupport.relativePath(file)
            if (relative in exemptPaths) return@forEach
            ArchitectureTestSupport.importFqNames(file)
                .filter { fqName -> kind.isForbiddenImport(fqName) }
                .forEach { fqName -> violations += "$relative imports $fqName" }
            if (kind.bodyRegex.containsMatchIn(ArchitectureTestSupport.bodyTextWithoutImports(file))) {
                violations += "$relative references ${kind.label}"
            }
        }
        return violations.sorted()
    }

    companion object {
        /**
         * Top-level non-sealed support types co-located in `port/` files
         * that are not outbound ports. Sealed payloads (5) and the one
         * nested callback stay out of scope by definition (see KDoc).
         */
        private val EXEMPT_NON_PORT_SUPPORT_TYPES: Set<String> =
            setOf(
                // ID value interface co-located in StudioPort.kt (`val value: String`); a value type, not an outbound port.
                "com.browntowndev.enclave.application.port.repository.StudioMediaId",
                // Progress callback parameter type of QnnPackInstallerPort; a callback, not an outbound port.
                "com.browntowndev.enclave.application.port.download.QnnPackInstallProgressListener",
            )

        private val EXEMPT_DOMAIN_FILE_PATHS: Set<String> =
            setOf(
                // ENC-1024: the parked QNN pack File-probing exemptions are removed;
                // domain probing moved behind QnnModelDirectoryPort in infrastructure.
            )

        private val EXEMPT_APPLICATION_FILE_PATHS: Set<String> =
            setOf(
                // ENC-1024: the parked SetDefaultModelUseCase File adaptation exemption is removed.
            )

        // ENC-1025: zero exemptions. The biometric cipher crosses the
        // application boundary only as an opaque BiometricCipherHandle, and
        // HMAC-SHA256 is a CryptoManagerPort method implemented in
        // infrastructure, so application-class main uses no javax.crypto.
        private val EXEMPT_APPLICATION_CRYPTO_PATHS: Set<String> = emptySet()
    }
}
