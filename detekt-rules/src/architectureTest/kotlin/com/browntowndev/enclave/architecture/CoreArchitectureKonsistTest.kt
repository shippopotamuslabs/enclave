package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.KoModifier
import com.lemonappdev.konsist.api.container.KoScope
import com.lemonappdev.konsist.api.declaration.KoClassDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Cross-module real-AST core checks for Enclave (ENC-784 slice 1).
 *
 * The `:core:domain` and `:core:application` production sources are loaded
 * once with Konsist and every check below runs over that scope:
 * 1. Outbound port interfaces end with `*Port`.
 * 2. Single-operation `@Inject` use cases end with `*UseCase`.
 * 3. `:core:domain` stays free of `javax.inject` and `java.io.File`.
 * 4. `:core:application` stays free of `java.io.File` and `javax.crypto`.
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
 * - Forbidden imports: checked over import directives plus
 *   fully-qualified references in comment/string-stripped body text, so
 *   neither an alias nor an inline `java.io.File(...)` /
 *   `@javax.inject.Inject` slips past. Forbidding `javax.inject.*`
 *   subsumes the `@Inject` / `@Named` / `@Singleton` annotations.
 *   Known violations live only in named exemptions below, each with its
 *   reason; removing an exemption entry passes automatically, adding a
 *   new violation anywhere else fails the architecture test.
 */
class CoreArchitectureKonsistTest {
    private val domainScope: KoScope by lazy { loadScope("core/domain/src/main/kotlin") }
    private val applicationScope: KoScope by lazy { loadScope("core/application/src/main/kotlin") }
    private val portScope: KoScope by lazy {
        applicationScope.slice { file -> file.path.contains("/application/port/") }
    }
    private val useCaseScope: KoScope by lazy {
        applicationScope.slice { file -> file.path.contains("/application/usecase/") }
    }

    @Test
    fun `core AST scopes load domain and application sources`() {
        assertTrue(domainScope.files.isNotEmpty(), "Expected domain Kotlin files to be loaded")
        assertTrue(applicationScope.files.isNotEmpty(), "Expected application Kotlin files to be loaded")
        assertTrue(portScope.files.isNotEmpty(), "Expected application port files to be loaded")
        assertTrue(useCaseScope.files.isNotEmpty(), "Expected application usecase files to be loaded")
        assertTrue(
            applicationScope.files.any { file -> file.path.endsWith("ChatPort.kt") },
            "Expected ChatPort.kt in application scope",
        )
    }

    @Test
    fun `outbound port interfaces end with Port`() {
        val ports =
            portScope
                .interfaces(includeNested = false)
                .filter { iface -> iface.isTopLevel && !iface.hasSealedModifier }
        assertTrue(
            ports.any { iface -> iface.name == "ChatPort" },
            "Expected ChatPort among port interfaces, found: ${ports.map { it.name }.sorted()}",
        )

        val violations =
            ports
                .filter { iface -> !iface.name.endsWith("Port") }
                .filter { iface -> (iface.fullyQualifiedName ?: iface.name) !in EXEMPT_NON_PORT_SUPPORT_TYPES }
                .map { iface -> "${iface.fullyQualifiedName} (${relativePath(iface.containingFile)})" }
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
                .map { koClass -> "${koClass.fullyQualifiedName} (${relativePath(koClass.containingFile)})" }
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
    fun `application contains no java io File outside parked domain probing`() {
        val violations = forbiddenViolations(applicationScope, EXEMPT_APPLICATION_FILE_PATHS, ForbiddenKind.FILE)
        assertTrue(
            violations.isEmpty(),
            "`:core:application` must not use `java.io.File` outside the parked exemptions:\n" +
                violations.joinToString("\n"),
        )
    }

    @Test
    fun `application contains no javax crypto outside biometric cipher boundary`() {
        val violations = forbiddenViolations(applicationScope, EXEMPT_APPLICATION_CRYPTO_PATHS, ForbiddenKind.CRYPTO)
        assertTrue(
            violations.isEmpty(),
            "`:core:application` must not use `javax.crypto` outside the biometric cipher boundary:\n" +
                violations.joinToString("\n"),
        )
    }

    private enum class ForbiddenKind(
        val prefix: String,
    ) {
        INJECT("javax.inject."),
        FILE("java.io.File"),
        CRYPTO("javax.crypto."),
    }

    private fun KoClassDeclaration.hasInjectPrimaryConstructor(): Boolean =
        primaryConstructor?.annotations?.any { annotation -> annotation.name == "Inject" } == true

    private fun KoClassDeclaration.hasOperatorInvoke(): Boolean =
        functions().any { fn -> fn.name == "invoke" && fn.hasOperatorModifier }

    private fun repoRoot(): File = File(System.getProperty("enclave.repoRoot") ?: ".").absoluteFile

    private fun loadScope(relativeDir: String): KoScope {
        val dir = File(repoRoot(), relativeDir)
        require(dir.isDirectory) { "No source directory found at ${dir.absolutePath}" }
        // Absolute paths via the external-directory entry point, mirroring
        // PresentationArchitectureKonsistTest (ENC-890).
        return Konsist.scopeFromExternalDirectory(dir.absolutePath)
    }

    private fun relativePath(file: KoFileDeclaration): String {
        val filePath = file.path.replace('\\', '/')
        val rootPath = repoRoot().absolutePath.replace('\\', '/')
        return if (filePath.startsWith("$rootPath/")) {
            filePath.removePrefix("$rootPath/")
        } else {
            filePath
        }
    }

    private fun importFqNames(file: KoFileDeclaration): List<String> =
        file.imports.map { imp ->
            imp.text.trim().removePrefix("import ").trim().substringBefore(" as ").trim()
        }

    private fun isForbiddenImport(
        fqName: String,
        kind: ForbiddenKind,
    ): Boolean =
        when (kind) {
            ForbiddenKind.INJECT -> fqName == "javax.inject" || fqName.startsWith("javax.inject.")
            ForbiddenKind.FILE -> fqName == "java.io.File" || fqName == "java.io.*"
            ForbiddenKind.CRYPTO -> fqName == "javax.crypto" || fqName.startsWith("javax.crypto.")
        }

    private fun bodyReferenceRegex(kind: ForbiddenKind): Regex =
        when (kind) {
            ForbiddenKind.INJECT -> Regex("""\bjavax\.inject\.""")
            ForbiddenKind.FILE -> Regex("""\bjava\.io\.File\b""")
            ForbiddenKind.CRYPTO -> Regex("""\bjavax\.crypto\.""")
        }

    private fun forbiddenViolations(
        scope: KoScope,
        exemptPaths: Set<String>,
        kind: ForbiddenKind,
    ): List<String> {
        val violations = mutableListOf<String>()
        val bodyRegex = bodyReferenceRegex(kind)
        scope.files.forEach { file ->
            val relative = relativePath(file)
            if (relative in exemptPaths) return@forEach
            importFqNames(file)
                .filter { fqName -> isForbiddenImport(fqName, kind) }
                .forEach { fqName -> violations += "$relative imports $fqName" }
            if (bodyRegex.containsMatchIn(bodyTextWithoutImports(file))) {
                violations += "$relative references ${kind.prefix} fully-qualified"
            }
        }
        return violations.sorted()
    }

    private fun bodyTextWithoutImports(file: KoFileDeclaration): String =
        stripCommentsAndStrings(file.text)
            .lineSequence()
            .map { line -> if (line.trimStart().startsWith("import ")) "" else line }
            .joinToString("\n")

    /**
     * Blanks out comments and string/char literal contents (preserving
     * newlines and offsets) so fully-qualified reference scanning cannot
     * be fooled by mentions inside comments or strings. Mirrors the
     * stripper in `PresentationArchitectureKonsistTest` (ENC-890).
     */
    private fun stripCommentsAndStrings(code: String): String {
        val out = StringBuilder(code.length)
        var index = 0

        fun blank(
            char: Char,
            target: StringBuilder,
        ) {
            target.append(if (char == '\n') '\n' else ' ')
        }

        var state = 0 // 0 code, 1 line comment, 2 block comment, 3 string, 4 raw string, 5 char
        var blockDepth = 0
        while (index < code.length) {
            val char = code[index]
            val next = code.getOrNull(index + 1)
            when (state) {
                0 ->
                    when {
                        char == '/' && next == '/' -> {
                            out.append("  ")
                            index += 2
                            state = 1
                        }
                        char == '/' && next == '*' -> {
                            out.append("  ")
                            index += 2
                            state = 2
                            blockDepth = 1
                        }
                        char == '"' && next == '"' && code.getOrNull(index + 2) == '"' -> {
                            out.append("   ")
                            index += 3
                            state = 4
                        }
                        char == '"' -> {
                            out.append(' ')
                            index++
                            state = 3
                        }
                        char == '\'' -> {
                            out.append(' ')
                            index++
                            state = 5
                        }
                        else -> {
                            out.append(char)
                            index++
                        }
                    }
                1 -> {
                    if (char == '\n') {
                        state = 0
                        out.append('\n')
                    } else {
                        out.append(' ')
                    }
                    index++
                }
                2 ->
                    when {
                        char == '/' && next == '*' -> {
                            blockDepth++
                            out.append("  ")
                            index += 2
                        }
                        char == '*' && next == '/' -> {
                            blockDepth--
                            out.append("  ")
                            index += 2
                            if (blockDepth == 0) state = 0
                        }
                        else -> {
                            blank(char, out)
                            index++
                        }
                    }
                3 ->
                    when {
                        char == '\\' -> {
                            out.append("  ")
                            index += 2
                        }
                        char == '"' -> {
                            out.append(' ')
                            index++
                            state = 0
                        }
                        else -> {
                            blank(char, out)
                            index++
                        }
                    }
                4 ->
                    if (char == '"' && next == '"' && code.getOrNull(index + 2) == '"') {
                        out.append("   ")
                        index += 3
                        state = 0
                    } else {
                        blank(char, out)
                        index++
                    }
                else ->
                    when {
                        char == '\\' -> {
                            out.append("  ")
                            index += 2
                        }
                        char == '\'' -> {
                            out.append(' ')
                            index++
                            state = 0
                        }
                        else -> {
                            blank(char, out)
                            index++
                        }
                    }
            }
        }
        return out.toString()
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
                // Parked Sean design call (ENC-784 census): QNN pack File-probing stays in domain; do not touch, do not extend.
                "core/domain/src/main/kotlin/com/browntowndev/enclave/domain/model/download/QnnPackResolution.kt",
                // Parked Sean design call (ENC-784 census): on-disk QNN/MNN pack probing in domain; do not touch, do not extend.
                "core/domain/src/main/kotlin/com/browntowndev/enclave/domain/model/media/LocalImageGenerationPaths.kt",
            )

        private val EXEMPT_APPLICATION_FILE_PATHS: Set<String> =
            setOf(
                // Single File(launchDir) adaptation to the parked LocalImageGenerationPaths.hasImg2ImgCapability(File) signature.
                "core/application/src/main/kotlin/com/browntowndev/enclave/application/usecase/byok/SetDefaultModelUseCase.kt",
            )

        private val EXEMPT_APPLICATION_CRYPTO_PATHS: Set<String> =
            setOf(
                // Hands a live Cipher to the UI layer (BiometricPrompt CryptoObject) by design; see file KDoc.
                "core/application/src/main/kotlin/com/browntowndev/enclave/application/port/security/BiometricCipherPort.kt",
                // Forwards Cipher between BiometricCipherPort and vault DEK enrol/unlock; same biometric boundary.
                "core/application/src/main/kotlin/com/browntowndev/enclave/application/usecase/security/BiometricCipherUseCases.kt",
                // Shared CryptoManagerPort HMAC-SHA256 for DEK-keyed signatures (ENC-356); see file KDoc.
                "core/application/src/main/kotlin/com/browntowndev/enclave/application/port/security/CryptoManagerPortExtensions.kt",
            )
    }
}
