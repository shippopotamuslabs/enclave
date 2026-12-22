package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.container.KoScope
import com.lemonappdev.konsist.api.declaration.KoFunctionDeclaration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Modifier-last ratchet for public composables in
 * `:core:presentation:ui` (ENC-904 slice 2, gospel
 * `android/compose.md`: "Layout emitters take
 * `modifier: Modifier = Modifier` last and apply it outermost").
 *
 * Invariant, precisely as encoded here:
 * - Scope: top-level functions in `:core:presentation:ui` main
 *   sources (`fn.isTopLevel`), publicly visible
 *   (`fn.hasPublicOrDefaultModifier`, i.e. `public` or no visibility
 *   modifier), annotated `@Composable` resolved by fully-qualified
 *   name via [ArchitectureTestSupport.resolveAnnotationFqName]
 *   (import aliases included; an unrelated same-named annotation
 *   does not match), and not `@Preview` previews (same resolution).
 * - "Layout-emitting" is operationalized structurally as
 *   *modifier-bearing*: a function is in scope when it declares a
 *   parameter whose type resolves to `androidx.compose.ui.Modifier`.
 *   Resolution happens once per parameter at the Konsist boundary
 *   ([isComposeModifierType]): trailing `?` and outer parentheses
 *   are stripped, in-scope typealiases are expanded to their target
 *   type, and only an exact fully-qualified match counts — an
 *   explicit or wildcard import of a *different* `Modifier`, a
 *   same-package `Modifier` declared in scope, or a bare unresolved
 *   `Modifier` is not Compose's. Body analysis to prove a
 *   composable emits layout is not attempted: any public composable
 *   exposing a `Modifier` parameter counts, whether it applies it
 *   to its own root layout or merely forwards it, because callers
 *   cannot tell the difference.
 * - A modifier-bearing function complies when every `Modifier`
 *   parameter is named `modifier`, is declared non-nullable,
 *   defaults to `Modifier` (any spelling resolving to it at the
 *   boundary: bare, fully-qualified, or aliased), and sits as the
 *   last parameter once trailing lambda parameters
 *   are discounted. A trailing lambda parameter is one whose type,
 *   after unwrapping outer parentheses and a trailing `?`, has its
 *   `->` at top level (`() -> Unit`, `BoxScope.() -> Unit`,
 *   `(String) -> Unit`, `((Float) -> Unit)?`); a collection of
 *   lambdas (`List<() -> Unit>`) is not a trailing lambda. Any run
 *   of trailing lambda parameters is discounted, so
 *   `modifier` before a content lambda complies; non-lambda
 *   parameters (including callbacks) after `modifier` do not.
 * - Receiver scopes: extension functions count (the receiver is not
 *   a parameter); the receiver type is part of the pinned signature.
 * - Overloads are judged and pinned independently, by exact
 *   fully-qualified signature (package, receiver, name, and per
 *   parameter `name:normalizedType=defaultText` in declaration
 *   order), so renaming a pinned `modifier` parameter or changing
 *   or dropping its default drops it out of the ratchet.
 * - Out of scope, deliberately: member/local composables
 *   (`isTopLevel` false, e.g. receiver-scope members and lambda
 *   members), private/internal composables, previews, and public
 *   composables declaring no `Modifier` parameter at all (census:
 *   52 of 156, including the theme/scaffold/dialog wrappers and
 *   large form sections whose shapes are separate migrations, plus
 *   `remember*` / `*Colors()` style composable helpers). Giving
 *   those a modifier parameter is a different change from ordering
 *   an existing one; when one gains a parameter it enters this
 *   gate immediately.
 *
 * Ratchet (ENC-785 slice-1 / Room-isolation pattern): the 66
 * current violations are pinned by exact signature in
 * [ALLOWED_MODIFIER_VIOLATIONS]. The gate fails on any violation
 * not pinned (new or signature-changed), and on any pinned entry
 * no longer present, so the allowlist only shrinks: fix a
 * composable by moving `modifier` last (before trailing content
 * lambdas) and delete its entry in the same change.
 *
 * Census at base `d726f715b` over `:core:presentation:ui` main
 * sources: 156 public top-level non-preview `@Composable`
 * functions; 104 declare a `Modifier` parameter; 42 already
 * comply; 62 misplace it (all 62 defaults are already
 * `= Modifier` and all are named `modifier`, so every pinned entry
 * at census was a pure ordering violation). Four more violations
 * landed after the census and were pinned when found, and the
 * module has grown since: on current main the census is 168
 * scoped / 114 modifier-bearing / 48 complying / 66 violating.
 * The slice-1 census reported 116 gaps module-wide; under this
 * contract the count at census base was 114 (62 misplaced + 52
 * with no modifier parameter), the difference being base drift
 * and counting of the no-modifier remainder, which this slice
 * explicitly leaves out of scope.
 */
class ModifierLastKonsistTest {
    private val uiScope: KoScope by lazy {
        ArchitectureTestSupport.loadScope(UI_KOTLIN_DIR)
    }
    private val allDecls by lazy { ArchitectureTestSupport.allDeclarations(uiScope) }
    private val declaredFqNames: Set<String> by lazy {
        ArchitectureTestSupport.declaredFqNames(uiScope, allDecls)
    }

    private val modifierAliasTargets: Map<String, ArchitectureTestSupport.TypeAliasTarget> by lazy {
        ArchitectureTestSupport.typeAliasTargets(uiScope)
    }

    private fun inScopeFunctions(): List<KoFunctionDeclaration> =
        uiScope
            .functions()
            .filter { fn -> fn.isTopLevel && fn.hasPublicOrDefaultModifier }
            .filter { fn ->
                val packageName = fn.containingFile.packagee?.name.orEmpty()
                val imports = ArchitectureTestSupport.cachedFileImports(fn.containingFile)
                fn.annotations.any { annotation ->
                    annotationResolvesTo(annotation.text, packageName, imports, declaredFqNames, COMPOSABLE_FQ)
                } &&
                    fn.annotations.none { annotation ->
                        annotationResolvesTo(annotation.text, packageName, imports, declaredFqNames, PREVIEW_FQ)
                    }
            }

    /**
     * The one per-function snapshot the gate consumes: parameters
     * normalized once, Modifier-ness and default correctness resolved
     * once at this Konsist boundary, signature key and violations
     * derived from that single pass.
     */
    private fun KoFunctionDeclaration.snapshot(): FunctionSnapshot {
        val packageName = containingFile.packagee?.name.orEmpty()
        val imports = ArchitectureTestSupport.cachedFileImports(containingFile)
        val params =
            parameters.map { param ->
                val normalizedType = ArchitectureTestSupport.normalizeTypeText(param.type.text)
                val defaultText = param.defaultValue?.replace(WHITESPACE_REGEX, "")
                ParamInfo(
                    name = param.name,
                    normalizedType = normalizedType,
                    defaultText = defaultText,
                    isModifier =
                        isComposeModifierType(
                            normalizedType,
                            packageName,
                            imports,
                            declaredFqNames,
                            modifierAliasTargets,
                        ),
                    defaultIsModifier =
                        defaultText != null &&
                            isModifierDefaultText(
                                defaultText,
                                packageName,
                                imports,
                                declaredFqNames,
                                modifierAliasTargets,
                            ),
                )
            }
        val receiverText = receiverType?.text?.let { ArchitectureTestSupport.normalizeTypeText(it) }
        return FunctionSnapshot(
            params = params,
            signatureKey = signatureKey(packageName, receiverText, name, params),
            violations = modifierViolations(params),
        )
    }

    @Test
    fun `ui scope loads public composables and modifier bearing subset`() {
        val scoped = inScopeFunctions()
        val bearing = scoped.map { it.snapshot() }.filter { it.isModifierBearing }
        assertTrue(uiScope.files.isNotEmpty(), "Expected UI Kotlin files to be loaded")
        assertTrue(
            scoped.size >= 100,
            "Expected at least 100 public top-level @Composable functions, found ${scoped.size}",
        )
        assertTrue(
            bearing.size >= 90,
            "Expected at least 90 modifier-bearing composables, found ${bearing.size}",
        )
        assertTrue(
            scoped.any { it.name == "EnclaveSurface" } && scoped.any { it.name == "EnclaveDivider" },
            "Expected EnclaveSurface/EnclaveDivider in the public composable census",
        )
    }

    @Test
    fun `modifier parameter is last non-trailing-lambda in public ui composables`() {
        val current = linkedSetOf<String>()
        val violations = mutableListOf<String>()
        inScopeFunctions().forEach { fn ->
            val snapshot = fn.snapshot()
            if (!snapshot.isModifierBearing || snapshot.violations.isEmpty()) return@forEach
            val key = snapshot.signatureKey
            current += key
            if (key in ALLOWED_MODIFIER_VIOLATIONS) return@forEach
            violations +=
                "$key: ${snapshot.violations.joinToString("; ")} " +
                    "(${ArchitectureTestSupport.relativePath(fn.containingFile)})"
        }
        val stale = ALLOWED_MODIFIER_VIOLATIONS - current
        assertTrue(
            violations.isEmpty(),
            "Public `:core:presentation:ui` composables must take " +
                "`modifier: Modifier = Modifier` as the last non-trailing-lambda parameter. " +
                "Move `modifier` last (before trailing content lambdas) — do not extend the " +
                "ratchet allowlist:\n" + violations.joinToString("\n"),
        )
        assertTrue(
            stale.isEmpty(),
            "Stale Modifier-last allowlist entries (the composable now complies or changed " +
                "signature) — delete them so the ratchet shrinks:\n" + stale.joinToString("\n"),
        )
    }

    private fun param(
        name: String,
        type: String,
        default: String? = null,
        isModifier: Boolean = false,
        defaultIsModifier: Boolean = false,
    ): ParamInfo = ParamInfo(name, type, default, isModifier, defaultIsModifier)

    private fun modifierParam(
        name: String = "modifier",
        type: String = "Modifier",
        default: String? = "Modifier",
    ): ParamInfo = param(name, type, default, isModifier = true, defaultIsModifier = default != null)

    @Test
    fun `modifier last and before trailing lambdas complies`() {
        fun check(vararg params: ParamInfo): List<String> = modifierViolations(params.toList())

        val modifier = modifierParam()
        assertEquals(emptyList<String>(), check(param("text", "String"), modifier))
        // Before a single trailing content lambda.
        assertEquals(emptyList<String>(), check(modifier, param("content", "BoxScope.()->Unit")))
        // Before a run of trailing lambdas, nullable and paren-wrapped included.
        assertEquals(
            emptyList<String>(),
            check(
                param("onClick", "()->Unit"),
                modifier,
                param("content", "ColumnScope.()->Unit"),
                param("footer", "((Float)->Unit)?"),
            ),
        )
        // Fully-qualified and aliased spellings whose boundary resolution
        // canonicalizes them to Compose Modifier also comply.
        assertEquals(
            emptyList<String>(),
            check(
                param("text", "String"),
                modifierParam(type = "androidx.compose.ui.Modifier", default = "androidx.compose.ui.Modifier"),
            ),
        )
        assertEquals(
            emptyList<String>(),
            check(param("text", "String"), modifierParam(type = "Mod", default = "Mod")),
        )
        // No modifier parameter: out of scope for this gate.
        assertEquals(emptyList<String>(), check(param("text", "String")))
    }

    @Test
    fun `misplaced or misshapen modifier is flagged`() {
        fun check(vararg params: ParamInfo): List<String> = modifierViolations(params.toList())

        val modifier = modifierParam()
        // Modifier first, non-lambda parameters after it.
        assertTrue(check(modifier, param("color", "Color")).isNotEmpty())
        // Modifier before a trailing non-lambda parameter.
        assertTrue(
            check(param("text", "String"), modifier, param("enabled", "Boolean", "true")).isNotEmpty(),
        )
        // A collection of lambdas is not a trailing lambda slot.
        assertTrue(check(modifier, param("actions", "List<()->Unit>")).isNotEmpty())
        // Missing or wrong default.
        assertTrue(check(modifierParam(default = null)).isNotEmpty())
        assertTrue(
            check(param("modifier", "Modifier", "Modifier.Companion", isModifier = true)).isNotEmpty(),
        )
        // Wrong parameter name.
        assertTrue(check(modifierParam(name = "myModifier")).isNotEmpty())
        // Nullable Modifier is misshapen even when named, defaulted, and last.
        assertTrue(check(modifierParam(type = "Modifier?")).isNotEmpty())
        // Two Modifier parameters: the earlier one is misplaced.
        assertTrue(check(modifier, modifierParam(name = "other")).isNotEmpty())
    }

    @Test
    fun `modifier type and default resolution canonicalize spellings`() {
        val noImports = ArchitectureTestSupport.FileImports(emptyMap(), emptySet())
        val composeImport = ArchitectureTestSupport.FileImports(mapOf("Modifier" to MODIFIER_FQ), emptySet())
        val aliasImport = ArchitectureTestSupport.FileImports(mapOf("Mod" to MODIFIER_FQ), emptySet())

        fun isModifier(
            type: String,
            pkg: String = "com.example.ui",
            imports: ArchitectureTestSupport.FileImports = composeImport,
            declared: Set<String> = emptySet(),
            aliases: Map<String, ArchitectureTestSupport.TypeAliasTarget> = emptyMap(),
        ): Boolean = isComposeModifierType(type, pkg, imports, declared, aliases)

        fun defaultIsModifier(
            default: String,
            imports: ArchitectureTestSupport.FileImports = composeImport,
            declared: Set<String> = emptySet(),
            aliases: Map<String, ArchitectureTestSupport.TypeAliasTarget> = emptyMap(),
        ): Boolean = isModifierDefaultText(default, "com.example.ui", imports, declared, aliases)

        // Explicit, fully-qualified, aliased, and wildcard Compose spellings.
        assertTrue(isModifier("Modifier"))
        assertTrue(isModifier("androidx.compose.ui.Modifier", imports = noImports))
        assertTrue(isModifier("Mod", imports = aliasImport))
        assertTrue(
            isModifier(
                "Modifier",
                imports = ArchitectureTestSupport.FileImports(emptyMap(), setOf("androidx.compose.ui")),
            ),
        )
        // Nullable and paren-wrapped spellings still resolve (the shape
        // check in modifierViolations flags the nullable form).
        assertTrue(isModifier("Modifier?"))
        assertTrue(isModifier("(Modifier)"))
        // Non-Compose Modifier types never resolve to Compose's Modifier.
        assertFalse(
            isModifier(
                "Modifier",
                imports = ArchitectureTestSupport.FileImports(mapOf("Modifier" to "com.other.Modifier"), emptySet()),
            ),
        )
        assertFalse(
            isModifier(
                "Modifier",
                imports = ArchitectureTestSupport.FileImports(emptyMap(), setOf("com.other")),
            ),
        )
        assertFalse(isModifier("Modifier", imports = noImports, declared = setOf("com.example.ui.Modifier")))
        assertFalse(isModifier("Modifier", imports = noImports))
        assertFalse(isModifier("List<Modifier>"))

        // In-scope typealiases expand to their target, across chains.
        val aliases =
            mapOf(
                "com.example.ui.MyModifier" to
                    ArchitectureTestSupport.TypeAliasTarget("Modifier", "com.example.ui", composeImport),
                "com.example.ui.YourModifier" to
                    ArchitectureTestSupport.TypeAliasTarget("MyModifier", "com.example.ui", noImports),
            )
        val declaredAliases = setOf("com.example.ui.MyModifier", "com.example.ui.YourModifier")
        assertTrue(isModifier("MyModifier", imports = noImports, declared = declaredAliases, aliases = aliases))
        assertTrue(isModifier("YourModifier", imports = noImports, declared = declaredAliases, aliases = aliases))

        // Defaults canonicalize the same way; lookalikes do not.
        assertTrue(defaultIsModifier("Modifier"))
        assertTrue(defaultIsModifier("androidx.compose.ui.Modifier", imports = noImports))
        assertTrue(defaultIsModifier("Mod", imports = aliasImport))
        assertTrue(defaultIsModifier("MyModifier", imports = noImports, declared = declaredAliases, aliases = aliases))
        assertTrue(defaultIsModifier("(Modifier)"))
        assertFalse(defaultIsModifier("Modifier.Companion"))
        assertFalse(defaultIsModifier("com.other.Modifier", imports = noImports))
        assertFalse(defaultIsModifier("Modifier.then(Modifier)"))
    }

    @Test
    fun `composable and preview annotations resolve by fully qualified name`() {
        val pkg = "com.example.ui"
        val aliased =
            ArchitectureTestSupport.FileImports(
                mapOf("Comp" to COMPOSABLE_FQ, "Prev" to PREVIEW_FQ),
                emptySet(),
            )
        // Aliased imports resolve to the Compose annotations.
        assertTrue(annotationResolvesTo("@Comp", pkg, aliased, emptySet(), COMPOSABLE_FQ))
        assertTrue(annotationResolvesTo("@Prev", pkg, aliased, emptySet(), PREVIEW_FQ))
        // Explicit and wildcard Compose imports resolve too.
        val explicit = ArchitectureTestSupport.FileImports(mapOf("Composable" to COMPOSABLE_FQ), emptySet())
        assertTrue(annotationResolvesTo("@Composable", pkg, explicit, emptySet(), COMPOSABLE_FQ))
        val wildcard =
            ArchitectureTestSupport.FileImports(emptyMap(), setOf("androidx.compose.runtime"))
        assertTrue(annotationResolvesTo("@Composable", pkg, wildcard, emptySet(), COMPOSABLE_FQ))
        // An unrelated same-named annotation does not match, and a bare
        // name with no Compose import does not match either.
        val foreign = ArchitectureTestSupport.FileImports(mapOf("Composable" to "com.other.Composable"), emptySet())
        assertFalse(annotationResolvesTo("@Composable", pkg, foreign, emptySet(), COMPOSABLE_FQ))
        assertFalse(
            annotationResolvesTo(
                "@Composable",
                pkg,
                ArchitectureTestSupport.FileImports(emptyMap(), emptySet()),
                emptySet(),
                COMPOSABLE_FQ,
            ),
        )
        assertFalse(annotationResolvesTo("@Preview", pkg, aliased, emptySet(), PREVIEW_FQ))
    }

    @Test
    fun `trailing lambda detection unwraps nullable and parens`() {
        assertTrue(isTrailingLambdaType("()->Unit"))
        assertTrue(isTrailingLambdaType("BoxScope.()->Unit"))
        assertTrue(isTrailingLambdaType("(String)->Unit"))
        assertTrue(isTrailingLambdaType("(()->Unit)?"))
        assertTrue(isTrailingLambdaType("((Float)->Unit)?"))
        assertTrue(isTrailingLambdaType("(password:String,enableBiometric:Boolean)->Unit"))
        assertFalse(isTrailingLambdaType("List<()->Unit>"))
        assertFalse(isTrailingLambdaType("Map<String,(Int)->Unit>"))
        assertFalse(isTrailingLambdaType("Modifier"))
        assertFalse(isTrailingLambdaType("String?"))
        // Nested arrows do not corrupt depth tracking in either direction.
        assertFalse(isTrailingLambdaType("Pair<()->Unit,()->Unit>"))
        assertTrue(isTrailingLambdaType("((Int)->Unit)->Unit"))
        assertFalse(isTrailingLambdaType("List<(Int)->Unit>"))
    }

    @Test
    fun `type normalization strips annotations and whitespace`() {
        assertEquals(
            "ColumnScope.()->Unit",
            ArchitectureTestSupport.normalizeTypeText("@Composable ColumnScope.() -> Unit"),
        )
        assertEquals(
            "(ColumnScope.()->Unit)?",
            ArchitectureTestSupport.normalizeTypeText("(@Composable ColumnScope.() -> Unit)?"),
        )
        assertEquals("List<String>?", ArchitectureTestSupport.normalizeTypeText(" List < String > ? "))
        // Nested parentheses and a paren inside a string argument are
        // stripped with the whole annotation, leaving no residue.
        assertEquals(
            "List<String>",
            ArchitectureTestSupport.normalizeTypeText("@Foo(bar(1),\"a)b\") List<String>"),
        )
        assertEquals(
            "Map<String,(Int)->Unit>",
            ArchitectureTestSupport.normalizeTypeText("@Foo((1)) Map<String, (Int) -> Unit>"),
        )
    }

    @Test
    fun `violations are pinned by exact fully qualified signature`() {
        val pkg = "com.browntowndev.enclave.core.ui.component.enclave"
        val dividerParams =
            listOf(
                modifierParam(),
                param("thickness", "Dp", "1.dp"),
                param("color", "Color", "MaterialTheme.colorScheme.outlineVariant"),
            )
        val divider =
            "com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider" +
                "(modifier:Modifier=Modifier,thickness:Dp=1.dp," +
                "color:Color=MaterialTheme.colorScheme.outlineVariant)"
        assertTrue(divider in ALLOWED_MODIFIER_VIOLATIONS)
        assertEquals(
            divider,
            signatureKey(
                packageName = pkg,
                receiverText = null,
                functionName = "EnclaveDivider",
                params = dividerParams,
            ),
        )
        // Changing a parameter type, or adding an overload of the
        // same name, drops out of the pinned set.
        assertFalse(
            signatureKey(
                packageName = pkg,
                receiverText = null,
                functionName = "EnclaveDivider",
                params =
                    listOf(
                        modifierParam(),
                        param("thickness", "Int", "1"),
                        dividerParams[2],
                    ),
            ) in ALLOWED_MODIFIER_VIOLATIONS,
        )
        // Renaming the modifier parameter also drops out of the pinned set.
        assertFalse(
            signatureKey(
                packageName = pkg,
                receiverText = null,
                functionName = "EnclaveDivider",
                params = listOf(modifierParam(name = "mod"), dividerParams[1], dividerParams[2]),
            ) in ALLOWED_MODIFIER_VIOLATIONS,
        )
        // Changing or dropping the modifier default drops out too.
        assertFalse(
            signatureKey(
                packageName = pkg,
                receiverText = null,
                functionName = "EnclaveDivider",
                params = listOf(modifierParam(default = null), dividerParams[1], dividerParams[2]),
            ) in ALLOWED_MODIFIER_VIOLATIONS,
        )
        assertFalse(
            signatureKey(
                packageName = pkg,
                receiverText = null,
                functionName = "EnclaveDivider",
                params =
                    listOf(
                        param("modifier", "Modifier", "Modifier.Companion", isModifier = true),
                        dividerParams[1],
                        dividerParams[2],
                    ),
            ) in ALLOWED_MODIFIER_VIOLATIONS,
        )
        // A receiver-scope overload is a different signature.
        assertFalse(
            signatureKey(
                packageName = pkg,
                receiverText = "RowScope",
                functionName = "EnclaveDivider",
                params = dividerParams,
            ) in ALLOWED_MODIFIER_VIOLATIONS,
        )
    }

    /**
     * One parameter as resolved at the Konsist boundary: [isModifier]
     * and [defaultIsModifier] are the resolution verdicts the pure
     * checker consumes, so synthetic values faithfully represent the
     * production decision instead of re-deriving it from type text.
     */
    internal data class ParamInfo(
        val name: String,
        val normalizedType: String,
        val defaultText: String?,
        val isModifier: Boolean,
        val defaultIsModifier: Boolean,
    )

    private data class FunctionSnapshot(
        val params: List<ParamInfo>,
        val signatureKey: String,
        val violations: List<String>,
    ) {
        val isModifierBearing: Boolean get() = params.any { it.isModifier }
    }

    companion object {
        private const val UI_KOTLIN_DIR = "core/presentation/ui/src/main/kotlin"
        private const val MODIFIER_FQ = "androidx.compose.ui.Modifier"
        private const val COMPOSABLE_FQ = "androidx.compose.runtime.Composable"
        private const val PREVIEW_FQ = "androidx.compose.ui.tooling.preview.Preview"
        private const val MAX_ALIAS_HOPS = 10

        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val IDENTIFIER_PATH_REGEX = Regex("""[A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z_][A-Za-z0-9_]*)*""")

        /** True when [annotationText] resolves to [annotationFqName] (aliases included). */
        internal fun annotationResolvesTo(
            annotationText: String,
            packageName: String,
            imports: ArchitectureTestSupport.FileImports,
            declaredFqNames: Set<String>,
            annotationFqName: String,
        ): Boolean =
            ArchitectureTestSupport.resolveAnnotationFqName(
                annotationText,
                packageName,
                imports,
                declaredFqNames,
            ) == annotationFqName

        /**
         * Whether [normalizedType] is Compose `Modifier`: true only
         * when its token — after stripping trailing `?` and outer
         * parentheses, and expanding in-scope typealiases to their
         * targets — resolves to exactly [MODIFIER_FQ]. An explicit or
         * wildcard import of a different `Modifier`, a declared
         * same-package `Modifier`, and a bare unresolved `Modifier`
         * all resolve to something else and do not match.
         */
        internal fun isComposeModifierType(
            normalizedType: String,
            packageName: String,
            imports: ArchitectureTestSupport.FileImports,
            declaredFqNames: Set<String>,
            aliasTargets: Map<String, ArchitectureTestSupport.TypeAliasTarget>,
        ): Boolean {
            val token = unwrapTypeWrappers(normalizedType)
            if (!IDENTIFIER_PATH_REGEX.matches(token)) return false
            return resolveWithAliases(token, packageName, imports, declaredFqNames, aliasTargets) == MODIFIER_FQ
        }

        /**
         * Whether a (whitespace-squashed) default expression is exactly
         * a reference to Compose `Modifier`, canonicalizing bare,
         * fully-qualified, and aliased spellings through the same
         * resolution as the parameter type. `Modifier.Companion` and
         * compound expressions do not match.
         */
        internal fun isModifierDefaultText(
            defaultText: String,
            packageName: String,
            imports: ArchitectureTestSupport.FileImports,
            declaredFqNames: Set<String>,
            aliasTargets: Map<String, ArchitectureTestSupport.TypeAliasTarget>,
        ): Boolean {
            val token = unwrapTypeWrappers(defaultText)
            if (!IDENTIFIER_PATH_REGEX.matches(token)) return false
            return resolveWithAliases(token, packageName, imports, declaredFqNames, aliasTargets) == MODIFIER_FQ
        }

        private fun resolveWithAliases(
            token: String,
            packageName: String,
            imports: ArchitectureTestSupport.FileImports,
            declaredFqNames: Set<String>,
            aliasTargets: Map<String, ArchitectureTestSupport.TypeAliasTarget>,
        ): String? {
            var resolved =
                ArchitectureTestSupport.resolveTypeToken(token, packageName, imports, declaredFqNames)
                    ?: return null
            var hops = 0
            while (resolved in aliasTargets && hops < MAX_ALIAS_HOPS) {
                hops++
                val target = aliasTargets.getValue(resolved)
                val targetHead =
                    IDENTIFIER_PATH_REGEX
                        .find(unwrapTypeWrappers(ArchitectureTestSupport.normalizeTypeText(target.targetText)))
                        ?.takeIf { it.range.first == 0 }
                        ?.value
                        ?: return resolved
                resolved =
                    ArchitectureTestSupport.resolveTypeToken(
                        targetHead,
                        target.packageName,
                        target.imports,
                        declaredFqNames,
                    ) ?: return null
            }
            return resolved
        }

        /** [normalizedType] with trailing `?`s and wrapping outer parentheses removed. */
        internal fun unwrapTypeWrappers(normalizedType: String): String {
            var text = normalizedType
            while (true) {
                when {
                    text.endsWith("?") -> text = text.dropLast(1)
                    text.startsWith("(") && matchingParenIsLast(text) -> {
                        text = text.substring(1, text.lastIndex)
                    }
                    else -> return text
                }
            }
        }

        /**
         * True when [normalizedType] is a function type whose `->`
         * sits at top level once outer parentheses / trailing `?`
         * are unwrapped, e.g. `BoxScope.() -> Unit` or
         * `((Float) -> Unit)?`. Arrows nested in generics or
         * parameter lists of an outer type do not count.
         */
        internal fun isTrailingLambdaType(normalizedType: String): Boolean {
            val text = unwrapTypeWrappers(normalizedType)
            var parenDepth = 0
            var angleDepth = 0
            var bracketDepth = 0
            var braceDepth = 0
            var index = 0
            while (index < text.length - 1) {
                when (text[index]) {
                    '(' -> parenDepth++
                    ')' -> parenDepth--
                    '<' -> angleDepth++
                    '>' -> angleDepth--
                    '[' -> bracketDepth++
                    ']' -> bracketDepth--
                    '{' -> braceDepth++
                    '}' -> braceDepth--
                    '-' ->
                        if (text[index + 1] == '>') {
                            if (parenDepth == 0 && angleDepth == 0 && bracketDepth == 0 && braceDepth == 0) {
                                return true
                            }
                            // Nested arrow: consume `->` atomically so its
                            // `>` cannot corrupt angle-bracket depth.
                            index++
                        }
                }
                index++
            }
            return false
        }

        private fun matchingParenIsLast(text: String): Boolean {
            var depth = 0
            text.forEachIndexed { index, char ->
                when (char) {
                    '(' -> depth++
                    ')' -> {
                        depth--
                        if (depth == 0) return index == text.lastIndex
                    }
                }
            }
            return false
        }

        /**
         * Pure ordering/default/name check over one signature.
         * Returns one reason per offending `Modifier` parameter;
         * empty means compliant (or no `Modifier` parameter, which
         * is out of scope). Which parameters are Compose `Modifier`
         * and whether their defaults are, was already resolved at
         * the Konsist boundary into [ParamInfo.isModifier] /
         * [ParamInfo.defaultIsModifier].
         */
        internal fun modifierViolations(params: List<ParamInfo>): List<String> {
            val modifierIndices = params.indices.filter { params[it].isModifier }
            if (modifierIndices.isEmpty()) return emptyList()
            var lastNonLambda = params.lastIndex
            while (lastNonLambda >= 0 && isTrailingLambdaType(params[lastNonLambda].normalizedType)) {
                lastNonLambda--
            }
            return modifierIndices.flatMap { index ->
                val param = params[index]
                buildList {
                    if (param.name != "modifier") {
                        add("parameter '${param.name}' must be named 'modifier'")
                    }
                    if (unwrapTypeWrappers(param.normalizedType) != param.normalizedType) {
                        add("parameter 'modifier' must be declared as non-nullable `Modifier`")
                    }
                    if (!param.defaultIsModifier) {
                        add("parameter 'modifier' must default to `Modifier = Modifier`")
                    }
                    if (index != lastNonLambda) {
                        add("parameter 'modifier' is not the last non-trailing-lambda parameter")
                    }
                }
            }
        }

        /**
         * Exact FQ signature: package + receiver + name + per-parameter
         * `name:normalizedType=defaultText` (empty when no default), so
         * any rename, retype, or default change drops a pinned entry
         * out of the ratchet.
         */
        internal fun signatureKey(
            packageName: String,
            receiverText: String?,
            functionName: String,
            params: List<ParamInfo>,
        ): String {
            val receiverPrefix = receiverText?.let { "$it." }.orEmpty()
            val pkgPrefix = if (packageName.isEmpty()) "" else "$packageName."
            val paramsText =
                params.joinToString(",") { "${it.name}:${it.normalizedType}=${it.defaultText.orEmpty()}" }
            return "$pkgPrefix$receiverPrefix$functionName($paramsText)"
        }

        /**
         * The 66 public `:core:presentation:ui` composables whose
         * `modifier` is not last (62 at the ENC-904 slice-2 census
         * at base `d726f715b`, plus 4 landed since and pinned when
         * found), pinned by exact FQ signature including parameter
         * names and defaults. Do not extend: fix the composable
         * (move `modifier` last, before trailing content lambdas)
         * and delete its entry instead. Any signature change to a
         * pinned entry drops it out of this set and re-triggers
         * the check.
         */
        private val ALLOWED_MODIFIER_VIOLATIONS: Set<String> =
            setOf(
                "com.browntowndev.enclave.core.ui.cac.GitHubRepoPicker(state:GitHubRepoPick" +
                    "erUiState=,selectedRepository:String=,actions:GitHubRepoPickerActions=,cop" +
                    "y:GitHubRepoPickerCopy=,modifier:Modifier=Modifier,sections:List<GitHubRep" +
                    "oPickerSection>?=null,radioSelection:Boolean=false,leadingIcon:(()->Unit)?" +
                    "=null,footer:(()->Unit)?=null,grouped:Boolean=false)",
                "com.browntowndev.enclave.core.ui.component.EnclaveSkeletonBox(shimmer:Encl" +
                    "aveShimmer=,modifier:Modifier=Modifier,shape:Shape=RectangleShape,content:" +
                    "BoxScope.()->Unit={})",
                "com.browntowndev.enclave.core.ui.component.FullscreenMediaActionButton(act" +
                    "ion:FullscreenMediaAction=,modifier:Modifier=Modifier,showLabel:Boolean=tr" +
                    "ue)",
                "com.browntowndev.enclave.core.ui.component.FullscreenMediaDetailScaffold(o" +
                    "nClose:()->Unit=,modifier:Modifier=Modifier,emptyContent:()->Unit={valspec" +
                    "=EnclaveThemeAccessor.specBox(modifier=Modifier.fillMaxSize(),contentAlign" +
                    "ment=Alignment.Center){Text(text=\"Assetnotfound\",style=spec.typography.bod" +
                    "yLarge,color=spec.colors.onMedia,)}},hasContent:Boolean=,content:(contentP" +
                    "adding:PaddingValues)->Unit=)",
                "com.browntowndev.enclave.core.ui.component.PersistentTooltip(description:S" +
                    "tring=,modifier:Modifier=Modifier,iconSize:Int=16,iconButtonSize:Int=20)",
                "com.browntowndev.enclave.core.ui.component.ShimmerText(text:String=,baseCo" +
                    "lor:Color=,highlightColor:Color=,style:TextStyle=,modifier:Modifier=Modifi" +
                    "er,enabled:Boolean=true)",
                "com.browntowndev.enclave.core.ui.component.StandardTrailingAction(icon:Ima" +
                    "geVector=,onClick:()->Unit=,modifier:Modifier=Modifier,enabled:Boolean=tru" +
                    "e,tint:StandardTrailingActionTint=StandardTrailingActionTint.Resting,descr" +
                    "iption:String?=null)",
                "com.browntowndev.enclave.core.ui.component.StandardTrailingAction(painter:" +
                    "androidx.compose.ui.graphics.painter.Painter=,onClick:()->Unit=,modifier:M" +
                    "odifier=Modifier,enabled:Boolean=true,tint:StandardTrailingActionTint=Stan" +
                    "dardTrailingActionTint.Resting,description:String?=null)",
                "com.browntowndev.enclave.core.ui.component.UniversalImageAttachment(uri:St" +
                    "ring=,onClear:()->Unit=,modifier:Modifier=Modifier,contentDescription:Stri" +
                    "ng?=null,isVideo:Boolean=false)",
                "com.browntowndev.enclave.core.ui.component.UniversalInputBar(modifier:Modi" +
                    "fier=Modifier,backgroundColor:Color=MaterialTheme.colorScheme.surface,shap" +
                    "e:Shape=EnclaveNeoTokens.inputBarShape,attachmentContent:(ColumnScope.()->" +
                    "Unit)?=null,inputContent:ColumnScope.()->Unit=,actionContent:(RowScope.()-" +
                    ">Unit)?=null,trailingAction:(RowScope.()->Unit)?=null,isExpanded:Boolean=f" +
                    "alse,maxHeightCollapsed:androidx.compose.ui.unit.Dp=200.dp)",
                "com.browntowndev.enclave.core.ui.component.UniversalPromptTextField(value:" +
                    "String=,onValueChange:(String)->Unit=,speechState:SpeechState=,idlePlaceho" +
                    "lder:String=,isExpanded:Boolean=,modifier:Modifier=Modifier,focusRequester" +
                    ":FocusRequester?=null,maxLinesCollapsed:Int=3,contentPadding:PaddingValues" +
                    "=PaddingValues(start=16.dp,top=4.dp))",
                "com.browntowndev.enclave.core.ui.component.UniversalVoiceTrailingAction(in" +
                    "putText:String=,speechState:SpeechState=,isGenerating:Boolean=,canStop:Boo" +
                    "lean=,onSend:(String)->Unit=,onStop:()->Unit=,onMicClick:()->Unit=,modifie" +
                    "r:Modifier=Modifier,isGlobalInferenceBlocked:Boolean=false,hasSendableCont" +
                    "ent:Boolean=inputText.isNotBlank(),onCollapse:(()->Unit)?=null,onLiveVoice" +
                    "Click:(()->Unit)?=null,isLiveVoiceEnabled:Boolean=true,isExpanded:Boolean=" +
                    "false,onExpandToggle:(()->Unit)?=null)",
                "com.browntowndev.enclave.core.ui.component.VideoThumbnail(videoUri:String?" +
                    "=,contentDescription:String?=,modifier:Modifier=Modifier,thumbnail:Bitmap?" +
                    "=null,onThumbnailMeasured:((Float)->Unit)?=null)",
                "com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionC" +
                    "ontent(modifier:Modifier=Modifier,slotLabel:String=,localAssets:List<Local" +
                    "ModelAssetUi>=,apiAssets:List<ApiModelAssetUi>=,ttsAssets:List<TtsProvider" +
                    "AssetUi>=,liveVoiceAssets:List<LiveVoiceProviderAssetUi>=,mediaAssets:List" +
                    "<MediaProviderAssetUi>=,onDismiss:()->Unit=,onBack:(()->Unit)?=null,onSele" +
                    "ct:(localId:String?,apiId:String?,ttsId:String?,mediaId:String?,liveVoiceI" +
                    "d:String?,)->Unit=)",
                "com.browntowndev.enclave.core.ui.component.byok.ApiKeyWithReuseSection(reu" +
                    "sableCredentials:List<ReusableApiCredentialUi>=,selectedReusableCredential" +
                    ":ReusableApiCredentialUi?=,canUseStoredCredential:Boolean=,apiKey:String=," +
                    "keyPresent:Boolean=,onApiKeyChange:(String)->Unit=,onSelectReusableCredent" +
                    "ial:(String?)->Unit=,modifier:Modifier=Modifier,apiKeyLabel:String=\"APIKey" +
                    "\")",
                "com.browntowndev.enclave.core.ui.component.byok.MetricSignalStrengthIndica" +
                    "tor(activeBars:Int=,modifier:Modifier=Modifier,totalBars:Int=5,inactiveCol" +
                    "or:Color=EnclaveThemeAccessor.colors.textPrimary.copy(alpha=0.2f))",
                "com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog(onDis" +
                    "missRequest:()->Unit=,modifier:Modifier=Modifier,title:(()->Unit)?=null,te" +
                    "xt:(()->Unit)?=null,icon:(()->Unit)?=null,properties:DialogProperties=Dial" +
                    "ogProperties(),confirmButton:()->Unit=,dismissButton:(()->Unit)?=null)",
                "com.browntowndev.enclave.core.ui.component.dialog.EnclaveConfirmDialog(tit" +
                    "le:String=,onConfirm:()->Unit=,onDismiss:()->Unit=,modifier:Modifier=Modif" +
                    "ier,message:String?=null,confirmLabel:String=\"Delete\",confirmColor:Color=E" +
                    "nclaveThemeAccessor.colors.error)",
                "com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackS" +
                    "lot(prompt:InFeatureOptionalPackPromptUi?=,actions:InFeatureOptionalPackAc" +
                    "tions=,modifier:Modifier=Modifier,topPadding:Dp=0.dp)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveActionRow(title:" +
                    "String=,icon:ImageVector=,onClick:()->Unit=,modifier:Modifier=Modifier,ena" +
                    "bled:Boolean=true)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveAlbumSelectionRo" +
                    "w(name:String=,itemCount:Int=,onClick:()->Unit=,modifier:Modifier=Modifier" +
                    ",coverUri:String?=null,coverMediaType:AlbumMediaTypeUi?=null)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveApiKeyField(labe" +
                    "l:String=,value:String=,onValueChange:(String)->Unit=,keyPresent:Boolean=," +
                    "modifier:Modifier=Modifier,onClearKey:(()->Unit)?=null,hintWhenEmpty:Strin" +
                    "g?=null,enabled:Boolean=true)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome(mod" +
                    "ifier:Modifier=Modifier,color:Color=MaterialTheme.colorScheme.surface,cont" +
                    "ent:RowScope.()->Unit=)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader" +
                    "(title:String=,onBackClick:()->Unit=,modifier:Modifier=Modifier,backEnable" +
                    "d:Boolean=true,trailing:RowScope.()->Unit={})",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveBadge(label:Stri" +
                    "ng=,modifier:Modifier=Modifier,containerColor:Color=MaterialTheme.colorSch" +
                    "eme.surfaceVariant,contentColor:Color=MaterialTheme.colorScheme.onSurfaceV" +
                    "ariant)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveCheckbox(checked" +
                    ":Boolean=,onCheckedChange:((Boolean)->Unit)?=,modifier:Modifier=Modifier,e" +
                    "nabled:Boolean=true,uncheckedColor:Color=EnclaveThemeAccessor.colors.textM" +
                    "uted,checkmarkColor:Color?=EnclaveThemeAccessor.colors.onAccent)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveChevronCard(titl" +
                    "e:String=,onClick:()->Unit=,modifier:Modifier=Modifier,subtitle:String?=nu" +
                    "ll,footer:String?=null,isMultimodal:Boolean=false,isSelected:Boolean=false" +
                    ")",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserRow(title" +
                    ":String=,onClick:()->Unit=,modifier:Modifier=Modifier,subtitle:String?=nul" +
                    "l,leading:()->Unit={},trailing:(()->Unit)?=null,titleTrailing:()->Unit={})",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgress" +
                    "Indicator(modifier:Modifier=Modifier,color:Color=MaterialTheme.colorScheme" +
                    ".primary,trackColor:Color=MaterialTheme.colorScheme.outlineVariant,strokeW" +
                    "idth:Dp=3.dp,progress:(()->Float)?=null)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveDestructiveRow(t" +
                    "itle:String=,subtitle:String=,onClick:()->Unit=,modifier:Modifier=Modifier" +
                    ",enabled:Boolean=true,isAccountDanger:Boolean=false)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider(modifier" +
                    ":Modifier=Modifier,thickness:Dp=1.dp,color:Color=MaterialTheme.colorScheme" +
                    ".outlineVariant)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveDropdownField(la" +
                    "bel:String=,selectedOption:T?=,options:List<T>=,onOptionSelected:(T)->Unit" +
                    "=,modifier:Modifier=Modifier,optionLabel:(T)->String={it.toString()},place" +
                    "holder:String?=null,plainMenu:Boolean=false)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveFilterChip(label" +
                    ":String=,selected:Boolean=,onClick:()->Unit=,modifier:Modifier=Modifier,sh" +
                    "owClearIconWhenSelected:Boolean=false)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton(onCli" +
                    "ck:()->Unit=,icon:ImageVector=,contentDescription:String?=,modifier:Modifi" +
                    "er=Modifier,enabled:Boolean=true,size:Dp=EnclaveNeoTokens.iconButtonSize,b" +
                    "ackgroundColor:Color?=null,iconTint:Color=MaterialTheme.colorScheme.onSurf" +
                    "ace,borderColor:Color=enclaveBorderColor(),withShadow:Boolean=false)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton(onCli" +
                    "ck:()->Unit=,icon:Painter=,contentDescription:String?=,modifier:Modifier=M" +
                    "odifier,enabled:Boolean=true,size:Dp=EnclaveNeoTokens.iconButtonSize,backg" +
                    "roundColor:Color?=null,iconTint:Color=MaterialTheme.colorScheme.onSurface," +
                    "borderColor:Color=enclaveBorderColor(),withShadow:Boolean=false)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveMediaActionButto" +
                    "n(icon:ImageVector=,label:String=,onClick:()->Unit=,modifier:Modifier=Modi" +
                    "fier,enabled:Boolean=true,isDestructive:Boolean=false,showLabel:Boolean=tr" +
                    "ue)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet" +
                    "(onDismissRequest:()->Unit=,modifier:Modifier=Modifier,sheetState:SheetSta" +
                    "te=rememberModalBottomSheetState(skipPartiallyExpanded=true),tonalElevatio" +
                    "n:Dp=Dp.Hairline,dragHandle:(()->Unit)?={EnclaveSheetDragHandle()},content" +
                    ":ColumnScope.()->Unit=)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveNavRow(title:Str" +
                    "ing=,onClick:()->Unit=,modifier:Modifier=Modifier,subtitle:String?=null,ic" +
                    "on:ImageVector?=null,leadingContent:(()->Unit)?=null,trailingContent:(()->" +
                    "Unit)?=null)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextFiel" +
                    "d(value:String=,onValueChange:(String)->Unit=,modifier:Modifier=Modifier,e" +
                    "nabled:Boolean=true,readOnly:Boolean=false,label:(()->Unit)?=null,placehol" +
                    "der:(()->Unit)?=null,supportingText:(()->Unit)?=null,leadingIcon:(()->Unit" +
                    ")?=null,trailingIcon:(()->Unit)?=null,singleLine:Boolean=true,minLines:Int" +
                    "=1,maxLines:Int=if(singleLine)1elseInt.MAX_VALUE,visualTransformation:Visu" +
                    "alTransformation=None,keyboardOptions:KeyboardOptions=KeyboardOptions.Defa" +
                    "ult,colors:TextFieldColors=enclaveOutlinedTextFieldColors())",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel(modifier:M" +
                    "odifier=Modifier,outlined:Boolean=false,content:ColumnScope.()->Unit=)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton(te" +
                    "xt:String=,onClick:()->Unit=,modifier:Modifier=Modifier,enabled:Boolean=tr" +
                    "ue,icon:ImageVector?=null,backgroundColor:Color=MaterialTheme.colorScheme." +
                    "primary,contentColor:Color=MaterialTheme.colorScheme.onPrimary,withShadow:" +
                    "Boolean?=null)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveScaffold(modifie" +
                    "r:Modifier=Modifier,topBar:()->Unit={},bottomBar:()->Unit={},snackbarHostS" +
                    "tate:SnackbarHostState?=null,contentWindowInsets:WindowInsets=ScaffoldDefa" +
                    "ults.contentWindowInsets,content:(PaddingValues)->Unit=)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField(valu" +
                    "e:String=,onValueChange:(String)->Unit=,placeholder:String=,modifier:Modif" +
                    "ier=Modifier,shape:androidx.compose.ui.graphics.Shape=MaterialTheme.shapes" +
                    ".extraSmall)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton(" +
                    "text:String=,onClick:()->Unit=,modifier:Modifier=Modifier,enabled:Boolean=" +
                    "true)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryIconBut" +
                    "ton(onClick:()->Unit=,icon:ImageVector=,contentDescription:String?=,modifi" +
                    "er:Modifier=Modifier,enabled:Boolean=true,size:Dp=EnclaveThemeAccessor.ico" +
                    "nTileSize,backgroundColor:Color=MaterialTheme.colorScheme.surface,iconTint" +
                    ":Color=MaterialTheme.colorScheme.onSurfaceVariant,borderColor:Color=enclav" +
                    "eBorderColor())",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryIconBut" +
                    "ton(onClick:()->Unit=,icon:Painter=,contentDescription:String?=,modifier:M" +
                    "odifier=Modifier,enabled:Boolean=true,size:Dp=EnclaveThemeAccessor.iconTil" +
                    "eSize,backgroundColor:Color=MaterialTheme.colorScheme.surface,iconTint:Col" +
                    "or=MaterialTheme.colorScheme.onSurfaceVariant,borderColor:Color=enclaveBor" +
                    "derColor())",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard(ti" +
                    "tle:String=,onClick:()->Unit=,modifier:Modifier=Modifier,subtitle:String?=" +
                    "null,isSelected:Boolean=false)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader(titl" +
                    "e:String=,onDismiss:()->Unit=,modifier:Modifier=Modifier,subtitle:String?=" +
                    "null,onBackClick:(()->Unit)?=null,trailingContent:(()->Unit)?=null)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveStepper(value:In" +
                    "t=,onValueChange:(Int)->Unit=,modifier:Modifier=Modifier,min:Int=1,max:Int" +
                    "=99)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSurface(modifier" +
                    ":Modifier=Modifier,color:Color=MaterialTheme.colorScheme.surface,shape:Sha" +
                    "pe=EnclaveThemeAccessor.shapes.panel,borderColor:Color?=null,withShadow:Bo" +
                    "olean=false,outlined:Boolean=false,content:BoxScope.()->Unit=)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwipeToDeleteRow" +
                    "(onDelete:()->Unit=,modifier:Modifier=Modifier,gesturesEnabled:Boolean=tru" +
                    "e,deleteContentDescription:String=\"Delete\",content:()->Unit=)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwitch(checked:B" +
                    "oolean=,onCheckedChange:((Boolean)->Unit)?=,modifier:Modifier=Modifier,ena" +
                    "bled:Boolean=true)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold(modi" +
                    "fier:Modifier=Modifier,topBar:()->Unit={},bottomBar:()->Unit={},snackbarHo" +
                    "stState:SnackbarHostState?=null,horizontalPadding:Dp=12.dp,verticalArrange" +
                    "ment:Arrangement.Vertical=Arrangement.Top,horizontalAlignment:Alignment.Ho" +
                    "rizontal=Alignment.Start,overlayTopBar:Boolean=false,overlayBottomBar:Bool" +
                    "ean=false,content:ColumnScope.(GlassChromePadding)->Unit=)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryBreakdo" +
                    "wnRow(primaryLabel:String=,costLabel:String=,secondaryLabel:String=,modifi" +
                    "er:Modifier=Modifier,testTagSuffix:String?=null)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryMetricR" +
                    "ow(label:String=,value:String=,modifier:Modifier=Modifier,testTagSuffix:St" +
                    "ring?=null)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetrySection" +
                    "Title(title:String=,modifier:Modifier=Modifier,testTag:String?=null)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryStatsSh" +
                    "eet(title:String=,onDismiss:()->Unit=,sheetTestTag:String=,modifier:Modifi" +
                    "er=Modifier,subtitle:String?=null,bannerMessage:String?=null,bannerTestTag" +
                    ":String?=null,content:ColumnScope.()->Unit=)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton(onCli" +
                    "ck:()->Unit=,modifier:Modifier=Modifier,enabled:Boolean=true,content:RowSc" +
                    "ope.()->Unit=)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton(text:" +
                    "String=,onClick:()->Unit=,modifier:Modifier=Modifier,enabled:Boolean=true," +
                    "color:Color=MaterialTheme.colorScheme.primary)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveToggleRow(title:" +
                    "String=,checked:Boolean=,onCheckedChange:(Boolean)->Unit=,modifier:Modifie" +
                    "r=Modifier,subtitle:String?=null,icon:ImageVector?=null,enabled:Boolean=tr" +
                    "ue,switchTestTag:String?=null)",
                "com.browntowndev.enclave.core.ui.component.enclave.GoogleSignInButton(onCl" +
                    "ick:()->Unit=,modifier:Modifier=Modifier,enabled:Boolean=true,text:String=" +
                    "\"SigninwithGoogle\")",
                "com.browntowndev.enclave.core.ui.component.markdown.SimpleMarkdownText(tex" +
                    "t:String=,modifier:Modifier=Modifier,bodyStyle:TextStyle=LlmBodyTextStyle)",
                "com.browntowndev.enclave.core.ui.component.markdown.StreamableMarkdownText" +
                    "(modifier:Modifier=Modifier,markdown:String=,isStreaming:Boolean=false,ena" +
                    "bleScroll:Boolean=true,onLinkClick:((String)->Unit)?=null,isPreview:Boolea" +
                    "n=false,bodyStyle:TextStyle?=null,themeFactory:MarkdownThemeFactory?=null)",
                "com.browntowndev.enclave.core.ui.component.sheet.JumpFreeModalBottomSheet(" +
                    "onDismissRequest:()->Unit=,modifier:Modifier=Modifier,sheetState:SheetStat" +
                    "e=rememberModalBottomSheetState(),shape:Shape=BottomSheetDefaults.Expanded" +
                    "Shape,containerColor:Color=BottomSheetDefaults.ContainerColor,contentColor" +
                    ":Color=contentColorFor(containerColor),tonalElevation:Dp=BottomSheetDefaul" +
                    "ts.Elevation,scrimColor:Color=BottomSheetDefaults.ScrimColor,dragHandle:((" +
                    ")->Unit)?={BottomSheetDefaults.DragHandle()},content:ColumnScope.()->Unit=" +
                    ")",
                "com.browntowndev.enclave.core.ui.component.sheet.MoveToAlbumBottomSheet(al" +
                    "bums:List<AlbumSelectionItem>=,onDismiss:()->Unit=,onMoveToAlbum:(String)-" +
                    ">Unit=,onAddAlbum:(String)->Unit=,modifier:Modifier=Modifier,title:String=" +
                    "\"SavetoAlbum\")",
                "com.browntowndev.enclave.core.ui.component.vault.VaultUnlockContent(authSt" +
                    "ate:VaultAuthUiState=,errorMessage:String?=,isUnlocking:Boolean=false,isVa" +
                    "ultLocked:Boolean=true,isBiometricEnrollmentPending:Boolean=false,showGoog" +
                    "leSignInOnUnauth:Boolean=true,showBiometricToggle:Boolean=true,initialBiom" +
                    "etricEnabled:Boolean=false,onLoginClick:()->Unit=,onSubmitVaultPassword:(p" +
                    "assword:String,enableBiometric:Boolean)->Unit=,onBiometricUnlockClick:(()-" +
                    ">Unit)?=null,modifier:Modifier=Modifier,unlockSyncProgress:Float?=null,unl" +
                    "ockSyncStatus:String?=null)",
            )
    }
}
