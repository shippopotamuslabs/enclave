package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.container.KoScope
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-785 slice 1: Room DAO calls must not be wrapped in
 * `withContext(Dispatchers.IO)` (`contracts/DATA_LAYER_RULES.md`: Room
 * calls are suspend/Flow and Room owns its dispatcher). This Konsist
 * gate runs in the PR detekt job, so a new violation fails the PR.
 *
 * Census (base b2613352c, `:core:infrastructure:data` main sources):
 * 39 `withContext(Dispatchers.IO)` sites. Direct violations — a call
 * whose receiver resolves to an `@Dao` type textually inside the block:
 * exactly 3, all in `CleanupRepositoryImpl` via
 * `database.cleanupDao()` (exemptions below). 30 sites wrap genuine
 * file/hash/network IO only. 6 further sites are mixed/transitive
 * (they call repository/port helpers that may reach a DAO indirectly,
 * e.g. `ModelFileScanner` -> `LocalModelPort`); those are out of this
 * detector's direct-receiver scope and are not flagged. The ticket's
 * "11 violations" was not reproduced under the direct-receiver
 * contract: 3 blocks / 3 DAO calls.
 *
 * Resolution limits (honest scope): receiver types are read from
 * explicit type annotations (constructor properties, parameters,
 * locals) resolved with [ArchitectureTestSupport.resolveTypeToken]
 * precedence, from locals inferred from a DAO-accessor call, and from
 * accessor chains (`database.cleanupDao().clearUserData()`) whose
 * accessor name is declared in-scope returning an `@Dao` type.
 * Inferred types without an annotation or accessor, generic/extended
 * receivers, and DAO calls reached through same-file helper functions
 * called from inside the block are not flagged.
 */
class DaoDispatcherKonsistTest {
    private val dataScope: KoScope by lazy {
        ArchitectureTestSupport.loadScope(DATA_KOTLIN_DIR)
    }
    private val allDecls by lazy { ArchitectureTestSupport.allDeclarations(dataScope) }
    private val declaredFqNames: Set<String> by lazy {
        allDecls.mapNotNull { it.fullyQualifiedName }.toSet() + typeAliasFqNames()
    }
    private val daoFqNames: Set<String> by lazy {
        ArchitectureTestSupport
            .declarationsWithAnnotation(allDecls, ROOM_DAO_FQ, declaredFqNames)
            .map { ArchitectureTestSupport.fqNameOf(it) }
            .toSet()
    }

    /** Accessor function names (e.g. `cleanupDao`) whose return type is an `@Dao`. */
    private val daoAccessorNames: Set<String> by lazy {
        val names = mutableSetOf<String>()
        allDecls.forEach { decl ->
            val packageName = decl.containingFile.packagee?.name.orEmpty()
            val imports = ArchitectureTestSupport.collectFileImports(decl.containingFile)
            decl.functions().forEach { fn ->
                val returnText = fn.returnType?.text ?: return@forEach
                val resolvesToDao =
                    ArchitectureTestSupport.typeTokens(returnText).any { token ->
                        ArchitectureTestSupport.resolveTypeToken(token, packageName, imports, declaredFqNames) in daoFqNames
                    }
                if (resolvesToDao) names += fn.name
            }
        }
        names
    }

    @Test
    fun `data scope loads dao declarations`() {
        assertTrue(dataScope.files.isNotEmpty(), "Expected data-module Kotlin files to be loaded")
        assertTrue(daoFqNames.size >= 20, "Expected at least 20 @Dao types, found ${daoFqNames.size}: $daoFqNames")
        assertTrue(
            daoFqNames.any { it.endsWith(".CleanupDao") },
            "Expected CleanupDao among @Dao types, found: ${daoFqNames.sorted()}",
        )
        assertTrue(
            "cleanupDao" in daoAccessorNames,
            "Expected cleanupDao() to resolve as a DAO accessor, found: ${daoAccessorNames.sorted()}",
        )
    }

    @Test
    fun `dao calls are never wrapped in withContext IO`() {
        var ioBlockCount = 0
        val foundKeys = mutableSetOf<String>()
        val violations = mutableListOf<String>()

        dataScope.files.forEach { file ->
            val pkg = file.packagee?.name.orEmpty()
            val imports = ArchitectureTestSupport.collectFileImports(file)
            val hits =
                findDaoCallsInIoBlocks(file.text, pkg, imports, declaredFqNames, daoFqNames, daoAccessorNames)
            ioBlockCount += countIoBlocks(file.text)
            val relative = ArchitectureTestSupport.relativePath(file)
            hits.forEach { hit ->
                val key = "$relative#${hit.enclosingFunction}:${hit.daoMethod}"
                foundKeys += key
                if (key !in EXEMPT_VIOLATIONS) violations += key
            }
        }

        assertTrue(ioBlockCount >= 30, "Expected at least 30 withContext(Dispatchers.IO) sites, found $ioBlockCount")
        val stale = EXEMPT_VIOLATIONS - foundKeys
        assertTrue(stale.isEmpty(), "Stale DAO dispatcher exemptions (sites already fixed? empty this entry): $stale")
        assertTrue(
            violations.isEmpty(),
            "DAO calls must not be wrapped in `withContext(Dispatchers.IO)` — Room owns its dispatcher:\n" +
                violations.joinToString("\n"),
        )
    }

    @Test
    fun `dao call inside withContext IO is flagged`() {
        val hits = findInSynthetic(DAO_PROP_SOURCE)
        assertEquals(listOf("deleteAll(clear())"), hits.map { "${it.daoMethod}(${it.enclosingFunction})" }.sorted())
    }

    @Test
    fun `dao call outside withContext IO is not flagged`() {
        val source =
            """
            package com.example.data
            import com.example.data.ChatDao
            class Repo(private val chatDao: ChatDao) {
                suspend fun clear() { chatDao.deleteAll() }
            }
            """.trimIndent()
        assertEquals(emptyList<IoBlockViolation>(), findInSynthetic(source))
    }

    @Test
    fun `file io only block is not flagged`() {
        val source =
            """
            package com.example.data
            import java.io.File
            class Repo {
                suspend fun clear(file: File) {
                    withContext(Dispatchers.IO) { file.readText(); File("x").delete() }
                }
            }
            """.trimIndent()
        assertEquals(emptyList<IoBlockViolation>(), findInSynthetic(source))
    }

    @Test
    fun `dao call in nested lambda inside io block is flagged`() {
        val source =
            """
            package com.example.data
            import com.example.data.ChatDao
            class Repo(private val chatDao: ChatDao) {
                suspend fun clear(ids: List<String>) {
                    withContext(Dispatchers.IO) { ids.forEach { chatDao.delete(it) } }
                }
            }
            """.trimIndent()
        val hits = findInSynthetic(source)
        assertEquals(listOf("delete"), hits.map { it.daoMethod })
    }

    @Test
    fun `receiver via constructor property and via method parameter both resolve`() {
        val viaParam =
            """
            package com.example.data
            import com.example.data.ChatDao
            class Repo {
                suspend fun clear(chatDao: ChatDao) {
                    withContext(Dispatchers.IO) { chatDao.deleteAll() }
                }
            }
            """.trimIndent()
        assertEquals(listOf("deleteAll"), findInSynthetic(viaParam).map { it.daoMethod })
        assertEquals(listOf("deleteAll"), findInSynthetic(DAO_PROP_SOURCE).map { it.daoMethod })
    }

    @Test
    fun `non dao receiver with same method name is not flagged`() {
        val source =
            """
            package com.example.data
            class Repo(private val chatApi: com.example.other.ChatApi) {
                suspend fun clear() {
                    withContext(Dispatchers.IO) { chatApi.deleteAll() }
                }
            }
            """.trimIndent()
        assertEquals(emptyList<IoBlockViolation>(), findInSynthetic(source))
    }

    @Test
    fun `dao accessor chain inside io block is flagged`() {
        val source =
            """
            package com.example.data
            class Repo(private val database: com.example.data.EnclaveDatabase) {
                suspend fun clearAllData() {
                    withContext(Dispatchers.IO) { database.cleanupDao().clearUserData() }
                }
            }
            """.trimIndent()
        val accessors = setOf("cleanupDao")
        val hits =
            findDaoCallsInIoBlocks(
                sourceText = source,
                packageName = "com.example.data",
                imports = ArchitectureTestSupport.FileImports(emptyMap(), emptySet()),
                declaredFqNames = setOf("com.example.data.ChatDao", "com.example.data.CleanupDao"),
                daoFqNames = setOf("com.example.data.ChatDao", "com.example.data.CleanupDao"),
                daoAccessorNames = accessors,
            )
        assertEquals(listOf("clearUserData"), hits.map { it.daoMethod })
    }

    private fun typeAliasFqNames(): Set<String> =
        dataScope.typeAliases.mapNotNull { alias ->
            alias.fullyQualifiedName
                ?: alias.containingFile.packagee?.name?.let { pkg -> "$pkg.${alias.name}" }
        }.toSet()

    private fun findInSynthetic(source: String): List<IoBlockViolation> =
        findDaoCallsInIoBlocks(
            sourceText = source,
            packageName = "com.example.data",
            imports = ArchitectureTestSupport.FileImports(mapOf("ChatDao" to CHAT_DAO_FQ), emptySet()),
            declaredFqNames = setOf(CHAT_DAO_FQ),
            daoFqNames = setOf(CHAT_DAO_FQ),
            daoAccessorNames = emptySet(),
        )

    internal data class IoBlockViolation(
        val daoMethod: String,
        val enclosingFunction: String,
    )

    internal fun countIoBlocks(sourceText: String): Int =
        ArchitectureTestSupport.stripCommentsAndStrings(sourceText).let { stripped ->
            IO_BLOCK_REGEX.findAll(stripped).count()
        }

    /**
     * DAO calls textually inside `withContext(Dispatchers.IO) { ... }`
     * blocks in [sourceText]. Pure: receiver names resolve from
     * explicit type annotations or a DAO-accessor initializer in the
     * same text; accessor names are supplied by the caller.
     */
    internal fun findDaoCallsInIoBlocks(
        sourceText: String,
        packageName: String,
        imports: ArchitectureTestSupport.FileImports,
        declaredFqNames: Set<String>,
        daoFqNames: Set<String>,
        daoAccessorNames: Set<String>,
    ): List<IoBlockViolation> {
        val stripped = ArchitectureTestSupport.stripCommentsAndStrings(sourceText)
        val daoVars = daoReceiverNames(stripped, packageName, imports, declaredFqNames, daoFqNames, daoAccessorNames)
        val violations = mutableListOf<IoBlockViolation>()
        IO_BLOCK_REGEX.findAll(stripped).forEach { match ->
            val openBrace = match.value.lastIndexOf('{')
            val bodyStart = match.range.first + openBrace + 1
            val bodyEnd = matchingBraceEnd(stripped, bodyStart - 1) ?: return@forEach
            val body = stripped.substring(bodyStart, bodyEnd)
            val enclosing = enclosingFunction(stripped, match.range.first)
            CHAIN_CALL_REGEX.findAll(body).forEach { call ->
                val identifiers = IDENTIFIER_REGEX.findAll(call.value).map { it.value }.toList()
                if (identifiers.size < 2) return@forEach
                val receiverIsDaoVar = identifiers.first() in daoVars
                val receiverIsDaoAccessor = identifiers.dropLast(1).any { it in daoAccessorNames }
                if (receiverIsDaoVar || receiverIsDaoAccessor) {
                    violations += IoBlockViolation(daoMethod = identifiers.last(), enclosingFunction = enclosing)
                }
            }
        }
        return violations
    }

    private fun daoReceiverNames(
        stripped: String,
        packageName: String,
        imports: ArchitectureTestSupport.FileImports,
        declaredFqNames: Set<String>,
        daoFqNames: Set<String>,
        daoAccessorNames: Set<String>,
    ): Set<String> {
        val names = mutableSetOf<String>()
        fun consider(name: String, typeToken: String) {
            val resolved = ArchitectureTestSupport.resolveTypeToken(typeToken, packageName, imports, declaredFqNames)
            if (resolved in daoFqNames) names += name
        }
        VAL_VAR_TYPE_REGEX.findAll(stripped).forEach { consider(it.groupValues[1], it.groupValues[2]) }
        PARAM_TYPE_REGEX.findAll(stripped).forEach { consider(it.groupValues[1], it.groupValues[2]) }
        ACCESSOR_INIT_REGEX.findAll(stripped).forEach { match ->
            if (match.groupValues[2] in daoAccessorNames) names += match.groupValues[1]
        }
        return names
    }

    private fun matchingBraceEnd(text: String, openBraceIndex: Int): Int? {
        var depth = 0
        for (index in openBraceIndex until text.length) {
            when (text[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return index
                }
            }
        }
        return null
    }

    private fun enclosingFunction(stripped: String, position: Int): String {
        val match = FUN_REGEX.findAll(stripped.substring(0, position)).lastOrNull() ?: return "?"
        val name = match.groupValues[1].substringAfterLast('.')
        val params =
            match.groupValues[2]
                .split(',')
                .map { raw ->
                    raw
                        .substringBefore('=')
                        .substringAfter(':', "")
                        .replace(ANNOTATION_REGEX, "")
                        .trim()
                        .replace(WHITESPACE_REGEX, "")
                }.filter { it.isNotEmpty() }
                .joinToString(",")
        return "$name($params)"
    }

    companion object {
        private const val DATA_KOTLIN_DIR = "core/infrastructure/data/src/main/kotlin"
        private const val ROOM_DAO_FQ = "androidx.room.Dao"
        private const val CHAT_DAO_FQ = "com.example.data.ChatDao"

        private val IO_BLOCK_REGEX = Regex("""withContext\s*\(\s*Dispatchers\s*\.\s*IO\s*\)\s*\{""")
        private val CHAIN_CALL_REGEX =
            Regex("""[A-Za-z_]\w*(?:\s*\(\s*\))?(?:\s*\.\s*[A-Za-z_]\w*(?:\s*\(\s*\))?)+\s*\(""")
        private val IDENTIFIER_REGEX = Regex("""[A-Za-z_]\w*""")
        private val VAL_VAR_TYPE_REGEX = Regex("""(?:val|var)\s+(\w+)\s*:\s*([A-Za-z_][\w.]*)""")
        private val PARAM_TYPE_REGEX =
            Regex("""[(,]\s*(?:@[\w.]+(?:\([^()]*\))?\s*)*(?:val\s+|var\s+)?(\w+)\s*:\s*([A-Za-z_][\w.]*)""")
        private val ACCESSOR_INIT_REGEX =
            Regex("""(?:val|var)\s+(\w+)\s*=\s*(?:[A-Za-z_][\w.]*\s*\.\s*)?(\w+)\s*\(\s*\)""")
        private val FUN_REGEX = Regex("""fun\s+(?:<[^>]*>\s*)?([\w.]+)\s*\(([^()]*)\)""")
        private val ANNOTATION_REGEX = Regex("""@[\w.]+(?:\([^()]*\))?\s*""")
        private val WHITESPACE_REGEX = Regex("""\s+""")

        private const val DAO_PROP_SOURCE =
            "package com.example.data\n" +
                "import com.example.data.ChatDao\n" +
                "class Repo(private val chatDao: ChatDao) {\n" +
                "    suspend fun clear() {\n" +
                "        withContext(Dispatchers.IO) { chatDao.deleteAll() }\n" +
                "    }\n" +
                "}\n"

        /**
         * Census exemptions (ENC-785): the only direct DAO-in-IO calls
         * on the base. Remove an entry when its site is fixed in
         * slice 2 — do not extend this list.
         */
        private val EXEMPT_VIOLATIONS: Set<String> =
            setOf(
                "core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/core/infrastructure/data/repository/" +
                    "CleanupRepositoryImpl.kt#clearAllData():clearUserData",
                "core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/core/infrastructure/data/repository/" +
                    "CleanupRepositoryImpl.kt#clearUserContent():clearUserContent",
                "core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/core/infrastructure/data/repository/" +
                    "CleanupRepositoryImpl.kt#deleteAllArtifacts():deleteDocuments",
            )
    }
}
