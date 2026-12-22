package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.container.KoScope
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Cross-module real-AST Room isolation checks for Enclave (ENC-904 slice 1,
 * bullet 1).
 *
 * All Android production sources (the `app` shell, every `core` subproject,
 * and every `feature` subproject under `src/main/kotlin`) are loaded once
 * with Konsist and every check below runs
 * over that scope:
 * 1. `@Entity` and `@Dao` declarations live only in
 *    `:core:infrastructure:data`.
 * 2. `@Dao` methods never return `:core:domain` model types — DAO results
 *    are Room entities/relation POJOs, primitives, or `Unit` only.
 *
 * Census-backed scope (pre-change counts over 1,987 production files):
 * 29 `@Entity` and 30 `@Dao` declarations, all already in
 * `:core:infrastructure:data`; 316 `@Dao` methods, of which 2 return a
 * domain type. Those 2 are the explicit exemptions below; removing an
 * exemption entry passes automatically, adding a new violation anywhere
 * else fails the architecture test.
 *
 * A return type resolves to a domain type when any type token in it
 * resolves (through the file's imports, its own package, or a wildcard
 * import) to a type declared in `:core:domain` or under the
 * `com.browntowndev.enclave.domain.` package prefix (every domain package
 * lives under that prefix). Generic wrappers (`Flow<List<…>>`) and
 * nullability do not hide the wrapped type.
 */
class RoomIsolationKonsistTest {
    private val productionScope: KoScope by lazy { loadProductionScope() }
    private val domainFqNames: Set<String> by lazy { collectDomainFqNames() }

    private data class AnnotatedDeclaration(
        val fqName: String,
        val relativePath: String,
        val annotationName: String,
    )

    private data class RoomDeclaration(
        val fqName: String,
        val relativePath: String,
    )

    @Test
    fun `room AST scope loads production sources and room declarations`() {
        assertTrue(productionScope.files.isNotEmpty(), "Expected production Kotlin files to be loaded")
        val entities = roomEntities()
        val daos = roomDaos()
        assertTrue(entities.size >= 20, "Expected at least 20 @Entity declarations, found ${entities.size}")
        assertTrue(daos.size >= 20, "Expected at least 20 @Dao declarations, found ${daos.size}")
        assertTrue(
            entities.any { it.fqName.endsWith(".ChatEntity") },
            "Expected ChatEntity among @Entity declarations, found: ${entities.map { it.fqName }.sorted()}",
        )
        assertTrue(
            daos.any { it.fqName.endsWith(".ChatDao") },
            "Expected ChatDao among @Dao declarations, found: ${daos.map { it.fqName }.sorted()}",
        )
        assertTrue(
            domainFqNames.size >= 100,
            "Expected at least 100 domain type names for return-type resolution, found ${domainFqNames.size}",
        )
    }

    @Test
    fun `entity and dao declarations live only in infrastructure data`() {
        val violations =
            (roomEntities() + roomDaos())
                .filter { decl -> !decl.relativePath.startsWith(DATA_MODULE_PREFIX) }
                .map { decl -> "${decl.fqName} (${decl.relativePath})" }
                .sorted()

        assertTrue(
            violations.isEmpty(),
            "`@Entity` and `@Dao` declarations must live only in `:core:infrastructure:data`:\n" +
                violations.joinToString("\n"),
        )
    }

    @Test
    fun `dao methods never return domain model types`() {
        var methodCount = 0
        val violations = mutableListOf<String>()

        daoFunctions().forEach { (daoFqName, fn) ->
            methodCount++
            if ("$daoFqName.${fn.name}" in EXEMPT_DOMAIN_RETURN_METHODS) return@forEach
            val returnTypeText = fn.returnType?.text ?: return@forEach
            val domainTypes = domainReturnTypes(fn.containingFile, returnTypeText)
            domainTypes.forEach { domainType ->
                violations +=
                    "$daoFqName.${fn.name} returns $domainType ($returnTypeText) " +
                        "(${ArchitectureTestSupport.relativePath(fn.containingFile)})"
            }
        }

        assertTrue(
            methodCount >= 100,
            "Expected at least 100 @Dao methods in the loaded scope, found $methodCount",
        )
        assertTrue(
            violations.isEmpty(),
            "`@Dao` methods must return only entities, primitives, or `Unit` — never `:core:domain` " +
                "model types:\n" + violations.joinToString("\n"),
        )
    }

    private fun loadProductionScope(): KoScope {
        val root = ArchitectureTestSupport.repoRoot()
        val dirs = productionSourceDirs(root)
        require(dirs.isNotEmpty()) { "No production source directories found under ${root.absolutePath}" }
        return ArchitectureTestSupport.loadScopes(dirs)
    }

    private fun productionSourceDirs(root: File): List<File> {
        val dirs = mutableListOf<File>()
        fun addIfPresent(dir: File) {
            if (dir.isDirectory) dirs += dir
        }
        addIfPresent(File(root, "app/src/main/kotlin"))
        val coreRoot = File(root, "core")
        coreRoot
            .listFiles { file -> file.isDirectory }
            ?.sortedBy { it.name }
            ?.forEach { child ->
                addIfPresent(File(child, "src/main/kotlin"))
                child
                    .listFiles { file -> file.isDirectory }
                    ?.sortedBy { it.name }
                    ?.forEach { grandChild -> addIfPresent(File(grandChild, "src/main/kotlin")) }
            }
        val featureRoot = File(root, "feature")
        featureRoot
            .listFiles { file -> file.isDirectory }
            ?.sortedBy { it.name }
            ?.forEach { moduleDir -> addIfPresent(File(moduleDir, "src/main/kotlin")) }
        return dirs
    }

    private fun collectDomainFqNames(): Set<String> {
        val domainScope = ArchitectureTestSupport.loadScope("core/domain/src/main/kotlin")
        val fromClasses = domainScope.classes().mapNotNull { it.fullyQualifiedName }
        val fromInterfaces = domainScope.interfaces().mapNotNull { it.fullyQualifiedName }
        return (fromClasses + fromInterfaces).toSet()
    }

    private fun roomEntities(): List<RoomDeclaration> =
        annotatedDeclarations("Entity").map { RoomDeclaration(it.fqName, it.relativePath) }

    private fun roomDaos(): List<RoomDeclaration> =
        annotatedDeclarations("Dao").map { RoomDeclaration(it.fqName, it.relativePath) }

    private fun annotatedDeclarations(annotationName: String): List<AnnotatedDeclaration> {
        val fromClasses =
            productionScope
                .classes()
                .filter { decl -> decl.annotations.any { it.name == annotationName } }
                .map { decl ->
                    AnnotatedDeclaration(
                        fqName = decl.fullyQualifiedName ?: decl.name,
                        relativePath = ArchitectureTestSupport.relativePath(decl.containingFile),
                        annotationName = annotationName,
                    )
                }
        val fromInterfaces =
            productionScope
                .interfaces()
                .filter { decl -> decl.annotations.any { it.name == annotationName } }
                .map { decl ->
                    AnnotatedDeclaration(
                        fqName = decl.fullyQualifiedName ?: decl.name,
                        relativePath = ArchitectureTestSupport.relativePath(decl.containingFile),
                        annotationName = annotationName,
                    )
                }
        return fromClasses + fromInterfaces
    }

    private fun daoFunctions() =
        buildList {
            productionScope
                .classes()
                .filter { decl -> decl.annotations.any { it.name == "Dao" } }
                .forEach { decl ->
                    val daoFqName = decl.fullyQualifiedName ?: decl.name
                    decl.functions().forEach { fn -> add(daoFqName to fn) }
                }
            productionScope
                .interfaces()
                .filter { decl -> decl.annotations.any { it.name == "Dao" } }
                .forEach { decl ->
                    val daoFqName = decl.fullyQualifiedName ?: decl.name
                    decl.functions().forEach { fn -> add(daoFqName to fn) }
                }
        }

    private fun domainReturnTypes(
        file: KoFileDeclaration,
        returnTypeText: String,
    ): List<String> {
        val imports = ArchitectureTestSupport.collectFileImports(file)
        val packageName = file.packagee?.name.orEmpty()
        return TYPE_TOKEN_REGEX
            .findAll(returnTypeText)
            .map { it.value }
            .filter { it.first().isUpperCase() }
            .mapNotNull { token -> resolveDomainType(token, packageName, imports) }
            .distinct()
            .toList()
    }

    private fun resolveDomainType(
        token: String,
        packageName: String,
        imports: ArchitectureTestSupport.FileImports,
    ): String? {
        val candidates = mutableListOf<String>()
        if ('.' in token) {
            val firstSegment = token.substringBefore('.')
            val importedPrefix = imports.localNameToFqName[firstSegment]
            if (importedPrefix != null) {
                candidates += importedPrefix + token.substring(firstSegment.length)
            } else {
                candidates += token
            }
        } else {
            imports.localNameToFqName[token]?.let { candidates += it }
            if (packageName.isNotEmpty()) candidates += "$packageName.$token"
            imports.wildcardPackages.forEach { candidates += "$it.$token" }
        }
        return candidates.firstOrNull { fqName ->
            fqName in domainFqNames || fqName.startsWith(DOMAIN_PACKAGE_PREFIX)
        }
    }

    companion object {
        private const val DATA_MODULE_PREFIX = "core/infrastructure/data/src/main/"
        private const val DOMAIN_PACKAGE_PREFIX = "com.browntowndev.enclave.domain."
        private val TYPE_TOKEN_REGEX = Regex("""[A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z_][A-Za-z0-9_]*)*""")

        /**
         * The only `@Dao` methods returning a domain type (ENC-904 census):
         * `SELECT chat_id` / `SELECT id` column projections typed with the
         * String-backed domain ID value classes (`ChatId` / `MessageId`)
         * instead of bare `String`. ID value classes only; no domain model
         * payload crosses a DAO boundary. Do not extend — new projections
         * return `String` and convert in the repository if this ratchets.
         */
        private val EXEMPT_DOMAIN_RETURN_METHODS: Set<String> =
            setOf(
                "com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageQueryDao" +
                    ".getMessageChatIdById",
                "com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageQueryDao" +
                    ".getAllIds",
            )
    }
}
