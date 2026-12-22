package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.container.KoScope
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Four-way `@Preview` matrix invariant for Enclave design-system
 * composables in `:core:presentation:ui` (ENC-784 slice 2).
 *
 * The sanctioned matrix shape, as already used by the components that
 * adopted it (ENC-779 canonical primitives, ENC-793 extractions), is
 * four private preview functions in the component's own file named
 * `<Component>TonalLightPreview`, `<Component>TonalDarkPreview`,
 * `<Component>NeoLightPreview`, and `<Component>NeoDarkPreview`. Each
 * one wraps the component in
 * `EnclaveTheme(darkTheme = false|true, themeFamily =
 * EnclaveThemeId.Tonal|EnclaveThemeId.NeoBrutalist)` matching its name,
 * and renders the component directly or through a same-file private
 * helper (e.g. `EnclaveSwitchStates` under the `EnclaveSwitch`
 * previews). There is no `@Multipreview` / `uiMode` representation in
 * this module.
 *
 * Census at adoption time (55 distinct public `Enclave*` `@Composable`
 * declarations, 58 including overloads): exactly 8 carry the full
 * matrix (`EnclaveSkeletonBox`, `EnclaveConfirmDialog`,
 * `EnclaveDivider`, `EnclaveDropdownField`, `EnclaveSurface`,
 * `EnclaveSwipeToDeleteRow`, `EnclaveSwitch`, `EnclaveTextButton`);
 * 18 carry only a generic `<Component>Preview` under a bare
 * `EnclaveTheme {}` (Neo family, system dark: `EnclaveTheme` defaults
 * in `Theme.kt`); 29 carry no preview at all. Because the gap is
 * widespread (47 of 55), this slice does not encode the ticket's
 * "every public `Enclave*` composable" rule over the whole module and
 * does not grandfather 47 named exemptions. It encodes the invariant
 * over the matrix-adopting subset, defined structurally by shape —
 * a public component counts as adopting once its file declares at
 * least one matrix-named preview for it — so an adopting component
 * can never silently drop to a partial or mismatched matrix. The
 * non-adopting remainder (including special shapes such as
 * `EnclaveTheme` itself, scaffolds, and same-file sub-components) is
 * the open Sean decision reported in the PR body: migrate-all,
 * grandfather-with-ratchet, or a narrower subset definition.
 *
 * Scope limits, stated plainly: previews are matched only in the
 * component's own file; overloads of one component name share a
 * single matrix (grouped by file + name); a component with no
 * matrix-named preview is out of scope for this test today.
 */
class PreviewMatrixKonsistTest {
    private val uiScope: KoScope by lazy {
        ArchitectureTestSupport.loadScope("core/presentation/ui/src/main/kotlin")
    }
    private val publicEnclaveComposables: Set<ComponentKey> by lazy { collectPublicComposables() }
    private val matrixPreviewsByComponent: Map<ComponentKey, List<MatrixPreview>> by lazy {
        collectMatrixPreviews()
    }

    // All overload bodies per name: collapsing by name would silently
    // keep only the last overload and judge callers against its body.
    private val functionsByFile: Map<String, Map<String, List<String>>> by lazy {
        uiScope.files.associate { file ->
            ArchitectureTestSupport.relativePath(file) to
                file.functions().groupBy(
                    { fn -> fn.name },
                    { fn -> ArchitectureTestSupport.stripCommentsAndStrings(fn.text) },
                )
        }
    }

    private data class ComponentKey(
        val relativePath: String,
        val functionName: String,
    )

    private enum class PreviewFamily(
        val nameSuffix: String,
        val themeIdName: String,
    ) {
        TONAL("Tonal", "Tonal"),
        NEO("Neo", "NeoBrutalist"),
    }

    private data class PreviewCombo(
        val family: PreviewFamily,
        val dark: Boolean,
    ) {
        override fun toString(): String = "${family.nameSuffix}${if (dark) "Dark" else "Light"}"
    }

    private data class MatrixPreview(
        val functionName: String,
        val combo: PreviewCombo,
    )

    @Test
    fun `ui AST scope loads presentation ui sources`() {
        assertTrue(uiScope.files.isNotEmpty(), "Expected UI Kotlin files to be loaded")
        assertTrue(
            publicEnclaveComposables.size >= 40,
            "Expected the public Enclave composable census to load, found ${publicEnclaveComposables.size}",
        )
        assertTrue(
            publicEnclaveComposables.any { it.functionName == "EnclaveSurface" } &&
                publicEnclaveComposables.any { it.functionName == "EnclaveDivider" },
            "Expected EnclaveSurface/EnclaveDivider in the public composable census",
        )
        assertTrue(
            matrixPreviewsByComponent.size >= 8,
            "Expected the matrix-adopting subset to load, found ${matrixPreviewsByComponent.size}",
        )
    }

    @Test
    fun `matrix adopting composables keep the full four way matrix`() {
        val violations = mutableListOf<String>()
        matrixPreviewsByComponent.forEach { (component, previews) ->
            val present = previews.map { it.combo }.toSet()
            val missing = ALL_COMBOS.filter { it !in present }
            if (missing.isNotEmpty()) {
                violations +=
                    "${component.relativePath}:${component.functionName} declares a partial " +
                        "preview matrix, missing $missing"
            }
            val functionsInFile = functionsByFile[component.relativePath].orEmpty()
            previews.forEach { preview ->
                if (
                    !rendersComponentInsideMatchingTheme(
                        functionsInFile,
                        preview.functionName,
                        component.functionName,
                        preview.combo,
                    )
                ) {
                    violations +=
                        "${component.relativePath}:${preview.functionName} does not wrap the " +
                            "component in EnclaveTheme matching ${preview.combo} " +
                            "(darkTheme/family arguments must mirror the preview name)"
                }
            }
        }
        assertTrue(
            violations.isEmpty(),
            "Matrix-adopting Enclave composables must keep all four previews " +
                "(Tonal+Neo x Light+Dark) with matching EnclaveTheme arguments:\n" +
                violations.joinToString("\n"),
        )
    }

    @Test
    fun `matrix previews render their component directly or through a same file helper`() {
        val violations = mutableListOf<String>()
        matrixPreviewsByComponent.forEach { (component, previews) ->
            val functionsInFile = functionsByFile[component.relativePath].orEmpty()
            previews.forEach { preview ->
                if (!rendersComponent(functionsInFile, preview.functionName, component.functionName)) {
                    violations +=
                        "${component.relativePath}:${preview.functionName} never renders " +
                            "${component.functionName} (directly or via a same-file helper)"
                }
            }
        }
        assertTrue(
            violations.isEmpty(),
            "Every matrix preview must render its component:\n" + violations.joinToString("\n"),
        )
    }

    @Test
    fun `matrix preview names parse only the four way suffixes`() {
        assertEquals(
            "EnclaveSurface" to PreviewCombo(PreviewFamily.NEO, dark = true),
            parseMatrixPreviewName("EnclaveSurfaceNeoDarkPreview"),
        )
        assertEquals(
            PreviewCombo(PreviewFamily.TONAL, dark = false),
            parseMatrixPreviewName("EnclaveDividerTonalLightPreview")?.second,
        )
        assertEquals(null, parseMatrixPreviewName("EnclavePrimaryButtonPreview"))
        assertEquals(null, parseMatrixPreviewName("EnclaveCheckboxDefaultCheckmarkPreview"))
        assertEquals(null, parseMatrixPreviewName("EnclaveSwitchStates"))
    }

    @Test
    fun `theme call must mirror the preview combo`() {
        fun functionsOf(
            previewName: String,
            previewBody: String,
            vararg helpers: Pair<String, String>,
        ): Map<String, List<String>> =
            mapOf(previewName to listOf(previewBody)) +
                helpers.map { (name, body) -> name to listOf(body) }

        // Component rendered inside a matching EnclaveTheme.
        val tonalLight =
            functionsOf(
                "EnclaveSurfaceTonalLightPreview",
                "fun EnclaveSurfaceTonalLightPreview() { " +
                    "EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { EnclaveSurface { } } }",
            )
        assertTrue(
            rendersComponentInsideMatchingTheme(
                tonalLight, "EnclaveSurfaceTonalLightPreview", "EnclaveSurface",
                PreviewCombo(PreviewFamily.TONAL, dark = false),
            ),
        )
        assertFalse(
            rendersComponentInsideMatchingTheme(
                tonalLight, "EnclaveSurfaceTonalLightPreview", "EnclaveSurface",
                PreviewCombo(PreviewFamily.TONAL, dark = true),
            ),
        )
        assertFalse(
            rendersComponentInsideMatchingTheme(
                tonalLight, "EnclaveSurfaceTonalLightPreview", "EnclaveSurface",
                PreviewCombo(PreviewFamily.NEO, dark = false),
            ),
        )

        // Empty sibling EnclaveTheme next to a bare render must not pass:
        // the component call lies outside the matching theme's content.
        val emptySibling =
            functionsOf(
                "EnclaveSurfaceTonalLightPreview",
                "fun EnclaveSurfaceTonalLightPreview() { " +
                    "EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { } " +
                    "EnclaveSurface { } }",
            )
        assertFalse(
            rendersComponentInsideMatchingTheme(
                emptySibling, "EnclaveSurfaceTonalLightPreview", "EnclaveSurface",
                PreviewCombo(PreviewFamily.TONAL, dark = false),
            ),
        )

        // Render under a nested mismatched EnclaveTheme must not pass via
        // the matching outer one.
        val nestedMismatch =
            functionsOf(
                "EnclaveSurfaceTonalLightPreview",
                "fun EnclaveSurfaceTonalLightPreview() { " +
                    "EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { " +
                    "EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { EnclaveSurface { } } } }",
            )
        assertFalse(
            rendersComponentInsideMatchingTheme(
                nestedMismatch, "EnclaveSurfaceTonalLightPreview", "EnclaveSurface",
                PreviewCombo(PreviewFamily.TONAL, dark = false),
            ),
        )

        // Helper call inside the matching theme counts; helper call
        // outside it does not, even if the theme matches and is empty.
        val helperInside =
            functionsOf(
                "EnclaveSwitchTonalLightPreview",
                "fun EnclaveSwitchTonalLightPreview() { " +
                    "EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { EnclaveSwitchStates() } }",
                "EnclaveSwitchStates" to "fun EnclaveSwitchStates() { EnclaveSwitch(checked = true) }",
            )
        assertTrue(
            rendersComponentInsideMatchingTheme(
                helperInside, "EnclaveSwitchTonalLightPreview", "EnclaveSwitch",
                PreviewCombo(PreviewFamily.TONAL, dark = false),
            ),
        )
        val helperOutside =
            functionsOf(
                "EnclaveSwitchTonalLightPreview",
                "fun EnclaveSwitchTonalLightPreview() { " +
                    "EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { } EnclaveSwitchStates() }",
                "EnclaveSwitchStates" to "fun EnclaveSwitchStates() { EnclaveSwitch(checked = true) }",
            )
        assertFalse(
            rendersComponentInsideMatchingTheme(
                helperOutside, "EnclaveSwitchTonalLightPreview", "EnclaveSwitch",
                PreviewCombo(PreviewFamily.TONAL, dark = false),
            ),
        )

        // Bare EnclaveTheme {} and a theme with no family do not match.
        val bareTheme =
            functionsOf(
                "EnclaveSurfaceNeoLightPreview",
                "fun EnclaveSurfaceNeoLightPreview() { EnclaveTheme { EnclaveSurface { } } }",
            )
        assertFalse(
            rendersComponentInsideMatchingTheme(
                bareTheme, "EnclaveSurfaceNeoLightPreview", "EnclaveSurface",
                PreviewCombo(PreviewFamily.NEO, dark = false),
            ),
        )
        val noFamily =
            functionsOf(
                "EnclaveSurfaceNeoDarkPreview",
                "fun EnclaveSurfaceNeoDarkPreview() { " +
                    "EnclaveTheme(darkTheme = true) { EnclaveSurface { } } }",
            )
        assertFalse(
            rendersComponentInsideMatchingTheme(
                noFamily, "EnclaveSurfaceNeoDarkPreview", "EnclaveSurface",
                PreviewCombo(PreviewFamily.NEO, dark = true),
            ),
        )

        // Positional darkTheme and a nested-parenthesis argument before
        // themeFamily still match (balanced-paren argument parsing).
        val positionalNested =
            functionsOf(
                "EnclaveSurfaceTonalLightPreview",
                "fun EnclaveSurfaceTonalLightPreview() { " +
                    "EnclaveTheme(false, dynamicColor = isSystemInDarkTheme(), " +
                    "themeFamily = EnclaveThemeId.Tonal) { EnclaveSurface { } } }",
            )
        assertTrue(
            rendersComponentInsideMatchingTheme(
                positionalNested, "EnclaveSurfaceTonalLightPreview", "EnclaveSurface",
                PreviewCombo(PreviewFamily.TONAL, dark = false),
            ),
        )
        val positionalBoth =
            functionsOf(
                "EnclaveSurfaceNeoDarkPreview",
                "fun EnclaveSurfaceNeoDarkPreview() { " +
                    "EnclaveTheme(true, false, EnclaveThemeId.NeoBrutalist) { EnclaveSurface { } } }",
            )
        assertTrue(
            rendersComponentInsideMatchingTheme(
                positionalBoth, "EnclaveSurfaceNeoDarkPreview", "EnclaveSurface",
                PreviewCombo(PreviewFamily.NEO, dark = true),
            ),
        )
    }

    @Test
    fun `render check follows same file helpers but not unrelated calls`() {
        val functions =
            mapOf(
                "EnclaveSwitchTonalLightPreview" to
                    listOf("fun EnclaveSwitchTonalLightPreview() { EnclaveSwitchStates() }"),
                "EnclaveSwitchStates" to
                    listOf("fun EnclaveSwitchStates() { EnclaveSwitch(checked = true) }"),
                "EnclavePrimaryButtonPreview" to
                    listOf("fun EnclavePrimaryButtonPreview() { EnclaveTheme { Text(\"x\") } }"),
            )
        assertTrue(rendersComponent(functions, "EnclaveSwitchTonalLightPreview", "EnclaveSwitch"))
        assertFalse(rendersComponent(functions, "EnclavePrimaryButtonPreview", "EnclavePrimaryButton"))
        // Trailing-lambda invocation (`EnclaveSurface { }`) is a call too.
        val trailingLambda =
            mapOf(
                "EnclaveSurfaceTonalLightPreview" to
                    listOf(
                        "fun EnclaveSurfaceTonalLightPreview() { " +
                            "EnclaveTheme(darkTheme = false) { EnclaveSurface { } } }",
                    ),
            )
        assertTrue(rendersComponent(trailingLambda, "EnclaveSurfaceTonalLightPreview", "EnclaveSurface"))
        // Overloaded helpers: every body is considered, so a render found
        // via a non-last overload still counts (associate-by-name would
        // have kept only the last body and missed it).
        val overloadedHelper =
            mapOf(
                "EnclaveSwitchTonalLightPreview" to
                    listOf("fun EnclaveSwitchTonalLightPreview() { EnclaveSwitchStates() }"),
                "EnclaveSwitchStates" to
                    listOf(
                        "fun EnclaveSwitchStates() { EnclaveSwitch(checked = true) }",
                        "fun EnclaveSwitchStates(enabled: Boolean) { Text(\"x\") }",
                    ),
            )
        assertTrue(rendersComponent(overloadedHelper, "EnclaveSwitchTonalLightPreview", "EnclaveSwitch"))
        // And no overload rendering the component means no render.
        val overloadedHelperNoRender =
            mapOf(
                "EnclaveSwitchTonalLightPreview" to
                    listOf("fun EnclaveSwitchTonalLightPreview() { EnclaveSwitchStates() }"),
                "EnclaveSwitchStates" to
                    listOf(
                        "fun EnclaveSwitchStates() { Text(\"x\") }",
                        "fun EnclaveSwitchStates(enabled: Boolean) { Text(\"y\") }",
                    ),
            )
        assertFalse(rendersComponent(overloadedHelperNoRender, "EnclaveSwitchTonalLightPreview", "EnclaveSwitch"))
    }

    private fun collectPublicComposables(): Set<ComponentKey> =
        uiScope
            .functions()
            .filter { fn -> fn.isTopLevel && fn.hasPublicOrDefaultModifier }
            .filter { fn -> fn.name.startsWith("Enclave") }
            .filter { fn -> fn.annotations.any { it.name == "Composable" } }
            .filter { fn -> fn.annotations.none { it.name == "Preview" } }
            .map { fn ->
                ComponentKey(
                    relativePath = ArchitectureTestSupport.relativePath(fn.containingFile),
                    functionName = fn.name,
                )
            }
            .toSet()

    private fun collectMatrixPreviews(): Map<ComponentKey, List<MatrixPreview>> {
        val byComponent = mutableMapOf<ComponentKey, MutableList<MatrixPreview>>()
        uiScope
            .functions()
            .filter { fn -> fn.isTopLevel }
            .filter { fn -> fn.annotations.any { it.name == "Preview" } }
            .forEach { fn ->
                val (componentName, combo) = parseMatrixPreviewName(fn.name) ?: return@forEach
                val key =
                    ComponentKey(
                        relativePath = ArchitectureTestSupport.relativePath(fn.containingFile),
                        functionName = componentName,
                    )
                // Only previews for a public component declared in the
                // same file can adopt it into the matrix subset.
                if (key !in publicEnclaveComposables) return@forEach
                byComponent.getOrPut(key) { mutableListOf() } +=
                    MatrixPreview(
                        functionName = fn.name,
                        combo = combo,
                    )
            }
        return byComponent
    }

    private fun rendersComponent(
        functionTextsByName: Map<String, List<String>>,
        startFunctionName: String,
        componentName: String,
    ): Boolean {
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<String>()
        queue.addLast(startFunctionName)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!visited.add(current)) continue
            // Every overload body of a followed name is scanned.
            val bodies = functionTextsByName[current] ?: continue
            val calls =
                bodies.flatMap { body -> CALL_REGEX.findAll(body).map { it.groupValues[1] } }.toSet()
            if (componentName in calls) return true
            calls.filter { it in functionTextsByName }.forEach { queue.addLast(it) }
        }
        return false
    }

    private data class EnclaveThemeSite(
        val darkTheme: Boolean?,
        val themeFamilyName: String?,
        val contentStart: Int,
        val contentEnd: Int,
    ) {
        fun matches(combo: PreviewCombo): Boolean =
            darkTheme == combo.dark && themeFamilyName == combo.family.themeIdName
    }

    /**
     * True only when a render of [componentName] (directly, or via a
     * same-file helper call) lies inside the content braces of an
     * `EnclaveTheme` whose arguments match [combo] — and that theme is
     * the innermost `EnclaveTheme` enclosing the render call, so a
     * render under a nested mismatched theme does not pass via an
     * outer matching one. An empty matching sibling theme next to a
     * bare render therefore fails.
     */
    private fun rendersComponentInsideMatchingTheme(
        functionTextsByName: Map<String, List<String>>,
        previewFunctionName: String,
        componentName: String,
        combo: PreviewCombo,
    ): Boolean {
        val bodies = functionTextsByName[previewFunctionName].orEmpty()
        for (body in bodies) {
            val sites = findEnclaveThemeSites(body)
            if (sites.isEmpty()) continue
            for (call in CALL_REGEX.findAll(body)) {
                val callName = call.groupValues[1]
                val position = call.range.first
                // Skip the function's own declaration header.
                if (body.substring(0, position).trimEnd().endsWith("fun")) continue
                val renders =
                    callName == componentName ||
                        (
                            callName in functionTextsByName &&
                                rendersComponent(functionTextsByName, callName, componentName)
                        )
                if (!renders) continue
                val innermost =
                    sites
                        .filter { site -> site.contentStart >= 0 && position in site.contentStart..site.contentEnd }
                        .minByOrNull { site -> site.contentEnd - site.contentStart }
                        ?: continue
                if (innermost.matches(combo)) return true
            }
        }
        return false
    }

    private fun findEnclaveThemeSites(text: String): List<EnclaveThemeSite> {
        val sites = mutableListOf<EnclaveThemeSite>()
        for (match in ENCLAVE_THEME_REGEX.findAll(text)) {
            var index = match.range.last + 1
            while (index < text.length && text[index].isWhitespace()) index++
            var arguments = ""
            var argumentsStart = -1
            var afterArguments = index
            if (index < text.length && text[index] == '(') {
                val close = findMatching(text, index, '(', ')') ?: continue
                arguments = text.substring(index + 1, close)
                argumentsStart = index + 1
                afterArguments = close + 1
            }
            var contentStart = -1
            var contentEnd = -1
            var trailing = afterArguments
            while (trailing < text.length && text[trailing].isWhitespace()) trailing++
            if (trailing < text.length && text[trailing] == '{') {
                val close = findMatching(text, trailing, '{', '}')
                if (close != null) {
                    contentStart = trailing
                    contentEnd = close
                }
            } else if (argumentsStart >= 0) {
                // Named form: EnclaveTheme(..., content = { ... })
                val contentMatch = CONTENT_LAMBDA_REGEX.find(arguments)
                if (contentMatch != null) {
                    val brace = argumentsStart + contentMatch.range.last
                    val close = findMatching(text, brace, '{', '}')
                    if (close != null) {
                        contentStart = brace
                        contentEnd = close
                    }
                }
            }
            val (darkTheme, themeFamily) = parseThemeArguments(arguments)
            sites += EnclaveThemeSite(darkTheme, themeFamily, contentStart, contentEnd)
        }
        return sites
    }

    private fun findMatching(
        text: String,
        openIndex: Int,
        open: Char,
        close: Char,
    ): Int? {
        var depth = 0
        for (index in openIndex until text.length) {
            val char = text[index]
            if (char == open) {
                depth++
            } else if (char == close) {
                depth--
                if (depth == 0) return index
            }
        }
        return null
    }

    private fun splitTopLevelArguments(arguments: String): List<String> {
        val parts = mutableListOf<String>()
        var depth = 0
        var start = 0
        for (index in arguments.indices) {
            when (arguments[index]) {
                '(', '{', '[' -> depth++
                ')', '}', ']' -> depth--
                ',' -> if (depth == 0) {
                    parts += arguments.substring(start, index)
                    start = index + 1
                }
            }
        }
        parts += arguments.substring(start)
        return parts
    }

    /**
     * Parses the balanced-paren argument list of an `EnclaveTheme` call.
     * `darkTheme` comes from the named form or the first positional
     * boolean literal (its first parameter, per `Theme.kt`);
     * `themeFamily` from the named form or the third positional
     * argument. Nested parentheses (e.g. `dynamicColor =
     * isSystemInDarkTheme()`) are handled by [splitTopLevelArguments].
     */
    private fun parseThemeArguments(arguments: String): Pair<Boolean?, String?> {
        var darkTheme: Boolean? = null
        var themeFamily: String? = null
        var positionalIndex = 0
        for (rawArgument in splitTopLevelArguments(arguments)) {
            val argument = rawArgument.trim()
            if (argument.isEmpty()) continue
            val named = NAMED_ARGUMENT_REGEX.matchEntire(argument)
            if (named != null) {
                val (name, value) = named.destructured
                when (name) {
                    "darkTheme" -> darkTheme = value.trim().toBooleanStrictOrNull() ?: darkTheme
                    "themeFamily" ->
                        themeFamily = THEME_FAMILY_VALUE_REGEX.find(value)?.groupValues?.get(1) ?: themeFamily
                }
            } else {
                when (positionalIndex) {
                    0 -> darkTheme = argument.toBooleanStrictOrNull() ?: darkTheme
                    2 ->
                        themeFamily =
                            THEME_FAMILY_VALUE_REGEX.find(argument)?.groupValues?.get(1) ?: themeFamily
                }
                positionalIndex++
            }
        }
        return darkTheme to themeFamily
    }

    private fun parseMatrixPreviewName(previewName: String): Pair<String, PreviewCombo>? {
        val match = MATRIX_PREVIEW_NAME_REGEX.matchEntire(previewName) ?: return null
        val (componentName, familySuffix, modeSuffix) = match.destructured
        val family = PreviewFamily.entries.first { it.nameSuffix == familySuffix }
        return componentName to PreviewCombo(family, dark = modeSuffix == "Dark")
    }

    private companion object {
        val ALL_COMBOS: List<PreviewCombo> =
            PreviewFamily.entries.flatMap { family ->
                listOf(PreviewCombo(family, dark = false), PreviewCombo(family, dark = true))
            }

        val MATRIX_PREVIEW_NAME_REGEX = Regex("^(.+?)(Tonal|Neo)(Light|Dark)Preview$")
        val ENCLAVE_THEME_REGEX = Regex("""\bEnclaveTheme\b""")
        val NAMED_ARGUMENT_REGEX = Regex("""([A-Za-z_]\w*)\s*=\s*(.+)""", RegexOption.DOT_MATCHES_ALL)
        val CONTENT_LAMBDA_REGEX = Regex("""\bcontent\s*=\s*\{""")
        val THEME_FAMILY_VALUE_REGEX = Regex("""(?:[\w]+\.)*(Tonal|NeoBrutalist)\b""")
        // A call is `Name(` or a trailing lambda `Name { ... }`
        // (e.g. `EnclaveSurface { }` in its own previews).
        val CALL_REGEX = Regex("""\b([A-Za-z_]\w*)\s*(?:\(|\{)""")
    }
}
