package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.container.KoScope
import com.lemonappdev.konsist.api.declaration.KoFunctionDeclaration
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private typealias FileImports = ArchitectureTestSupport.FileImports

/**
 * Cross-module real-AST presentation checks for Enclave (ENC-890).
 *
 * The `app` + `feature/<module>` production sources are loaded once with
 * Konsist and checks 1-4 run over that scope; check 5 loads the full
 * production scope through the same shared loader:
 * 1. One destination owns each ViewModel (1-to-1 by default; ratcheting
 *    allowlist keyed by fully-qualified ViewModel name).
 * 2. Only `*Route` (or `EnclaveApp` / ratcheted entrypoints) bind a ViewModel.
 * 3. No `@Composable` accepts `NavController`/`NavHostController` unless it
 *    is a `NavGraphBuilder` registration function (or an explicitly
 *    ratcheted nav-graph entrypoint).
 * 4. No `@Composable` outside `*.navigation` packages accepts a
 *    `NavBackStackEntry` (a parent-entry sharing vector).
 * 5. Every `rememberModalBottomSheetState` call outside
 *    `JumpFreeModalBottomSheet` passes `skipPartiallyExpanded = true`
 *    (ENC-1341: the Material default targets a `PartiallyExpanded`
 *    anchor that short sheet content never creates, which crashes
 *    `AnchoredDraggableState`).
 *
 * Konsist 0.18 exposes declarations, not call expressions, so ViewModel
 * binding calls are located in each function's body text after comments and
 * string/char literals are blanked out (they can neither fabricate nor hide
 * a binding), and each candidate call is attributed to the function only
 * when it sits directly in that function's own control flow -- calls inside
 * nested lambdas, local functions, or object/class bodies are excluded by
 * brace-context classification. A parameter counts as a binding only when
 * its default value is a `hiltViewModel`/`viewModel` call; a bare
 * `*ViewModel` parameter merely receives an already-bound instance
 * (Route-to-Screen hoisting). Binder callees are resolved through the
 * file's import directives (aliases and known wildcard packages honored),
 * fully-qualified calls are matched directly, and a same-named local
 * declaration shadows the import. Consumer identity is the repo-relative
 * file path plus function signature, so same-named declarations in other
 * packages or overloads never collide.
 */
class PresentationArchitectureKonsistTest {
    private val presentationScope: KoScope by lazy { loadPresentationScope() }
    private val productionScope: KoScope by lazy { ArchitectureTestSupport.loadProductionScope() }
    private val viewModelFqNames: Set<String> by lazy { collectViewModelFqNames() }
    private val viewModelsBySimpleName: Map<String, List<String>> by lazy {
        viewModelFqNames.groupBy { fqName -> fqName.substringAfterLast('.') }
    }
    private val composables: List<ComposableInfo> by lazy { collectComposables() }

    private data class ComposableInfo(
        val consumerKey: String,
        val functionName: String,
        val packageName: String,
        val boundViewModelKeys: Set<String>,
        val isNavGraphRegistration: Boolean,
        val navControllerParams: List<String>,
        val navBackStackEntryParams: List<String>,
    )

    @Test
    fun `presentation AST scope loads app and feature sources`() {
        assertTrue(presentationScope.files.isNotEmpty(), "Expected presentation Kotlin files to be loaded")
        assertTrue(viewModelFqNames.isNotEmpty(), "Expected ViewModel classes in presentation scope")
        assertTrue(
            viewModelFqNames.any { it.endsWith(".SettingsViewModel") } &&
                viewModelFqNames.any { it.endsWith(".ChatViewModel") },
            "Expected ViewModel classes in presentation scope, found: $viewModelFqNames",
        )
    }

    @Test
    fun `every ViewModel is bound by at most one screen composable`() {
        val consumersByViewModel = collectViewModelConsumers()
        assertTrue(consumersByViewModel.isNotEmpty(), "Expected at least one composable binding a ViewModel")

        val violations = mutableListOf<String>()
        consumersByViewModel.forEach { (vmKey, consumers) ->
            if (consumers.size <= 1) return@forEach
            val allowed = ALLOWED_MULTI_CONSUMER_VIEWMODELS[vmKey]
            if (allowed == null) {
                violations += "$vmKey is bound by ${consumers.size} composables: ${consumers.sorted()}"
            } else {
                val unexpected = consumers - allowed
                if (unexpected.isNotEmpty()) {
                    violations +=
                        "$vmKey has unapproved multi-screen consumers ${unexpected.sorted()} " +
                            "(allowed: ${allowed.sorted()})"
                }
            }
        }

        assertTrue(
            violations.isEmpty(),
            "Shared multi-screen ViewModels violate presentation ownership (`android/presentation.md`):\n" +
                violations.joinToString("\n"),
        )
    }

    @Test
    fun `only route or sanctioned entrypoint composables bind a ViewModel`() {
        val violations = mutableListOf<String>()

        composables.forEach { info ->
            if (info.boundViewModelKeys.isEmpty()) return@forEach
            val isRoute = info.functionName.endsWith("Route") || info.functionName == "EnclaveApp"
            if (!isRoute && info.consumerKey !in ALLOWED_NON_ROUTE_VIEWMODEL_COMPOSABLES) {
                violations += "${info.consumerKey} binds ${info.boundViewModelKeys.sorted()}"
            }
        }

        assertTrue(
            violations.isEmpty(),
            "Only `*Route` composables (or sanctioned entrypoints) may bind a ViewModel:\n" +
                violations.joinToString("\n"),
        )
    }

    @Test
    fun `no composable accepts NavController unless it registers nav graphs`() {
        val violations = mutableListOf<String>()

        composables.forEach { info ->
            if (info.navControllerParams.isEmpty()) return@forEach
            if (info.isNavGraphRegistration) return@forEach
            if (info.consumerKey in ALLOWED_NAV_CONTROLLER_COMPOSABLES) return@forEach
            violations += "${info.consumerKey} (${info.navControllerParams})"
        }

        assertFalse(
            violations.isNotEmpty(),
            "Composables must never accept NavController / NavHostController outside " +
                "`NavGraphBuilder` registration functions:\n" +
                violations.joinToString("\n"),
        )
    }

    @Test
    fun `no composable outside navigation packages accepts NavBackStackEntry`() {
        val violations = mutableListOf<String>()

        composables.forEach { info ->
            if (info.navBackStackEntryParams.isEmpty()) return@forEach
            if (info.isInNavigationPackage()) return@forEach
            if (info.isNavGraphRegistration) return@forEach
            violations += "${info.consumerKey} (${info.navBackStackEntryParams})"
        }

        assertFalse(
            violations.isNotEmpty(),
            "Composables outside `*.navigation` packages must not accept NavBackStackEntry " +
                "(parent-entry ViewModel sharing vector):\n" +
                violations.joinToString("\n"),
        )
    }

    @Test
    fun `every rememberModalBottomSheetState outside JumpFreeModalBottomSheet skips partially expanded`() {
        val violations = mutableListOf<String>()
        var matchedCalls = 0
        productionScope.files.forEach { file ->
            val relativePath = ArchitectureTestSupport.relativePath(file)
            if (relativePath.endsWith("/JumpFreeModalBottomSheet.kt")) return@forEach
            val text = ArchitectureTestSupport.bodyTextWithoutImports(file)
            SHEET_STATE_CALL_REGEX.findAll(text).forEach { match ->
                matchedCalls++
                val arguments =
                    balancedCallArguments(text, match.range.last)
                        ?.replace(Regex("\\s+"), "")
                        .orEmpty()
                if (!SKIP_PARTIALLY_EXPANDED_REGEX.containsMatchIn(arguments)) {
                    violations += "$relativePath: rememberModalBottomSheetState($arguments)"
                }
            }
        }

        assertTrue(
            matchedCalls >= 20,
            "Expected the sheet-state guard to match production calls, matched $matchedCalls",
        )
        assertTrue(
            violations.isEmpty(),
            "Every rememberModalBottomSheetState call outside JumpFreeModalBottomSheet must pass " +
                "skipPartiallyExpanded = true (ENC-1341):\n" +
                violations.joinToString("\n"),
        )
    }

    private fun balancedCallArguments(
        text: String,
        openParenIndex: Int,
    ): String? {
        var depth = 0
        for (index in openParenIndex until text.length) {
            when (text[index]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return text.substring(openParenIndex + 1, index)
                }
            }
        }
        return null
    }

    private fun ComposableInfo.isInNavigationPackage(): Boolean =
        packageName == "navigation" ||
            packageName.endsWith(".navigation") ||
            packageName.contains(".navigation.")

    // Scope discovery lives in ArchitectureTestSupport; the shared walk
    // is parameterized to load exactly the app + feature `src/main/kotlin`
    // set this test has always used.
    private fun loadPresentationScope(): KoScope = ArchitectureTestSupport.loadPresentationScope()

    private fun collectViewModelFqNames(): Set<String> =
        presentationScope
            .classes()
            .filter { koClass -> koClass.hasParentWithName("ViewModel") || koClass.hasParentWithName("AndroidViewModel") }
            .mapNotNull { koClass -> koClass.fullyQualifiedName }
            .toSet()

    private fun composableFunctions(scope: KoScope): List<KoFunctionDeclaration> =
        scope.functions().filter { fn -> fn.annotations.any { it.name == "Composable" } }

    private fun collectComposables(): List<ComposableInfo> =
        composableFunctions(presentationScope).map { fn ->
            val file = fn.containingFile
            val packageName = file.packagee?.name.orEmpty()
            val consumerKey = consumerKey(fn, packageName)
            ComposableInfo(
                consumerKey = consumerKey,
                functionName = fn.name,
                packageName = packageName,
                boundViewModelKeys = boundViewModelKeys(fn, consumerKey),
                isNavGraphRegistration = fn.isNavGraphRegistration(),
                navControllerParams = navParamNames(fn, NAV_CONTROLLER_TYPES),
                navBackStackEntryParams = navParamNames(fn, setOf("NavBackStackEntry")),
            )
        }

    private fun KoFunctionDeclaration.isNavGraphRegistration(): Boolean {
        val receiverSimpleName =
            receiverType
                ?.text
                ?.replace(Regex("\\s+"), "")
                ?.substringBefore('<')
                ?.substringAfterLast('.')
        return receiverSimpleName == "NavGraphBuilder" || name.endsWith("NavGraph")
    }

    private fun consumerKey(
        fn: KoFunctionDeclaration,
        packageName: String,
    ): String {
        val relativePath = ArchitectureTestSupport.relativePath(fn.containingFile)
        val receiverPrefix =
            fn.receiverType?.text?.replace(Regex("\\s+"), "")?.let { "$it." } ?: ""
        val paramTypes =
            fn.parameters.joinToString(",") { param ->
                param.type.text.replace(Regex("\\s+"), "")
            }
        return "$relativePath:$receiverPrefix${fn.name}($paramTypes)"
    }

    private fun collectViewModelConsumers(): Map<String, Set<String>> {
        val map = linkedMapOf<String, MutableSet<String>>()
        composables.forEach { info ->
            info.boundViewModelKeys.forEach { vmKey ->
                map.getOrPut(vmKey) { linkedSetOf() }.add(info.consumerKey)
            }
        }
        return map
    }

    private fun boundViewModelKeys(
        fn: KoFunctionDeclaration,
        consumerKey: String,
    ): Set<String> {
        val result = linkedSetOf<String>()
        val unknownKey = "unknown:$consumerKey"
        val imports = ArchitectureTestSupport.collectFileImports(fn.containingFile)
        val binderLocalNames = binderLocalNames(fn, imports)
        if (binderLocalNames.isEmpty()) return result
        val typeParameterNames = fn.typeParameters.map { it.name }.toSet()
        val packageName = fn.containingFile.packagee?.name.orEmpty()

        // Parameter bindings: only a hiltViewModel/viewModel default binds;
        // a bare ViewModel parameter merely receives a bound instance.
        fn.parameters.forEach { param ->
            val defaultText = param.defaultValue ?: return@forEach
            val match = findBinderCallInExpression(defaultText, binderLocalNames) ?: return@forEach
            val vmKey =
                viewModelKeyFromTypeText(param.type.text, imports, packageName, typeParameterNames)
                    ?: genericViewModelKey(match, imports, packageName, typeParameterNames)
                    ?: unknownKey
            result += vmKey
        }

        // Direct body bindings attributed to this function (not nested
        // lambdas, local functions, or object/class bodies).
        val sanitizedText = ArchitectureTestSupport.stripCommentsAndStrings(fn.text)
        val signatureEnd = signatureEndIndex(sanitizedText)
        val bodyBraceIndex = bodyBraceIndex(sanitizedText, signatureEnd)
        findBinderCalls(sanitizedText, binderLocalNames).forEach { match ->
            if (match.range.first < signatureEnd) return@forEach
            if (hasExcludedBraceContext(sanitizedText, match.range.first, bodyBraceIndex)) return@forEach
            val vmKey =
                genericViewModelKey(match, imports, packageName, typeParameterNames)
                    ?: assignedPropertyViewModelKey(sanitizedText, match, imports, packageName, typeParameterNames)
                    ?: returnedViewModelKey(fn, sanitizedText, match, imports, packageName, typeParameterNames)
                    ?: unknownKey
            result += vmKey
        }
        return result
    }

    private fun binderLocalNames(
        fn: KoFunctionDeclaration,
        imports: FileImports,
    ): Set<String> {
        val names = mutableSetOf<String>()
        imports.localNameToFqName.forEach { (localName, fqName) ->
            if (fqName in VIEW_MODEL_BINDER_FQS) names += localName
        }
        if (imports.wildcardPackages.any { pkg -> pkg in VIEW_MODEL_BINDER_PACKAGES }) {
            names += "hiltViewModel"
            names += "viewModel"
        }
        // A same-named top-level or local declaration shadows the import.
        val declaredTopLevel =
            fn.containingFile.functions().map { declared -> declared.name }.toSet()
        val declaredLocally =
            fn.localDeclarations.filterIsInstance<KoFunctionDeclaration>().map { it.name }.toSet()
        return names - declaredTopLevel - declaredLocally
    }

    private data class BinderMatch(
        val range: IntRange,
        val genericArgumentsText: String?,
    )

    private fun findBinderCallInExpression(
        expressionText: String,
        binderLocalNames: Set<String>,
    ): BinderMatch? {
        val sanitized = ArchitectureTestSupport.stripCommentsAndStrings(expressionText)
        val match = findBinderCalls(sanitized, binderLocalNames).firstOrNull() ?: return null
        val prefix = sanitized.substring(0, match.range.first).trim()
        return if (prefix.isEmpty() || prefix == "(") match else null
    }

    private fun findBinderCalls(
        sanitizedText: String,
        binderLocalNames: Set<String>,
    ): List<BinderMatch> {
        val matches = mutableListOf<BinderMatch>()
        if (binderLocalNames.isNotEmpty()) {
            val alternation = binderLocalNames.joinToString("|") { Regex.escape(it) }
            val bareRegex = Regex("(?<![\\w.])(?:$alternation)\\s*(<[^;{}()]*>)?\\s*\\(")
            bareRegex.findAll(sanitizedText).forEach { match ->
                matches += BinderMatch(match.range, match.groupValues.getOrNull(1)?.takeIf { it.isNotEmpty() })
            }
        }
        val fqRegex =
            Regex(
                "(?:androidx\\.hilt\\.lifecycle\\.viewmodel\\.compose|androidx\\.hilt\\.navigation\\.compose|" +
                    "androidx\\.lifecycle\\.viewmodel\\.compose)\\.(?:hiltViewModel|viewModel)" +
                    "\\s*(<[^;{}()]*>)?\\s*\\(",
            )
        fqRegex.findAll(sanitizedText).forEach { match ->
            matches += BinderMatch(match.range, match.groupValues.getOrNull(1)?.takeIf { it.isNotEmpty() })
        }
        return matches.distinctBy { it.range.first }.sortedBy { it.range.first }
    }

    private fun genericViewModelKey(
        match: BinderMatch,
        imports: FileImports,
        packageName: String,
        typeParameterNames: Set<String>,
    ): String? {
        val genericText = match.genericArgumentsText?.trim()?.removePrefix("<")?.removeSuffix(">") ?: return null
        val firstArgument = splitTopLevelArguments(genericText).firstOrNull()?.trim() ?: return null
        return viewModelKeyFromTypeText(firstArgument, imports, packageName, typeParameterNames)
    }

    private fun splitTopLevelArguments(text: String): List<String> {
        val parts = mutableListOf<String>()
        var depth = 0
        var start = 0
        text.forEachIndexed { index, char ->
            when (char) {
                '<' -> depth++
                '>' -> depth--
                ',' -> if (depth == 0) {
                    parts += text.substring(start, index)
                    start = index + 1
                }
            }
        }
        parts += text.substring(start)
        return parts
    }

    private fun assignedPropertyViewModelKey(
        sanitizedText: String,
        match: BinderMatch,
        imports: FileImports,
        packageName: String,
        typeParameterNames: Set<String>,
    ): String? {
        val precedingStart = maxOf(0, match.range.first - 300)
        val precedingText = sanitizedText.substring(precedingStart, match.range.first)
        val assignmentRegex = Regex("""\b(?:val|var)\s+\w+\s*:\s*([A-Za-z_][\w.]*(?:\s*<[^=;{}]*>)?)\s*=\s*\(?\s*$""")
        val typeText = assignmentRegex.find(precedingText)?.groupValues?.get(1) ?: return null
        return viewModelKeyFromTypeText(typeText, imports, packageName, typeParameterNames)
    }

    private fun returnedViewModelKey(
        fn: KoFunctionDeclaration,
        sanitizedText: String,
        match: BinderMatch,
        imports: FileImports,
        packageName: String,
        typeParameterNames: Set<String>,
    ): String? {
        val precedingStart = maxOf(0, match.range.first - 120)
        val precedingText = sanitizedText.substring(precedingStart, match.range.first)
        val isReturn = Regex("""\breturn\s*\(?\s*$""").containsMatchIn(precedingText)
        if (!isReturn && !fn.hasExpressionBody) return null
        val returnTypeText = fn.returnType?.text ?: return null
        return viewModelKeyFromTypeText(returnTypeText, imports, packageName, typeParameterNames)
    }

    /**
     * Index where the function signature ends and its body begins: the
     * opening brace of a block body, or the `=` of an expression body.
     */
    private fun signatureEndIndex(sanitizedText: String): Int {
        val funKeyword = Regex("""\bfun\s+""").find(sanitizedText) ?: return sanitizedText.length
        val paramOpen = sanitizedText.indexOf('(', funKeyword.range.last)
        if (paramOpen < 0) return sanitizedText.length
        var depth = 0
        var index = paramOpen
        while (index < sanitizedText.length) {
            when (sanitizedText[index]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) {
                        index++
                        break
                    }
                }
            }
            index++
        }
        var scan = index
        while (scan < sanitizedText.length) {
            when (sanitizedText[scan]) {
                '{' -> return scan
                '=' -> return scan
                '(' -> {
                    // Parenthesized constraints in a where clause: skip ahead.
                    var parenDepth = 0
                    while (scan < sanitizedText.length) {
                        when (sanitizedText[scan]) {
                            '(' -> parenDepth++
                            ')' -> parenDepth--
                        }
                        scan++
                        if (parenDepth == 0) break
                    }
                    continue
                }
                else -> scan++
            }
        }
        return sanitizedText.length
    }

    private fun bodyBraceIndex(
        sanitizedText: String,
        signatureEnd: Int,
    ): Int =
        if (signatureEnd < sanitizedText.length && sanitizedText[signatureEnd] == '{') {
            signatureEnd
        } else {
            -1
        }

    private fun hasExcludedBraceContext(
        sanitizedText: String,
        position: Int,
        bodyBraceIndex: Int,
    ): Boolean {
        val stack = mutableListOf<Boolean>()
        var index = 0
        while (index < position) {
            when (sanitizedText[index]) {
                '{' -> stack += isDirectBrace(sanitizedText, index, bodyBraceIndex)
                '}' -> if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
            }
            index++
        }
        return stack.any { direct -> !direct }
    }

    private fun isDirectBrace(
        sanitizedText: String,
        braceIndex: Int,
        bodyBraceIndex: Int,
    ): Boolean {
        if (braceIndex == bodyBraceIndex) return true
        var prev = braceIndex - 1
        while (prev >= 0 && sanitizedText[prev].isWhitespace()) prev--
        if (prev < 0) return true
        return when (val prevChar = sanitizedText[prev]) {
            ')' -> {
                val openParen = matchingOpenParen(sanitizedText, prev)
                val token = identifierEndingAt(sanitizedText, openParen - 1)
                token in CONTROL_FLOW_KEYWORDS
            }
            '{', '}', ';' -> true
            else -> {
                if (prevChar.isLetterOrUnderscore()) {
                    identifierEndingAt(sanitizedText, prev) in CONTROL_FLOW_KEYWORDS
                } else {
                    false
                }
            }
        }
    }

    private fun matchingOpenParen(
        text: String,
        closeIndex: Int,
    ): Int {
        var depth = 0
        var index = closeIndex
        while (index >= 0) {
            when (text[index]) {
                ')' -> depth++
                '(' -> {
                    depth--
                    if (depth == 0) return index
                }
            }
            index--
        }
        return 0
    }

    private fun identifierEndingAt(
        text: String,
        endIndex: Int,
    ): String {
        var end = endIndex
        while (end >= 0 && text[end].isWhitespace()) end--
        if (end < 0) return ""
        var start = end
        while (start >= 0 && (text[start].isLetterOrDigit() || text[start] == '_')) start--
        return text.substring(start + 1, end + 1)
    }

    private fun Char.isLetterOrUnderscore(): Boolean = isLetter() || this == '_'

    private fun viewModelKeyFromTypeText(
        rawTypeText: String?,
        imports: FileImports,
        packageName: String,
        typeParameterNames: Set<String>,
    ): String? {
        if (rawTypeText == null) return null
        val normalized =
            rawTypeText
                .replace(Regex("\\s+"), "")
                .removePrefix("out")
                .removePrefix("in")
        val root = normalized.substringBefore('<').removeSuffix("?")
        if (root.isEmpty()) return null
        val simpleName = root.substringAfterLast('.')
        if (simpleName in typeParameterNames) return null
        val resolved =
            if (root.contains('.')) {
                root
            } else {
                resolveSimpleTypeName(simpleName, imports, packageName)
            }
        val resolvedSimpleName = resolved.substringAfterLast('.')
        val accepted =
            resolvedSimpleName.endsWith("ViewModel") ||
                resolved in viewModelFqNames ||
                simpleName in viewModelsBySimpleName
        return if (accepted) resolved else null
    }

    private fun resolveSimpleTypeName(
        simpleName: String,
        imports: FileImports,
        packageName: String,
    ): String {
        imports.localNameToFqName[simpleName]?.let { return it }
        if (packageName.isNotEmpty()) {
            val samePackageCandidate = "$packageName.$simpleName"
            if (samePackageCandidate in viewModelFqNames) return samePackageCandidate
        }
        val candidates = viewModelsBySimpleName[simpleName]
        if (candidates != null && candidates.size == 1) return candidates.single()
        return if (packageName.isNotEmpty()) "$packageName.$simpleName" else simpleName
    }

    private fun navParamNames(
        fn: KoFunctionDeclaration,
        simpleTypeNames: Set<String>,
    ): List<String> {
        val names = mutableListOf<String>()
        val receiverMentions =
            fn.receiverType?.text?.let { text ->
                simpleTypeNames.any { simpleName -> typeMentions(text, simpleName) }
            } == true
        if (receiverMentions) names += "<receiver>"
        fn.parameters.forEach { param ->
            if (simpleTypeNames.any { simpleName -> typeMentions(param.type.text, simpleName) }) {
                names += param.name
            }
        }
        return names
    }

    private fun typeMentions(
        rawTypeText: String,
        simpleTypeName: String,
    ): Boolean {
        val normalized = rawTypeText.replace(Regex("\\s+"), "")
        val pattern = Regex("(^|[.<,(])" + Regex.escape(simpleTypeName) + "\\??($|[>,)])")
        return pattern.containsMatchIn(normalized)
    }

    companion object {
        private val SHEET_STATE_CALL_REGEX =
            Regex("(?<![A-Za-z0-9_.])(?:androidx\\.compose\\.material3\\.)?rememberModalBottomSheetState\\s*\\(")

        private val SKIP_PARTIALLY_EXPANDED_REGEX = Regex("(?:^|,)skipPartiallyExpanded=true(?:,|$)")

        private val NAV_CONTROLLER_TYPES = setOf("NavController", "NavHostController")

        private val CONTROL_FLOW_KEYWORDS = setOf("if", "else", "for", "while", "when", "try", "catch", "finally", "do")

        private val VIEW_MODEL_BINDER_FQS =
            setOf(
                "androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel",
                "androidx.hilt.navigation.compose.hiltViewModel",
                "androidx.lifecycle.viewmodel.compose.viewModel",
            )

        private val VIEW_MODEL_BINDER_PACKAGES =
            setOf(
                "androidx.hilt.lifecycle.viewmodel.compose",
                "androidx.hilt.navigation.compose",
                "androidx.lifecycle.viewmodel.compose",
            )

        /**
         * Exact-set ratcheting allowlist for ViewModels bound by more than one
         * `@Composable`, keyed by fully-qualified ViewModel name with
         * repo-relative `path:signature` consumer keys. Removing a consumer
         * passes automatically; adding any new consumer or new multi-consumer
         * ViewModel fails the architecture test.
         */
        private val ALLOWED_MULTI_CONSUMER_VIEWMODELS: Map<String, Set<String>> =
            mapOf(
                // ENC-521: BYOK configure + custom-headers routes each bind
                // their own destination-scoped instance over the shared holder
                "com.browntowndev.enclave.feature.settings.ByokConfigureViewModel" to
                    setOf(
                        "feature/settings/src/main/kotlin/com/browntowndev/enclave/feature/settings/ByokConfigureScreen.kt:ByokConfigureRoute(()->Unit,()->Unit,ByokConfigureViewModel)",
                        "feature/settings/src/main/kotlin/com/browntowndev/enclave/feature/settings/ByokCustomHeadersScreen.kt:ByokCustomHeadersRoute(()->Unit,ByokConfigureViewModel)",
                    ),
                // ENC-1162: Model Configuration + Enabled Models routes each bind
                // their own destination-scoped instance over the shared holder
                "com.browntowndev.enclave.feature.settings.ModelConfigurationViewModel" to
                    setOf(
                        "feature/settings/src/main/kotlin/com/browntowndev/enclave/feature/settings/ModelConfigurationScreen.kt:ModelConfigurationRoute(()->Unit,()->Unit,ModelConfigurationViewModel)",
                        "feature/settings/src/main/kotlin/com/browntowndev/enclave/feature/settings/EnabledModelsPage.kt:EnabledModelsRoute(()->Unit,(String)->Unit,ModelConfigurationViewModel)",
                    ),
                // ENC-1024/ENC-1086: Connectors list + GitHub detail each bind their own destination-scoped instance
                "com.browntowndev.enclave.feature.settings.GitHubConnectionViewModel" to
                    setOf(
                        "feature/settings/src/main/kotlin/com/browntowndev/enclave/feature/settings/ConnectorsScreen.kt:ConnectorsRoute(()->Unit,(String)->Unit,GitHubConnectionViewModel)",
                        "feature/settings/src/main/kotlin/com/browntowndev/enclave/feature/settings/ConnectorsScreen.kt:GitHubConnectorRoute(()->Unit,GitHubConnectionViewModel)",
                    ),
                // Single Chat screen + its ChatNavGraph host/shared wrappers
                "com.browntowndev.enclave.feature.chat.ChatViewModel" to
                    setOf(
                        "app/src/main/kotlin/com/browntowndev/enclave/presentation/navigation/ChatNavGraph.kt:HostedChatRoute(ChatNavActions,()->Unit,String?,(String)->Unit,()->Unit,ChatViewModel)",
                        "app/src/main/kotlin/com/browntowndev/enclave/presentation/navigation/ChatNavGraph.kt:SharedChatRoute(String?,String?,ChatNavActions,Boolean)",
                        "feature/chat/src/main/kotlin/com/browntowndev/enclave/feature/chat/ChatRoute.kt:ChatRoute(()->Unit,(message:String,actionLabel:String?,onActionClick:(()->Unit)?)->Unit,()->Unit,(ids:List<String>,uris:List<String>,types:List<String>,prompts:List<String>)->Unit,(String)->Unit,()->Unit,()->Unit,(String)->Unit,(String)->Unit,(String)->Unit,String?,(String)->Unit,()->Unit,ChatViewModel)",
                    ),
                // Sanctioned parent-detail survival (LibraryDetailRoute scopes to Library)
                "com.browntowndev.enclave.feature.studio.LibraryViewModel" to
                    setOf(
                        "app/src/main/kotlin/com/browntowndev/enclave/presentation/navigation/StudioNavGraph.kt:LibraryDetailRoute(NavHostController,NavBackStackEntry,StudioNavActions)",
                        "feature/studio/src/main/kotlin/com/browntowndev/enclave/feature/studio/LibraryScreen.kt:LibraryRoute(()->Unit,(String,String)->Unit,LibraryViewModel)",
                    ),
                // Sanctioned parent-detail survival (StudioDetailRoute scopes to Studio)
                "com.browntowndev.enclave.feature.studio.MultimodalViewModel" to
                    setOf(
                        "app/src/main/kotlin/com/browntowndev/enclave/presentation/navigation/StudioNavGraph.kt:StudioDetailRoute(NavHostController,NavBackStackEntry,()->Unit,StudioNavActions)",
                        "feature/studio/src/main/kotlin/com/browntowndev/enclave/feature/studio/StudioRoute.kt:StudioRoute(()->Unit,()->Unit,(String)->Unit,(String,String?,(()->Unit)?)->Unit,()->Unit,StudioRouteArguments,MultimodalViewModel)",
                    ),
            )

        /**
         * Exact-set ratcheting allowlist for pre-existing entrypoints that bind
         * a ViewModel directly instead of a `*Route` wrapper. Emptied by
         * ENC-891: every ViewModel binding now lives in a `*Route` host (or
         * `EnclaveApp`); any new entry needs its own ticket.
         */
        private val ALLOWED_NON_ROUTE_VIEWMODEL_COMPOSABLES: Set<String> = emptySet()

        /**
         * Ratcheted nav-graph entrypoint composables that legitimately receive
         * a `NavController` (parent-detail route wrappers in the Studio graph).
         */
        private val ALLOWED_NAV_CONTROLLER_COMPOSABLES: Set<String> =
            setOf(
                "app/src/main/kotlin/com/browntowndev/enclave/presentation/navigation/StudioNavGraph.kt:LibraryDetailRoute(NavHostController,NavBackStackEntry,StudioNavActions)",
                "app/src/main/kotlin/com/browntowndev/enclave/presentation/navigation/StudioNavGraph.kt:StudioDetailRoute(NavHostController,NavBackStackEntry,()->Unit,StudioNavActions)",
            )
    }
}