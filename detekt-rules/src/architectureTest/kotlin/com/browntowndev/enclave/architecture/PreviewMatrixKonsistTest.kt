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
        val sanitizedText: String,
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
            previews.forEach { preview ->
                if (!themeCallMatches(preview.sanitizedText, preview.combo)) {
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
        val functionsByFile: Map<String, Map<String, String>> =
            uiScope.files.associate { file ->
                ArchitectureTestSupport.relativePath(file) to
                    file.functions().associate { fn ->
                        fn.name to ArchitectureTestSupport.stripCommentsAndStrings(fn.text)
                    }
            }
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
            ComponentKey("ignored", "EnclaveSurface") to PreviewCombo(PreviewFamily.NEO, dark = true),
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
        val tonalLight =
            "EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { EnclaveSurface { } }"
        assertTrue(themeCallMatches(tonalLight, PreviewCombo(PreviewFamily.TONAL, dark = false)))
        assertFalse(themeCallMatches(tonalLight, PreviewCombo(PreviewFamily.TONAL, dark = true)))
        assertFalse(themeCallMatches(tonalLight, PreviewCombo(PreviewFamily.NEO, dark = false)))
        assertFalse(themeCallMatches("EnclaveTheme { EnclaveSurface { } }", PreviewCombo(PreviewFamily.NEO, dark = false)))
        assertFalse(themeCallMatches("EnclaveTheme(darkTheme = true) { }", PreviewCombo(PreviewFamily.NEO, dark = true)))
    }

    @Test
    fun `render check follows same file helpers but not unrelated calls`() {
        val functions =
            mapOf(
                "EnclaveSwitchTonalLightPreview" to "fun EnclaveSwitchTonalLightPreview() { EnclaveSwitchStates() }",
                "EnclaveSwitchStates" to "fun EnclaveSwitchStates() { EnclaveSwitch(checked = true) }",
                "EnclavePrimaryButtonPreview" to "fun EnclavePrimaryButtonPreview() { EnclaveTheme { Text(\"x\") } }",
            )
        assertTrue(rendersComponent(functions, "EnclaveSwitchTonalLightPreview", "EnclaveSwitch"))
        assertFalse(rendersComponent(functions, "EnclavePrimaryButtonPreview", "EnclavePrimaryButton"))
        // Trailing-lambda invocation (`EnclaveSurface { }`) is a call too.
        val trailingLambda =
            mapOf(
                "EnclaveSurfaceTonalLightPreview" to
                    "fun EnclaveSurfaceTonalLightPreview() { EnclaveTheme(darkTheme = false) { EnclaveSurface { } } }",
            )
        assertTrue(rendersComponent(trailingLambda, "EnclaveSurfaceTonalLightPreview", "EnclaveSurface"))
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
                        sanitizedText = ArchitectureTestSupport.stripCommentsAndStrings(fn.text),
                    )
            }
        return byComponent
    }

    private fun rendersComponent(
        functionTextsByName: Map<String, String>,
        startFunctionName: String,
        componentName: String,
    ): Boolean {
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<String>()
        queue.addLast(startFunctionName)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!visited.add(current)) continue
            val text = functionTextsByName[current] ?: continue
            val calls = CALL_REGEX.findAll(text).map { it.groupValues[1] }.toSet()
            if (componentName in calls) return true
            calls.filter { it in functionTextsByName }.forEach { queue.addLast(it) }
        }
        return false
    }

    private fun themeCallMatches(
        sanitizedText: String,
        combo: PreviewCombo,
    ): Boolean {
        val arguments = THEME_CALL_REGEX.find(sanitizedText)?.groupValues?.get(1) ?: return false
        val dark =
            DARK_THEME_REGEX.find(arguments)?.groupValues?.get(1)?.toBooleanOrNull() ?: return false
        val family =
            THEME_FAMILY_REGEX.find(arguments)?.groupValues?.get(1) ?: return false
        return dark == combo.dark && family == combo.family.themeIdName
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
        val THEME_CALL_REGEX = Regex("""\bEnclaveTheme\s*\(([^()]*)\)""")
        val DARK_THEME_REGEX = Regex("""\bdarkTheme\s*=\s*(true|false)""")
        val THEME_FAMILY_REGEX = Regex("""\bthemeFamily\s*=\s*(?:[\w]+\.)*(Tonal|NeoBrutalist)\b""")
        // A call is `Name(` or a trailing lambda `Name { ... }`
        // (e.g. `EnclaveSurface { }` in its own previews).
        val CALL_REGEX = Regex("""\b([A-Za-z_]\w*)\s*(?:\(|\{)""")
    }
}
