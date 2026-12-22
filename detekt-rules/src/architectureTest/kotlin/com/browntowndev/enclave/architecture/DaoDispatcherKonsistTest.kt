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
 * accessor is declared in-scope returning an `@Dao` type and whose
 * root receiver resolves to the accessor's owner type. Safe-call
 * segments (`chatDao?.deleteAll()`, `this.dao.deleteAll()`) resolve
 * like plain ones, and fully-qualified or import-aliased
 * `Dispatchers.IO` spellings count as IO blocks. Receiver matching is
 * scoped to the declaring class/function brace range; enclosing
 * functions are attributed by containing brace range, with
 * [DaoDispatcherDetector.NON_FUNCTION_MARKER] outside named
 * functions. Inferred types without an annotation or accessor,
 * generic/extended receivers, and DAO calls reached through same-file
 * helper functions called from inside the block are not flagged.
 *
 * The pure detector lives in [DaoDispatcherDetector]; this class owns
 * only Konsist loading, the integration gate, exemptions, and the
 * synthetic regression tests.
 */
class DaoDispatcherKonsistTest {
    private val dataScope: KoScope by lazy {
        ArchitectureTestSupport.loadScope(DATA_KOTLIN_DIR)
    }
    private val allDecls by lazy { ArchitectureTestSupport.allDeclarations(dataScope) }
    private val declaredFqNames: Set<String> by lazy {
        ArchitectureTestSupport.declaredFqNames(dataScope, allDecls)
    }
    private val daoFqNames: Set<String> by lazy {
        ArchitectureTestSupport
            .declarationsWithAnnotation(allDecls, ROOM_DAO_FQ, declaredFqNames + ROOM_DAO_FQ)
            .map { ArchitectureTestSupport.fqNameOf(it) }
            .toSet()
    }

    /**
     * Accessor function names (e.g. `cleanupDao`) whose return type is
     * an `@Dao`, mapped to the fully-qualified names of their declaring
     * types.
     */
    private val daoAccessors: Map<String, Set<String>> by lazy {
        val owners = mutableMapOf<String, MutableSet<String>>()
        allDecls.forEach { decl ->
            val packageName = decl.containingFile.packagee?.name.orEmpty()
            val imports = ArchitectureTestSupport.cachedFileImports(decl.containingFile)
            decl.functions().forEach { fn ->
                val returnText = fn.returnType?.text ?: return@forEach
                val resolvesToDao =
                    ArchitectureTestSupport.typeTokens(returnText).any { token ->
                        ArchitectureTestSupport.resolveTypeToken(
                            token,
                            packageName,
                            imports,
                            declaredFqNames,
                        ) in daoFqNames
                    }
                if (resolvesToDao) {
                    owners.getOrPut(fn.name) { mutableSetOf() } += ArchitectureTestSupport.fqNameOf(decl)
                }
            }
        }
        owners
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
            "cleanupDao" in daoAccessors,
            "Expected cleanupDao() to resolve as a DAO accessor, found: ${daoAccessors.keys.sorted()}",
        )
    }

    @Test
    fun `dao calls are never wrapped in withContext IO`() {
        var ioBlockCount = 0
        val foundKeys = mutableSetOf<ViolationIdentity>()
        val violations = mutableListOf<ViolationIdentity>()

        dataScope.files.forEach { file ->
            val context =
                DaoResolutionContext(
                    packageName = file.packagee?.name.orEmpty(),
                    imports = ArchitectureTestSupport.cachedFileImports(file),
                    declaredFqNames = declaredFqNames,
                    daoFqNames = daoFqNames,
                    daoAccessors = daoAccessors,
                )
            val hits = DaoDispatcherDetector.findDaoCallsInIoBlocks(file.text, context)
            ioBlockCount += DaoDispatcherDetector.countIoBlocks(file.text, context)
            val relative = ArchitectureTestSupport.relativePath(file)
            hits.forEach { hit ->
                val key =
                    ViolationIdentity(
                        relativePath = relative,
                        enclosingClass = hit.enclosingClass,
                        enclosingFunction = hit.enclosingFunction,
                        daoMethod = hit.daoMethod,
                    )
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
        val hits = findInSynthetic(source, syntheticContext(daoAccessors = CLEANUP_ACCESSORS))
        assertEquals(listOf("clearUserData"), hits.map { it.daoMethod })
    }

    @Test
    fun `safe call dao invocations inside io block are flagged`() {
        val viaSafeCallVar =
            """
            package com.example.data
            import com.example.data.ChatDao
            class Repo(private val chatDao: ChatDao?) {
                suspend fun clear() {
                    withContext(Dispatchers.IO) { chatDao?.deleteAll() }
                }
            }
            """.trimIndent()
        assertEquals(listOf("deleteAll"), findInSynthetic(viaSafeCallVar).map { it.daoMethod })

        val viaSafeCallChain =
            """
            package com.example.data
            class Repo(private val database: com.example.data.EnclaveDatabase) {
                suspend fun clearAllData() {
                    withContext(Dispatchers.IO) { database?.cleanupDao()?.clearUserData() }
                }
            }
            """.trimIndent()
        val hits = findInSynthetic(viaSafeCallChain, syntheticContext(daoAccessors = CLEANUP_ACCESSORS))
        assertEquals(listOf("clearUserData"), hits.map { it.daoMethod })
    }

    @Test
    fun `this qualified dao property call inside io block is flagged`() {
        val source =
            """
            package com.example.data
            import com.example.data.ChatDao
            class Repo(private val dao: ChatDao) {
                suspend fun clear() {
                    withContext(Dispatchers.IO) { this.dao.deleteAll() }
                }
            }
            """.trimIndent()
        assertEquals(listOf("deleteAll"), findInSynthetic(source).map { it.daoMethod })
    }

    @Test
    fun `dao local inferred from safe call accessor initializer is flagged`() {
        val source =
            """
            package com.example.data
            class Repo(private val database: com.example.data.EnclaveDatabase) {
                suspend fun clearAllData() {
                    val dao = database?.cleanupDao()
                    withContext(Dispatchers.IO) { dao?.clearUserData() }
                }
            }
            """.trimIndent()
        val hits = findInSynthetic(source, syntheticContext(daoAccessors = CLEANUP_ACCESSORS))
        assertEquals(listOf("clearUserData"), hits.map { it.daoMethod })
    }

    @Test
    fun `wildcard imported room dao annotation resolves`() {
        val wildcardRoom = ArchitectureTestSupport.FileImports(emptyMap(), setOf("androidx.room"))
        assertEquals(
            ROOM_DAO_FQ,
            ArchitectureTestSupport.resolveAnnotationFqName(
                annotationText = "@Dao",
                packageName = "com.example.data",
                imports = wildcardRoom,
                declaredFqNames = setOf(CHAT_DAO_FQ),
            ),
        )
    }

    @Test
    fun `same named receivers resolve only inside their declaring class`() {
        val source =
            """
            package com.example.data
            import com.example.data.ChatDao
            class DaoRepo(private val chatDao: ChatDao) {
                suspend fun clear() {
                    withContext(Dispatchers.IO) { chatDao.deleteAll() }
                }
            }
            class ApiRepo(private val chatDao: com.example.other.ChatApi) {
                suspend fun clear() {
                    withContext(Dispatchers.IO) { chatDao.deleteAll() }
                }
            }
            """.trimIndent()
        val hits = findInSynthetic(source)
        assertEquals(listOf("DaoRepo"), hits.map { it.enclosingClass })
        assertEquals(listOf("deleteAll"), hits.map { it.daoMethod })
    }

    @Test
    fun `fully qualified dispatchers IO block is flagged`() {
        val source =
            """
            package com.example.data
            import com.example.data.ChatDao
            class Repo(private val chatDao: ChatDao) {
                suspend fun clear() {
                    withContext(kotlinx.coroutines.Dispatchers.IO) { chatDao.deleteAll() }
                }
            }
            """.trimIndent()
        assertEquals(listOf("deleteAll"), findInSynthetic(source).map { it.daoMethod })
    }

    @Test
    fun `import aliased dispatchers IO block is flagged`() {
        val source =
            """
            package com.example.data
            import com.example.data.ChatDao
            import kotlinx.coroutines.Dispatchers as D
            class Repo(private val chatDao: ChatDao) {
                suspend fun clear() {
                    withContext(D.IO) { chatDao.deleteAll() }
                }
            }
            """.trimIndent()
        val context =
            syntheticContext(
                imports =
                    ArchitectureTestSupport.FileImports(
                        mapOf(
                            "ChatDao" to CHAT_DAO_FQ,
                            "D" to "kotlinx.coroutines.Dispatchers",
                        ),
                        emptySet(),
                    ),
            )
        assertEquals(listOf("deleteAll"), findInSynthetic(source, context).map { it.daoMethod })
    }

    @Test
    fun `io block in init block is attributed to non-function marker`() {
        val source =
            """
            package com.example.data
            import com.example.data.ChatDao
            class Repo(private val chatDao: ChatDao) {
                fun unrelated() {}
                init {
                    withContext(Dispatchers.IO) { chatDao.deleteAll() }
                }
            }
            """.trimIndent()
        val hits = findInSynthetic(source)
        assertEquals(1, hits.size)
        assertEquals(DaoDispatcherDetector.NON_FUNCTION_MARKER, hits.single().enclosingFunction)
        assertEquals("Repo", hits.single().enclosingClass)
    }

    @Test
    fun `io block after local function is attributed to enclosing named function`() {
        val source =
            """
            package com.example.data
            import com.example.data.ChatDao
            class Repo(private val chatDao: ChatDao) {
                suspend fun outer() {
                    fun local() {}
                    withContext(Dispatchers.IO) { chatDao.deleteAll() }
                }
            }
            """.trimIndent()
        val hits = findInSynthetic(source)
        assertEquals(listOf("outer()"), hits.map { it.enclosingFunction })
    }

    private fun syntheticContext(
        daoAccessors: Map<String, Set<String>> = emptyMap(),
        imports: ArchitectureTestSupport.FileImports =
            ArchitectureTestSupport.FileImports(mapOf("ChatDao" to CHAT_DAO_FQ), emptySet()),
    ): DaoResolutionContext =
        DaoResolutionContext(
            packageName = "com.example.data",
            imports = imports,
            declaredFqNames = setOf(CHAT_DAO_FQ, CLEANUP_DAO_FQ, DATABASE_FQ),
            daoFqNames = setOf(CHAT_DAO_FQ, CLEANUP_DAO_FQ),
            daoAccessors = daoAccessors,
        )

    private fun findInSynthetic(
        source: String,
        context: DaoResolutionContext = syntheticContext(),
    ): List<IoBlockViolation> =
        DaoDispatcherDetector.findDaoCallsInIoBlocks(source, context)

    companion object {
        private const val DATA_KOTLIN_DIR = "core/infrastructure/data/src/main/kotlin"
        private const val ROOM_DAO_FQ = "androidx.room.Dao"
        private const val CHAT_DAO_FQ = "com.example.data.ChatDao"
        private const val CLEANUP_DAO_FQ = "com.example.data.CleanupDao"
        private const val DATABASE_FQ = "com.example.data.EnclaveDatabase"

        private val CLEANUP_ACCESSORS = mapOf("cleanupDao" to setOf(DATABASE_FQ))

        private const val DAO_PROP_SOURCE =
            "package com.example.data\n" +
                "import com.example.data.ChatDao\n" +
                "class Repo(private val chatDao: ChatDao) {\n" +
                "    suspend fun clear() {\n" +
                "        withContext(Dispatchers.IO) { chatDao.deleteAll() }\n" +
                "    }\n" +
                "}\n"

        private const val CLEANUP_REPO_PATH =
            "core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/core/infrastructure/data/repository/" +
                "CleanupRepositoryImpl.kt"

        /**
         * Census exemptions (ENC-785): the only direct DAO-in-IO calls
         * on the base. Remove an entry when its site is fixed in
         * slice 2 — do not extend this list.
         */
        private val EXEMPT_VIOLATIONS: Set<ViolationIdentity> =
            setOf(
                ViolationIdentity(
                    relativePath = CLEANUP_REPO_PATH,
                    enclosingClass = "CleanupRepositoryImpl",
                    enclosingFunction = "clearAllData()",
                    daoMethod = "clearUserData",
                ),
                ViolationIdentity(
                    relativePath = CLEANUP_REPO_PATH,
                    enclosingClass = "CleanupRepositoryImpl",
                    enclosingFunction = "clearUserContent()",
                    daoMethod = "clearUserContent",
                ),
                ViolationIdentity(
                    relativePath = CLEANUP_REPO_PATH,
                    enclosingClass = "CleanupRepositoryImpl",
                    enclosingFunction = "deleteAllArtifacts()",
                    daoMethod = "deleteDocuments",
                ),
            )
    }
}
