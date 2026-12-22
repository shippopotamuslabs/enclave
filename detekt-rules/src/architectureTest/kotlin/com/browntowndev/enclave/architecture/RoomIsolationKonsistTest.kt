package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.container.KoScope
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoFunctionDeclaration
import com.lemonappdev.konsist.api.declaration.combined.KoClassAndInterfaceDeclaration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Cross-module real-AST Room isolation checks for Enclave (ENC-904 slice 1,
 * bullet 1).
 *
 * All production sources (the `app` shell, every `core` subproject, and
 * every `feature` subproject under `src/main/kotlin` and
 * `src/main/java`, via the shared `ArchitectureTestSupport` production
 * walk) are loaded once with Konsist and every check below runs over
 * that scope:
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
 * resolves — with Kotlin precedence (explicit import, then same
 * package, then wildcard imports; the first candidate that resolves to
 * a declared type decides) — to a type declared in `:core:domain` or
 * under the `com.browntowndev.enclave.domain.` package prefix (every
 * domain package lives under that prefix). Fully-qualified tokens are
 * checked directly, generic wrappers (`Flow<List<…>>`) and nullability
 * do not hide the wrapped type, typealiases declared in the scanned
 * modules are expanded (transitively, cycle-guarded) to their targets,
 * and a type parameter whose upper bound resolves to a domain type
 * counts as domain. `@Dao` methods inherited from supertype
 * interfaces/classes in the production scope are checked too
 * (deduplicated by signature per DAO). Room annotations are matched by
 * resolved fully-qualified name (`androidx.room.Entity` /
 * `androidx.room.Dao`, aliases included), never by simple name alone.
 */
class RoomIsolationKonsistTest {
    private val productionScope: KoScope by lazy { ArchitectureTestSupport.loadProductionScope() }
    private val allDecls: List<KoClassAndInterfaceDeclaration> by lazy {
        ArchitectureTestSupport.allDeclarations(productionScope)
    }
    private val domainFqNames: Set<String> by lazy {
        val domainScope = productionScope.slice { file ->
            ArchitectureTestSupport.normalizedPath(file.path).contains("/core/domain/src/main/")
        }
        ArchitectureTestSupport.allDeclarations(domainScope).mapNotNull { it.fullyQualifiedName }.toSet()
    }
    private val declaredFqNames: Set<String> by lazy {
        allDecls.mapNotNull { it.fullyQualifiedName }.toSet() + typeAliasFqNames()
    }
    private val domainTypeAliasFqNames: Set<String> by lazy {
        computeDomainTypeAliases(typeAliasInfos(), declaredFqNames, domainFqNames)
    }
    private val importsByPath = mutableMapOf<String, ArchitectureTestSupport.FileImports>()
    private val byFqName: Map<String, KoClassAndInterfaceDeclaration> by lazy {
        allDecls.associateBy { decl -> fqNameOf(decl) }
    }
    private val parentsByFqName: Map<String, List<String>> by lazy {
        allDecls.associate { decl -> fqNameOf(decl) to parentFqNamesOf(decl) }
    }

    @Test
    fun `room AST scope loads production sources and room declarations`() {
        assertTrue(productionScope.files.isNotEmpty(), "Expected production Kotlin files to be loaded")
        val entities = declarationsWithAnnotation(ROOM_ENTITY_FQ)
        val daos = declarationsWithAnnotation(ROOM_DAO_FQ)
        assertTrue(entities.size >= 20, "Expected at least 20 @Entity declarations, found ${entities.size}")
        assertTrue(daos.size >= 20, "Expected at least 20 @Dao declarations, found ${daos.size}")
        assertTrue(
            entities.any { fqNameOf(it).endsWith(".ChatEntity") },
            "Expected ChatEntity among @Entity declarations, found: ${entities.map { fqNameOf(it) }.sorted()}",
        )
        assertTrue(
            daos.any { fqNameOf(it).endsWith(".ChatDao") },
            "Expected ChatDao among @Dao declarations, found: ${daos.map { fqNameOf(it) }.sorted()}",
        )
        assertTrue(
            domainFqNames.size >= 100,
            "Expected at least 100 domain type names for return-type resolution, found ${domainFqNames.size}",
        )
    }

    @Test
    fun `entity and dao declarations live only in infrastructure data`() {
        val violations =
            (declarationsWithAnnotation(ROOM_ENTITY_FQ) + declarationsWithAnnotation(ROOM_DAO_FQ))
                .filter { decl -> !relativePathOf(decl).startsWith(DATA_MODULE_PREFIX) }
                .map { decl -> "${fqNameOf(decl)} (${relativePathOf(decl)})" }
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

        daoFunctions().forEach { entry ->
            methodCount++
            val fn = entry.fn
            val returnTypeText = fn.returnType?.text ?: return@forEach
            val domainTypes =
                resolveDomainReturnTypes(
                    returnTypeText = returnTypeText,
                    packageName = fn.containingFile.packagee?.name.orEmpty(),
                    imports = fileImports(fn.containingFile),
                    declaredFqNames = declaredFqNames,
                    domainFqNames = domainFqNames,
                    domainTypeAliasFqNames = domainTypeAliasFqNames,
                    typeParamBounds = entry.typeParamBounds,
                )
            if (domainTypes.isEmpty()) return@forEach
            if (exemptionKey(entry.declaringFqName, fn) in EXEMPT_DOMAIN_RETURN_METHODS) return@forEach
            domainTypes.forEach { domainType ->
                violations +=
                    "${entry.daoFqName}.${fn.name} returns $domainType ($returnTypeText) " +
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

    @Test
    fun `fully qualified domain return types resolve despite lowercase start`() {
        val domainChat = "com.browntowndev.enclave.domain.model.Chat"
        val resolved =
            resolveDomainReturnTypes(
                returnTypeText = "Flow<$domainChat>",
                packageName = "com.example.data",
                imports = ArchitectureTestSupport.FileImports(emptyMap(), emptySet()),
                declaredFqNames = setOf(domainChat),
                domainFqNames = setOf(domainChat),
                domainTypeAliasFqNames = emptySet(),
            )
        assertEquals(listOf(domainChat), resolved)

        // A lowercase package-alias prefix expands through the import map.
        val aliased =
            resolveDomainReturnTypes(
                returnTypeText = "Flow<chat.Chat>",
                packageName = "com.example.data",
                imports = ArchitectureTestSupport.FileImports(
                    mapOf("chat" to "com.browntowndev.enclave.domain.model"),
                    emptySet(),
                ),
                declaredFqNames = setOf(domainChat),
                domainFqNames = setOf(domainChat),
                domainTypeAliasFqNames = emptySet(),
            )
        assertEquals(listOf(domainChat), aliased)
    }

    @Test
    fun `dao supertype traversal includes inherited methods and guards cycles`() {
        val parents =
            mapOf(
                "com.example.data.Dao" to listOf("com.example.data.Base", "com.example.data.Root"),
                "com.example.data.Base" to listOf("com.example.data.Root"),
                "com.example.data.Root" to listOf("com.example.data.Base"),
            )
        assertEquals(
            listOf("com.example.data.Base", "com.example.data.Root"),
            ancestorFqNames("com.example.data.Dao", parents),
        )

        // The inherited Base method returning a domain type is flagged
        // when the DAO's own and inherited return texts are walked.
        val domainChat = "com.browntowndev.enclave.domain.model.Chat"
        val returnsByDecl =
            mapOf(
                "com.example.data.Dao" to listOf("Unit"),
                "com.example.data.Base" to listOf(domainChat),
                "com.example.data.Root" to listOf("String"),
            )
        val chain = listOf("com.example.data.Dao") + ancestorFqNames("com.example.data.Dao", parents)
        val flagged =
            chain.flatMap { returnsByDecl[it].orEmpty() }.flatMap { text ->
                resolveDomainReturnTypes(
                    returnTypeText = text,
                    packageName = "com.example.data",
                    imports = ArchitectureTestSupport.FileImports(emptyMap(), emptySet()),
                    declaredFqNames = setOf(domainChat),
                    domainFqNames = setOf(domainChat),
                    domainTypeAliasFqNames = emptySet(),
                )
            }
        assertEquals(listOf(domainChat), flagged)
    }

    @Test
    fun `room annotations resolve by fully qualified name including aliases`() {
        fun resolve(text: String, imports: ArchitectureTestSupport.FileImports): String? =
            ArchitectureTestSupport.resolveAnnotationFqName(
                annotationText = text,
                packageName = "com.example.data",
                imports = imports,
                declaredFqNames = emptySet(),
            )

        assertEquals(
            "androidx.room.Entity",
            resolve("@RoomEntity", ArchitectureTestSupport.FileImports(mapOf("RoomEntity" to "androidx.room.Entity"), emptySet())),
        )
        assertEquals(
            "androidx.room.Dao",
            resolve("@Dao", ArchitectureTestSupport.FileImports(mapOf("Dao" to "androidx.room.Dao"), emptySet())),
        )
        assertEquals(
            "com.other.Entity",
            resolve("@Entity", ArchitectureTestSupport.FileImports(mapOf("Entity" to "com.other.Entity"), emptySet())),
        )
        assertEquals("androidx.room.Entity", resolve("@androidx.room.Entity", ArchitectureTestSupport.FileImports(emptyMap(), emptySet())))
        assertEquals(
            "androidx.room.Entity",
            resolve("@Entity(tableName = \"x\")", ArchitectureTestSupport.FileImports(mapOf("Entity" to "androidx.room.Entity"), emptySet())),
        )
    }

    @Test
    fun `typealias and bounded type parameter returns resolve to domain`() {
        val domainChat = "com.browntowndev.enclave.domain.model.Chat"
        val aliasFq = "com.example.data.ChatAlias"
        val chainAliasFq = "com.example.data.ChatResult"
        val declared = setOf(domainChat, aliasFq, chainAliasFq, "com.example.data.Entity")
        val dataImports = ArchitectureTestSupport.FileImports(emptyMap(), emptySet())
        val aliases =
            listOf(
                TypeAliasInfo(fqName = aliasFq, targetText = domainChat, packageName = "com.example.data", imports = dataImports),
                TypeAliasInfo(fqName = chainAliasFq, targetText = "ChatAlias", packageName = "com.example.data", imports = dataImports),
            )
        val domainAliases = computeDomainTypeAliases(aliases, declared, setOf(domainChat))
        assertEquals(setOf(aliasFq, chainAliasFq), domainAliases)

        assertEquals(
            listOf(aliasFq),
            resolveDomainReturnTypes("ChatAlias", "com.example.data", dataImports, declared, setOf(domainChat), domainAliases),
        )
        assertEquals(
            listOf(domainChat),
            resolveDomainReturnTypes(
                returnTypeText = "T",
                packageName = "com.example.data",
                imports = dataImports,
                declaredFqNames = declared,
                domainFqNames = setOf(domainChat),
                domainTypeAliasFqNames = domainAliases,
                typeParamBounds = mapOf("T" to listOf(domainChat)),
            ),
        )
        assertEquals(
            emptyList<String>(),
            resolveDomainReturnTypes(
                returnTypeText = "T",
                packageName = "com.example.data",
                imports = dataImports,
                declaredFqNames = declared,
                domainFqNames = setOf(domainChat),
                domainTypeAliasFqNames = domainAliases,
                typeParamBounds = mapOf("T" to listOf("Entity")),
            ),
        )
    }

    @Test
    fun `exemptions are pinned by signature and return type`() {
        val daoFq = "com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageQueryDao"
        assertTrue("$daoFq.getMessageChatIdById(MessageId):ChatId?" in EXEMPT_DOMAIN_RETURN_METHODS)
        assertTrue("$daoFq.getAllIds():List<MessageId>" in EXEMPT_DOMAIN_RETURN_METHODS)
        assertEquals(
            "$daoFq.getMessageChatIdById(MessageId):ChatId?",
            exemptionKey(daoFq, "getMessageChatIdById", listOf("MessageId"), "ChatId?"),
        )
        // Mutating the exempted return to a domain model type, or adding
        // a same-name overload, no longer matches the pinned key.
        assertTrue(
            exemptionKey(daoFq, "getMessageChatIdById", listOf("MessageId"), "Chat") !in EXEMPT_DOMAIN_RETURN_METHODS,
        )
        assertTrue(
            exemptionKey(daoFq, "getAllIds", listOf("String"), "List<MessageId>") !in EXEMPT_DOMAIN_RETURN_METHODS,
        )
        assertTrue(
            exemptionKey(daoFq, "getAllIds", emptyList(), "List<Chat>") !in EXEMPT_DOMAIN_RETURN_METHODS,
        )
    }

    @Test
    fun `resolution respects explicit same package wildcard precedence`() {
        val domainChat = "com.browntowndev.enclave.domain.model.Chat"
        val samePackageChat = "com.example.data.Chat"
        val declared = setOf(domainChat, samePackageChat)
        val wildcardOnly = ArchitectureTestSupport.FileImports(emptyMap(), setOf("com.browntowndev.enclave.domain.model"))

        // Same-package entity shadows the wildcard-imported domain type.
        assertEquals(
            samePackageChat,
            ArchitectureTestSupport.resolveTypeToken("Chat", "com.example.data", wildcardOnly, declared),
        )
        assertEquals(
            emptyList<String>(),
            resolveDomainReturnTypes("Chat", "com.example.data", wildcardOnly, declared, setOf(domainChat), emptySet()),
        )
        // With no same-package declaration, the wildcard domain type wins.
        assertEquals(
            listOf(domainChat),
            resolveDomainReturnTypes("Chat", "com.example.data", wildcardOnly, setOf(domainChat), setOf(domainChat), emptySet()),
        )
        // An explicit non-domain import beats the wildcard domain type.
        val explicit =
            ArchitectureTestSupport.FileImports(
                mapOf("Chat" to samePackageChat),
                setOf("com.browntowndev.enclave.domain.model"),
            )
        assertEquals(
            emptyList<String>(),
            resolveDomainReturnTypes("Chat", "com.example.data", explicit, declared, setOf(domainChat), emptySet()),
        )
    }

    private data class DaoFunction(
        val daoFqName: String,
        val declaringFqName: String,
        val fn: KoFunctionDeclaration,
        val typeParamBounds: Map<String, List<String>>,
    )

    private fun fqNameOf(decl: KoClassAndInterfaceDeclaration): String = decl.fullyQualifiedName ?: decl.name

    private fun relativePathOf(decl: KoClassAndInterfaceDeclaration): String =
        ArchitectureTestSupport.relativePath(decl.containingFile)

    private fun fileImports(file: KoFileDeclaration): ArchitectureTestSupport.FileImports =
        importsByPath.getOrPut(file.path) { ArchitectureTestSupport.collectFileImports(file) }

    private fun declarationsWithAnnotation(annotationFqName: String): List<KoClassAndInterfaceDeclaration> =
        allDecls.filter { decl ->
            val packageName = decl.containingFile.packagee?.name.orEmpty()
            decl.annotations.any { annotation ->
                ArchitectureTestSupport.resolveAnnotationFqName(
                    annotationText = annotation.text,
                    packageName = packageName,
                    imports = fileImports(decl.containingFile),
                    declaredFqNames = declaredFqNames,
                ) == annotationFqName
            }
        }

    private fun typeAliasFqNames(): Set<String> =
        productionScope.typeAliases.mapNotNull { alias ->
            alias.fullyQualifiedName
                ?: alias.containingFile.packagee?.name?.let { pkg -> "$pkg.${alias.name}" }
        }.toSet()

    private fun typeAliasInfos(): List<TypeAliasInfo> =
        productionScope.typeAliases.map { alias ->
            val pkg = alias.containingFile.packagee?.name.orEmpty()
            TypeAliasInfo(
                fqName = alias.fullyQualifiedName ?: if (pkg.isEmpty()) alias.name else "$pkg.${alias.name}",
                targetText = extractTypeAliasTarget(alias.text).orEmpty(),
                packageName = pkg,
                imports = fileImports(alias.containingFile),
            )
        }

    private fun parentFqNamesOf(decl: KoClassAndInterfaceDeclaration): List<String> {
        val packageName = decl.containingFile.packagee?.name.orEmpty()
        val imports = fileImports(decl.containingFile)
        return decl.parents().mapNotNull { parent ->
            val raw = parent.text.substringBefore('(').substringBefore('<').trim().split(Regex("\\s+")).firstOrNull().orEmpty()
            if (raw.isEmpty()) {
                null
            } else {
                ArchitectureTestSupport.resolveTypeToken(raw, packageName, imports, declaredFqNames)
            }
        }
    }

    private fun typeParamBoundsOf(
        fn: KoFunctionDeclaration,
        declaringDecl: KoClassAndInterfaceDeclaration,
    ): Map<String, List<String>> =
        (fn.typeParameters + declaringDecl.typeParameters).associate { param ->
            param.name to param.upperBounds.map { bound -> bound.text }
        }

    private fun daoFunctions(): List<DaoFunction> =
        buildList {
            declarationsWithAnnotation(ROOM_DAO_FQ).forEach { daoDecl ->
                val daoFqName = fqNameOf(daoDecl)
                val chain = listOf(daoFqName) + ancestorFqNames(daoFqName, parentsByFqName)
                val seenSignatures = mutableSetOf<String>()
                chain.forEach { declaringFqName ->
                    val declaringDecl = byFqName[declaringFqName] ?: return@forEach
                    declaringDecl.functions().forEach { fn ->
                        val signature =
                            fn.name + "(" +
                                fn.parameters.joinToString(",") { param ->
                                    param.type.text.replace(Regex("\\s+"), "")
                                } + ")"
                        if (!seenSignatures.add(signature)) return@forEach
                        add(DaoFunction(daoFqName, declaringFqName, fn, typeParamBoundsOf(fn, declaringDecl)))
                    }
                }
            }
        }

    private fun exemptionKey(declaringFqName: String, fn: KoFunctionDeclaration): String =
        exemptionKey(
            declaringFqName = declaringFqName,
            methodName = fn.name,
            paramTypeTexts = fn.parameters.map { param -> param.type.text },
            returnTypeText = fn.returnType?.text,
        )

    companion object {
        private const val DATA_MODULE_PREFIX = "core/infrastructure/data/src/main/"
        private const val DOMAIN_PACKAGE_PREFIX = "com.browntowndev.enclave.domain."
        private const val ROOM_ENTITY_FQ = "androidx.room.Entity"
        private const val ROOM_DAO_FQ = "androidx.room.Dao"

        internal data class TypeAliasInfo(
            val fqName: String,
            val targetText: String,
            val packageName: String,
            val imports: ArchitectureTestSupport.FileImports,
        )

        /**
         * The only `@Dao` methods returning a domain type (ENC-904 census),
         * pinned by declaring type, name, parameter types, and return
         * type: `MessageQueryDao.getMessageChatIdById(MessageId): ChatId?`
         * and `MessageQueryDao.getAllIds(): List<MessageId>` are
         * `SELECT chat_id` / `SELECT id` column projections typed with
         * the String-backed domain ID value classes (`ChatId` /
         * `MessageId`) instead of bare `String`. ID value classes only;
         * no domain model payload crosses a DAO boundary. Do not extend
         * — new projections return `String` and convert in the
         * repository if this ratchets. Any signature change to an
         * exempted method drops it out of this set and re-triggers the
         * check.
         */
        private val EXEMPT_DOMAIN_RETURN_METHODS: Set<String> =
            setOf(
                "com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageQueryDao" +
                    ".getMessageChatIdById(MessageId):ChatId?",
                "com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageQueryDao" +
                    ".getAllIds():List<MessageId>",
            )

        private fun isDomainFqName(
            fqName: String,
            domainFqNames: Set<String>,
            domainTypeAliasFqNames: Set<String>,
        ): Boolean =
            fqName in domainFqNames ||
                fqName in domainTypeAliasFqNames ||
                fqName.startsWith(DOMAIN_PACKAGE_PREFIX)

        /**
         * Every domain (or domain-alias) type a return-type text
         * resolves to. Pure: tokens resolve through
         * [ArchitectureTestSupport.resolveTypeToken] with Kotlin
         * precedence; a bare type-parameter token decides by its upper
         * bounds instead (real Kotlin shadows imports with type
         * parameters). Lowercase-starting tokens are judged by
         * resolution, never filtered out first, so fully-qualified
         * domain types (`Flow<com.…domain.…Chat>`) are caught.
         */
        internal fun resolveDomainReturnTypes(
            returnTypeText: String,
            packageName: String,
            imports: ArchitectureTestSupport.FileImports,
            declaredFqNames: Set<String>,
            domainFqNames: Set<String>,
            domainTypeAliasFqNames: Set<String>,
            typeParamBounds: Map<String, List<String>> = emptyMap(),
        ): List<String> =
            ArchitectureTestSupport.typeTokens(returnTypeText).flatMap { token ->
                if ('.' !in token && token in typeParamBounds) {
                    typeParamBounds.getValue(token).flatMap { boundText ->
                        ArchitectureTestSupport.typeTokens(boundText).mapNotNull { boundToken ->
                            ArchitectureTestSupport
                                .resolveTypeToken(boundToken, packageName, imports, declaredFqNames)
                                ?.takeIf { winner -> isDomainFqName(winner, domainFqNames, domainTypeAliasFqNames) }
                        }
                    }
                } else {
                    val winner =
                        ArchitectureTestSupport.resolveTypeToken(token, packageName, imports, declaredFqNames)
                    listOfNotNull(
                        winner?.takeIf { resolved -> isDomainFqName(resolved, domainFqNames, domainTypeAliasFqNames) },
                    )
                }
            }.distinct()

        /**
         * Fixpoint expansion of scanned typealiases: an alias is a
         * domain alias when any token of its target text resolves (in
         * the alias file's own package/import context) to a domain type
         * or to another domain alias. Bounded and cycle-guarded;
         * generic alias targets contribute all of their tokens.
         */
        internal fun computeDomainTypeAliases(
            aliases: List<TypeAliasInfo>,
            declaredFqNames: Set<String>,
            domainFqNames: Set<String>,
        ): Set<String> {
            val result = mutableSetOf<String>()
            var changed = true
            while (changed) {
                changed = false
                aliases.forEach { alias ->
                    if (alias.fqName in result) return@forEach
                    val hitsDomain =
                        ArchitectureTestSupport.typeTokens(alias.targetText).any { token ->
                            val winner =
                                ArchitectureTestSupport.resolveTypeToken(
                                    token,
                                    alias.packageName,
                                    alias.imports,
                                    declaredFqNames,
                                )
                            winner != null && isDomainFqName(winner, domainFqNames, result)
                        }
                    if (hitsDomain) {
                        result += alias.fqName
                        changed = true
                    }
                }
            }
            return result
        }

        /** Breadth-first supertype closure, cycle-guarded and deduped. */
        internal fun ancestorFqNames(
            startFqName: String,
            parentsByFqName: Map<String, List<String>>,
        ): List<String> {
            val visited = mutableSetOf(startFqName)
            val queue = ArrayDeque<String>()
            queue.addAll(parentsByFqName[startFqName].orEmpty())
            val result = mutableListOf<String>()
            while (queue.isNotEmpty()) {
                val next = queue.removeFirst()
                if (!visited.add(next)) continue
                result += next
                queue.addAll(parentsByFqName[next].orEmpty())
            }
            return result
        }

        /** `FqName.method(paramTypes):ReturnType` with whitespace removed. */
        internal fun exemptionKey(
            declaringFqName: String,
            methodName: String,
            paramTypeTexts: List<String>,
            returnTypeText: String?,
        ): String {
            fun normalize(text: String): String = text.replace(Regex("\\s+"), "")
            return declaringFqName + "." + methodName + "(" +
                paramTypeTexts.joinToString(",") { normalize(it) } + "):" +
                normalize(returnTypeText.orEmpty())
        }

        /**
         * The target type text of a `typealias Name = Target`
         * declaration, bounded to the first `=` onward. Alias texts
         * carry no other `=` in practice (generic bounds use `:`).
         */
        internal fun extractTypeAliasTarget(declarationText: String): String? =
            Regex("""=\s*(.+)$""", setOf(RegexOption.DOT_MATCHES_ALL))
                .find(declarationText)
                ?.groupValues
                ?.get(1)
                ?.trim()
                ?.trimEnd(';')
    }
}
