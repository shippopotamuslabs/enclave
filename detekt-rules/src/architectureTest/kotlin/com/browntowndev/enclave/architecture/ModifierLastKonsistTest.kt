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
 *   modifier), annotated `@Composable` (simple-name match, the same
 *   convention as `PresentationArchitectureKonsistTest` /
 *   `PreviewMatrixKonsistTest`), and not `@Preview` previews.
 * - "Layout-emitting" is operationalized structurally as
 *   *modifier-bearing*: a function is in scope when it declares a
 *   parameter whose type resolves to `androidx.compose.ui.Modifier`
 *   (explicit/FQ/wildcard import resolution via
 *   [ArchitectureTestSupport.resolveTypeToken]; a same-package type
 *   literally named `Modifier` declared in scope is not Compose's).
 *   Body analysis to prove a composable emits layout is not
 *   attempted: any public composable exposing a `Modifier` parameter
 *   counts, whether it applies it to its own root layout or merely
 *   forwards it, because callers cannot tell the difference.
 * - A modifier-bearing function complies when every `Modifier`
 *   parameter is named `modifier`, defaults to exactly `Modifier`,
 *   and sits as the last parameter once trailing lambda parameters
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
 *   fully-qualified signature (package, receiver, name, normalized
 *   parameter type texts in declaration order).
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
 * Ratchet (ENC-785 slice-1 / Room-isolation pattern): the 62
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
 * is a pure ordering violation). The slice-1 census reported 116
 * gaps module-wide; under this contract the count is 114
 * (62 misplaced + 52 with no modifier parameter), the difference
 * being base drift and counting of the no-modifier remainder,
 * which this slice explicitly leaves out of scope.
 */
class ModifierLastKonsistTest {
    private val uiScope: KoScope by lazy {
        ArchitectureTestSupport.loadScope(UI_KOTLIN_DIR)
    }
    private val allDecls by lazy { ArchitectureTestSupport.allDeclarations(uiScope) }
    private val declaredFqNames: Set<String> by lazy {
        ArchitectureTestSupport.declaredFqNames(uiScope, allDecls)
    }

    private fun inScopeFunctions(): List<KoFunctionDeclaration> =
        uiScope
            .functions()
            .filter { fn -> fn.isTopLevel && fn.hasPublicOrDefaultModifier }
            .filter { fn -> fn.annotations.any { it.name == "Composable" } }
            .filter { fn -> fn.annotations.none { it.name == "Preview" } }

    private fun isComposeModifierType(
        normalizedType: String,
        packageName: String,
        imports: ArchitectureTestSupport.FileImports,
    ): Boolean {
        val resolved =
            ArchitectureTestSupport.resolveTypeToken(normalizedType, packageName, imports, declaredFqNames)
        if (resolved == MODIFIER_FQ) return true
        // `Modifier` with no import and no same-package declaration
        // falls back to a same-package spelling in resolveTypeToken;
        // only a declared same-package `Modifier` is a different type.
        return normalizedType == "Modifier" && "$packageName.Modifier" !in declaredFqNames
    }

    private fun KoFunctionDeclaration.isModifierBearing(): Boolean {
        val packageName = containingFile.packagee?.name.orEmpty()
        val imports = ArchitectureTestSupport.cachedFileImports(containingFile)
        return parameters.any { param ->
            isComposeModifierType(normalizeTypeText(param.type.text), packageName, imports)
        }
    }

    private fun KoFunctionDeclaration.signatureKey(): String {
        val packageName = containingFile.packagee?.name.orEmpty()
        val receiverText = receiverType?.text?.let { normalizeTypeText(it) }
        return signatureKey(
            packageName = packageName,
            receiverText = receiverText,
            functionName = name,
            normalizedParamTypes = parameters.map { normalizeTypeText(it.type.text) },
        )
    }

    private fun KoFunctionDeclaration.modifierViolations(): List<String> {
        val packageName = containingFile.packagee?.name.orEmpty()
        val imports = ArchitectureTestSupport.cachedFileImports(containingFile)
        return modifierViolations(
            params =
                parameters.map { param ->
                    ParamInfo(
                        name = param.name,
                        normalizedType = normalizeTypeText(param.type.text),
                        defaultText = param.defaultValue?.replace(Regex("\\s+"), ""),
                    )
                },
            isModifierType = { type -> isComposeModifierType(type, packageName, imports) },
        )
    }

    @Test
    fun `ui scope loads public composables and modifier bearing subset`() {
        val scoped = inScopeFunctions()
        val bearing = scoped.filter { it.isModifierBearing() }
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
            if (!fn.isModifierBearing()) return@forEach
            val reasons = fn.modifierViolations()
            if (reasons.isEmpty()) return@forEach
            val key = fn.signatureKey()
            current += key
            if (key in ALLOWED_MODIFIER_VIOLATIONS) return@forEach
            violations +=
                "$key: ${reasons.joinToString("; ")} " +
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

    @Test
    fun `modifier last and before trailing lambdas complies`() {
        fun check(vararg params: ParamInfo): List<String> =
            modifierViolations(params.toList()) { it == "Modifier" }

        val modifier = ParamInfo("modifier", "Modifier", "Modifier")
        assertEquals(emptyList<String>(), check(ParamInfo("text", "String", null), modifier))
        // Before a single trailing content lambda.
        assertEquals(
            emptyList<String>(),
            check(modifier, ParamInfo("content", "BoxScope.()->Unit", null)),
        )
        // Before a run of trailing lambdas, nullable and paren-wrapped included.
        assertEquals(
            emptyList<String>(),
            check(
                ParamInfo("onClick", "()->Unit", null),
                modifier,
                ParamInfo("content", "ColumnScope.()->Unit", null),
                ParamInfo("footer", "((Float)->Unit)?", null),
            ),
        )
        // No modifier parameter: out of scope for this gate.
        assertEquals(emptyList<String>(), check(ParamInfo("text", "String", null)))
    }

    @Test
    fun `misplaced or misshapen modifier is flagged`() {
        fun check(vararg params: ParamInfo): List<String> =
            modifierViolations(params.toList()) { it == "Modifier" }

        val modifier = ParamInfo("modifier", "Modifier", "Modifier")
        // Modifier first, non-lambda parameters after it.
        assertTrue(check(modifier, ParamInfo("color", "Color", null)).isNotEmpty())
        // Modifier before a trailing non-lambda parameter.
        assertTrue(check(ParamInfo("text", "String", null), modifier, ParamInfo("enabled", "Boolean", "true")).isNotEmpty())
        // A collection of lambdas is not a trailing lambda slot.
        assertTrue(check(modifier, ParamInfo("actions", "List<()->Unit>", null)).isNotEmpty())
        // Missing or wrong default.
        assertTrue(check(ParamInfo("modifier", "Modifier", null)).isNotEmpty())
        assertTrue(check(ParamInfo("modifier", "Modifier", "Modifier.Companion")).isNotEmpty())
        // Wrong parameter name.
        assertTrue(check(ParamInfo("myModifier", "Modifier", "Modifier")).isNotEmpty())
        // Two Modifier parameters: the earlier one is misplaced.
        assertTrue(check(modifier, ParamInfo("other", "Modifier", "Modifier")).isNotEmpty())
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
    }

    @Test
    fun `type normalization strips annotations and whitespace`() {
        assertEquals(
            "ColumnScope.()->Unit",
            normalizeTypeText("@Composable ColumnScope.() -> Unit"),
        )
        assertEquals("(ColumnScope.()->Unit)?", normalizeTypeText("(@Composable ColumnScope.() -> Unit)?"))
        assertEquals("List<String>?", normalizeTypeText(" List < String > ? "))
    }

    @Test
    fun `violations are pinned by exact fully qualified signature`() {
        val divider =
            "com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider(Modifier,Dp,Color)"
        assertTrue(divider in ALLOWED_MODIFIER_VIOLATIONS)
        assertEquals(
            divider,
            signatureKey(
                packageName = "com.browntowndev.enclave.core.ui.component.enclave",
                receiverText = null,
                functionName = "EnclaveDivider",
                normalizedParamTypes = listOf("Modifier", "Dp", "Color"),
            ),
        )
        // Changing a parameter type, or adding an overload of the
        // same name, drops out of the pinned set.
        assertFalse(
            signatureKey(
                packageName = "com.browntowndev.enclave.core.ui.component.enclave",
                receiverText = null,
                functionName = "EnclaveDivider",
                normalizedParamTypes = listOf("Modifier", "Dp", "Int"),
            ) in ALLOWED_MODIFIER_VIOLATIONS,
        )
        // A receiver-scope overload is a different signature.
        assertFalse(
            signatureKey(
                packageName = "com.browntowndev.enclave.core.ui.component.enclave",
                receiverText = "RowScope",
                functionName = "EnclaveDivider",
                normalizedParamTypes = listOf("Modifier", "Dp", "Color"),
            ) in ALLOWED_MODIFIER_VIOLATIONS,
        )
    }

    internal data class ParamInfo(
        val name: String,
        val normalizedType: String,
        val defaultText: String?,
    )

    companion object {
        private const val UI_KOTLIN_DIR = "core/presentation/ui/src/main/kotlin"
        private const val MODIFIER_FQ = "androidx.compose.ui.Modifier"

        private val ANNOTATION_REGEX = Regex("""@[\w.]+(\([^()]*\))?""")

        /** Type text with annotations removed and whitespace squashed. */
        internal fun normalizeTypeText(text: String): String =
            ANNOTATION_REGEX.replace(text, "").replace(Regex("\\s+"), "")

        /**
         * True when [normalizedType] is a function type whose `->`
         * sits at top level once outer parentheses / trailing `?`
         * are unwrapped, e.g. `BoxScope.() -> Unit` or
         * `((Float) -> Unit)?`. Arrows nested in generics or
         * parameter lists of an outer type do not count.
         */
        internal fun isTrailingLambdaType(normalizedType: String): Boolean {
            var text = normalizedType
            while (true) {
                when {
                    text.endsWith("?") -> text = text.dropLast(1)
                    text.startsWith("(") && matchingParenIsLast(text) -> {
                        text = text.substring(1, text.lastIndex)
                    }
                    else -> break
                }
            }
            var depth = 0
            var index = 0
            while (index < text.length - 1) {
                when (text[index]) {
                    '(', '<', '[', '{' -> depth++
                    ')', '>', ']', '}' -> depth--
                    '-' -> if (depth == 0 && text[index + 1] == '>') return true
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
         * is out of scope). [isModifierType] decides which
         * normalized parameter types are Compose `Modifier`.
         */
        internal fun modifierViolations(
            params: List<ParamInfo>,
            isModifierType: (String) -> Boolean,
        ): List<String> {
            val modifierIndices = params.indices.filter { isModifierType(params[it].normalizedType) }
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
                    if (param.defaultText != "Modifier") {
                        add("parameter 'modifier' must default to `Modifier = Modifier`")
                    }
                    if (index != lastNonLambda) {
                        add("parameter 'modifier' is not the last non-trailing-lambda parameter")
                    }
                }
            }
        }

        /** Exact FQ signature: package + receiver + name + parameter types. */
        internal fun signatureKey(
            packageName: String,
            receiverText: String?,
            functionName: String,
            normalizedParamTypes: List<String>,
        ): String {
            val receiverPrefix = receiverText?.let { "$it." }.orEmpty()
            val pkgPrefix = if (packageName.isEmpty()) "" else "$packageName."
            return "$pkgPrefix$receiverPrefix$functionName(${normalizedParamTypes.joinToString(",")})"
        }

        /**
         * The 62 public `:core:presentation:ui` composables whose
         * `modifier` is not last (ENC-904 slice-2 census at base
         * `d726f715b`), pinned by exact FQ signature. Do not extend:
         * fix the composable (move `modifier` last, before trailing
         * content lambdas) and delete its entry instead. Any
         * signature change to a pinned entry drops it out of this
         * set and re-triggers the check.
         */
        private val ALLOWED_MODIFIER_VIOLATIONS: Set<String> =
            setOf(
                "com.browntowndev.enclave.core.ui.cac.GitHubRepoPicker(GitHubRepoPickerUiState,String," +
                    "GitHubRepoPickerActions,GitHubRepoPickerCopy,Modifier,List<GitHubRepoPickerSection>?," +
                    "Boolean,(()->Unit)?,(()->Unit)?,Boolean)",
                "com.browntowndev.enclave.core.ui.component.StandardTrailingAction(ImageVector,()->Unit," +
                    "Modifier,Boolean,StandardTrailingActionTint,String?)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserRow(String,()->Unit," +
                    "Modifier,String?,()->Unit,(()->Unit)?,()->Unit)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField(String," +
                    "(String)->Unit,String,Modifier,androidx.compose.ui.graphics.Shape)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold(Modifier,()->Unit," +
                    "()->Unit,SnackbarHostState?,Dp,Arrangement.Vertical,Alignment.Horizontal,Boolean," +
                    "Boolean,ColumnScope.(GlassChromePadding)->Unit)",
                "com.browntowndev.enclave.core.ui.component.EnclaveSkeletonBox(EnclaveShimmer,Modifier,Shape," +
                    "BoxScope.()->Unit)",
                "com.browntowndev.enclave.core.ui.component.FullscreenMediaActionButton(FullscreenMediaAction," +
                    "Modifier,Boolean)",
                "com.browntowndev.enclave.core.ui.component.FullscreenMediaDetailScaffold(()->Unit,Modifier," +
                    "()->Unit,Boolean,(contentPadding:PaddingValues)->Unit)",
                "com.browntowndev.enclave.core.ui.component.PersistentTooltip(String,Modifier,Int,Int)",
                "com.browntowndev.enclave.core.ui.component.ShimmerText(String,Color,Color,TextStyle," +
                    "Modifier,Boolean)",
                "com.browntowndev.enclave.core.ui.component.StandardTrailingAction(androidx.compose.ui.graphics.painter.Painter," +
                    "()->Unit,Modifier,Boolean,StandardTrailingActionTint,String?)",
                "com.browntowndev.enclave.core.ui.component.UniversalImageAttachment(String,()->Unit," +
                    "Modifier,String?,Boolean)",
                "com.browntowndev.enclave.core.ui.component.UniversalInputBar(Modifier,Color,Shape," +
                    "(ColumnScope.()->Unit)?,ColumnScope.()->Unit,(RowScope.()->Unit)?,(RowScope.()->Unit)?," +
                    "Boolean,androidx.compose.ui.unit.Dp)",
                "com.browntowndev.enclave.core.ui.component.UniversalPromptTextField(String,(String)->Unit," +
                    "SpeechState,String,Boolean,Modifier,FocusRequester?,Int,PaddingValues)",
                "com.browntowndev.enclave.core.ui.component.UniversalVoiceTrailingAction(String,SpeechState," +
                    "Boolean,Boolean,(String)->Unit,()->Unit,()->Unit,Modifier,Boolean,Boolean,(()->Unit)?," +
                    "(()->Unit)?,Boolean,Boolean,(()->Unit)?)",
                "com.browntowndev.enclave.core.ui.component.VideoThumbnail(String?,String?,Modifier,Bitmap?," +
                    "((Float)->Unit)?)",
                "com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionContent(Modifier," +
                    "String,List<LocalModelAssetUi>,List<ApiModelAssetUi>,List<TtsProviderAssetUi>," +
                    "List<LiveVoiceProviderAssetUi>,List<MediaProviderAssetUi>,()->Unit,(()->Unit)?," +
                    "(localId:String?,apiId:String?,ttsId:String?,mediaId:String?,liveVoiceId:String?,)->Unit)",
                "com.browntowndev.enclave.core.ui.component.byok.ApiKeyWithReuseSection(List<ReusableApiCredentialUi>," +
                    "ReusableApiCredentialUi?,Boolean,String,Boolean,(String)->Unit,(String?)->Unit,Modifier," +
                    "String)",
                "com.browntowndev.enclave.core.ui.component.byok.MetricSignalStrengthIndicator(Int,Modifier," +
                    "Int,Color)",
                "com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog(()->Unit,Modifier," +
                    "(()->Unit)?,(()->Unit)?,(()->Unit)?,DialogProperties,()->Unit,(()->Unit)?)",
                "com.browntowndev.enclave.core.ui.component.dialog.EnclaveConfirmDialog(String,()->Unit," +
                    "()->Unit,Modifier,String?,String,Color)",
                "com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackSlot(InFeatureOptionalPackPromptUi?," +
                    "InFeatureOptionalPackActions,Modifier,Dp)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveActionRow(String,ImageVector," +
                    "()->Unit,Modifier,Boolean)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveAlbumSelectionRow(String,Int," +
                    "()->Unit,Modifier,String?,AlbumMediaTypeUi?)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveApiKeyField(String,String," +
                    "(String)->Unit,Boolean,Modifier,(()->Unit)?,String?,Boolean)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome(Modifier,Color," +
                    "RowScope.()->Unit)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader(String,()->Unit," +
                    "Modifier,Boolean,RowScope.()->Unit)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveBadge(String,Modifier,Color,Color)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveCheckbox(Boolean," +
                    "((Boolean)->Unit)?,Modifier,Boolean,Color,Color?)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveChevronCard(String,()->Unit," +
                    "Modifier,String?,String?,Boolean,Boolean)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator(Modifier," +
                    "Color,Color,Dp,(()->Float)?)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveDestructiveRow(String,String," +
                    "()->Unit,Modifier,Boolean,Boolean)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider(Modifier,Dp,Color)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveDropdownField(String,T?,List<T>," +
                    "(T)->Unit,Modifier,(T)->String,String?,Boolean)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveFilterChip(String,Boolean," +
                    "()->Unit,Modifier,Boolean)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton(()->Unit,ImageVector," +
                    "String?,Modifier,Boolean,Dp,Color?,Color,Color,Boolean)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton(()->Unit,Painter," +
                    "String?,Modifier,Boolean,Dp,Color?,Color,Color,Boolean)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveMediaActionButton(ImageVector," +
                    "String,()->Unit,Modifier,Boolean,Boolean,Boolean)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet(()->Unit," +
                    "Modifier,SheetState,Dp,(()->Unit)?,ColumnScope.()->Unit)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveNavRow(String,()->Unit,Modifier," +
                    "String?,ImageVector?,(()->Unit)?,(()->Unit)?)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField(String," +
                    "(String)->Unit,Modifier,Boolean,Boolean,(()->Unit)?,(()->Unit)?,(()->Unit)?,(()->Unit)?," +
                    "(()->Unit)?,Boolean,Int,Int,VisualTransformation,KeyboardOptions,TextFieldColors)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel(Modifier,Boolean," +
                    "ColumnScope.()->Unit)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton(String,()->Unit," +
                    "Modifier,Boolean,ImageVector?,Color,Color,Boolean?)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveScaffold(Modifier,()->Unit," +
                    "()->Unit,SnackbarHostState?,WindowInsets,(PaddingValues)->Unit)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton(String,()->Unit," +
                    "Modifier,Boolean)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryIconButton(()->Unit," +
                    "ImageVector,String?,Modifier,Boolean,Dp,Color,Color,Color)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryIconButton(()->Unit," +
                    "Painter,String?,Modifier,Boolean,Dp,Color,Color,Color)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard(String,()->Unit," +
                    "Modifier,String?,Boolean)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader(String,()->Unit," +
                    "Modifier,String?,(()->Unit)?,(()->Unit)?)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveStepper(Int,(Int)->Unit,Modifier," +
                    "Int,Int)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSurface(Modifier,Color,Shape," +
                    "Color?,Boolean,Boolean,BoxScope.()->Unit)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwipeToDeleteRow(()->Unit," +
                    "Modifier,Boolean,String,()->Unit)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwitch(Boolean,((Boolean)->Unit)?," +
                    "Modifier,Boolean)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryBreakdownRow(String," +
                    "String,String,Modifier,String?)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryMetricRow(String,String," +
                    "Modifier,String?)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetrySectionTitle(String," +
                    "Modifier,String?)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryStatsSheet(String," +
                    "()->Unit,String,Modifier,String?,String?,String?,ColumnScope.()->Unit)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton(()->Unit,Modifier," +
                    "Boolean,RowScope.()->Unit)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton(String,()->Unit," +
                    "Modifier,Boolean,Color)",
                "com.browntowndev.enclave.core.ui.component.enclave.EnclaveToggleRow(String,Boolean," +
                    "(Boolean)->Unit,Modifier,String?,ImageVector?,Boolean,String?)",
                "com.browntowndev.enclave.core.ui.component.enclave.GoogleSignInButton(()->Unit,Modifier," +
                    "Boolean,String)",
                "com.browntowndev.enclave.core.ui.component.markdown.SimpleMarkdownText(String,Modifier," +
                    "TextStyle)",
                "com.browntowndev.enclave.core.ui.component.markdown.StreamableMarkdownText(Modifier,String," +
                    "Boolean,Boolean,((String)->Unit)?,Boolean,TextStyle?,MarkdownThemeFactory?)",
                "com.browntowndev.enclave.core.ui.component.sheet.JumpFreeModalBottomSheet(()->Unit,Modifier," +
                    "SheetState,Shape,Color,Color,Dp,Color,(()->Unit)?,ColumnScope.()->Unit)",
                "com.browntowndev.enclave.core.ui.component.sheet.MoveToAlbumBottomSheet(List<AlbumSelectionItem>," +
                    "()->Unit,(String)->Unit,(String)->Unit,Modifier,String)",
                "com.browntowndev.enclave.core.ui.component.vault.VaultUnlockContent(VaultAuthUiState," +
                    "String?,Boolean,Boolean,Boolean,Boolean,Boolean,Boolean,()->Unit,(password:String," +
                    "enableBiometric:Boolean)->Unit,(()->Unit)?,Modifier,Float?,String?)",
            )
    }
}
