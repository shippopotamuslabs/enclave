package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.container.KoScope
import com.lemonappdev.konsist.api.declaration.KoFunctionDeclaration
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Cross-module real-AST presentation checks using Konsist (ENC-890).
 *
 * Complements single-file Detekt PSI rules by inspecting the entire `app` +
 * `feature/<module>` production Kotlin AST graph at once:
 * 1. One destination owns each ViewModel (1-to-1 by default; ratcheting allowlist).
 * 2. Only `*Route` (or `EnclaveApp` / ratcheted entrypoints) bind a ViewModel.
 * 3. No `@Composable` outside `*.navigation` packages accepts `NavController`
 *    or `NavHostController`.
 */
class PresentationArchitectureKonsistTest {
    private val presentationScope: KoScope by lazy { loadPresentationScope() }

    @Test
    fun `presentation AST scope loads app and feature sources`() {
        assertTrue(presentationScope.files.isNotEmpty(), "Expected presentation Kotlin files to be loaded")
        val viewModels =
            presentationScope
                .classes()
                .filter { koClass -> koClass.hasParentWithName("ViewModel") || koClass.hasParentWithName("AndroidViewModel") }
        assertTrue(
            viewModels.any { it.name == "SettingsViewModel" } && viewModels.any { it.name == "ChatViewModel" },
            "Expected ViewModel classes in presentation scope, found: ${viewModels.map { it.name }}",
        )
    }

    @Test
    fun `every ViewModel is bound by at most one screen composable`() {
        val consumersByViewModel = collectViewModelConsumers(presentationScope)
        assertTrue(consumersByViewModel.isNotEmpty(), "Expected at least one composable binding a ViewModel")

        val violations = mutableListOf<String>()
        consumersByViewModel.forEach { (vmName, consumers) ->
            if (consumers.size <= 1) return@forEach
            val allowed = ALLOWED_MULTI_CONSUMER_VIEWMODELS[vmName]
            if (allowed == null) {
                violations += "$vmName is bound by ${consumers.size} composables: ${consumers.sorted()}"
            } else {
                val unexpected = consumers - allowed
                if (unexpected.isNotEmpty()) {
                    violations +=
                        "$vmName has unapproved multi-screen consumers ${unexpected.sorted()} " +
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
        val composables = composableFunctions(presentationScope)
        val violations = mutableListOf<String>()

        composables.forEach { fn ->
            val boundVms = boundViewModelNames(fn)
            if (boundVms.isEmpty()) return@forEach
            val fnKey = "${fn.containingFile.nameWithExtension}:${fn.name}"
            val isRoute = fn.name.endsWith("Route") || fn.name == "EnclaveApp"
            if (!isRoute && fnKey !in ALLOWED_NON_ROUTE_VIEWMODEL_COMPOSABLES) {
                violations += "$fnKey binds ${boundVms.sorted()}"
            }
        }

        assertTrue(
            violations.isEmpty(),
            "Only `*Route` composables (or sanctioned entrypoints) may bind a ViewModel:\n" +
                violations.joinToString("\n"),
        )
    }

    @Test
    fun `no composable outside navigation packages accepts NavController`() {
        val composables = composableFunctions(presentationScope)
        val violations = mutableListOf<String>()

        composables.forEach { fn ->
            val packageName = fn.containingFile.packagee?.name.orEmpty()
            val inNavigationPackage =
                packageName == "navigation" ||
                    packageName.endsWith(".navigation") ||
                    packageName.contains(".navigation.")
            if (inNavigationPackage) return@forEach

            val navParams =
                fn.parameters.filter { param ->
                    val typeName = param.type.name.substringAfterLast('.').removeSuffix("?")
                    typeName in NAV_CONTROLLER_TYPES
                }
            if (navParams.isNotEmpty()) {
                violations += "${fn.containingFile.nameWithExtension}:${fn.name} (${navParams.map { it.name }})"
            }
        }

        assertFalse(
            violations.isNotEmpty(),
            "Composables outside `*.navigation` must never accept NavController / NavHostController:\n" +
                violations.joinToString("\n"),
        )
    }

    private fun loadPresentationScope(): KoScope {
        val repoRoot = File(System.getProperty("enclave.repoRoot") ?: ".")
        val dirs = mutableListOf<String>()
        val appMain = File(repoRoot, "app/src/main/kotlin")
        if (appMain.isDirectory) {
            dirs += appMain.relativeTo(repoRoot).path
        }
        val featureRoot = File(repoRoot, "feature")
        featureRoot
            .listFiles { file -> file.isDirectory }
            ?.sortedBy { it.name }
            ?.forEach { moduleDir ->
                val mainDir = File(moduleDir, "src/main/kotlin")
                if (mainDir.isDirectory) {
                    dirs += mainDir.relativeTo(repoRoot).path
                }
            }
        require(dirs.isNotEmpty()) { "No presentation source directories found under ${repoRoot.absolutePath}" }
        return dirs
            .map { dir -> Konsist.scopeFromDirectory(dir) }
            .reduce { acc, scope -> acc + scope }
    }

    private fun composableFunctions(scope: KoScope): List<KoFunctionDeclaration> =
        scope.functions().filter { fn -> fn.annotations.any { it.name == "Composable" } }

    private fun collectViewModelConsumers(scope: KoScope): Map<String, Set<String>> {
        val map = linkedMapOf<String, MutableSet<String>>()
        composableFunctions(scope)
            .forEach { fn ->
                val consumerKey = "${fn.containingFile.nameWithExtension}:${fn.name}"
                boundViewModelNames(fn).forEach { vmName ->
                    map.getOrPut(vmName) { linkedSetOf() }.add(consumerKey)
                }
            }
        return map
    }

    private fun boundViewModelNames(fn: KoFunctionDeclaration): Set<String> {
        val result = linkedSetOf<String>()
        fn.parameters.forEach { param ->
            val rawType =
                param.type.name
                    .substringBefore('<')
                    .substringAfterLast('.')
                    .removeSuffix("?")
                    .trim()
            if (rawType.endsWith("ViewModel")) {
                result += rawType
            }
        }
        val bodyText = fn.text
        HILT_VIEW_MODEL_GENERIC_REGEX.findAll(bodyText).forEach { match ->
            result += match.groupValues[1]
        }
        return result
    }

    companion object {
        private val NAV_CONTROLLER_TYPES = setOf("NavController", "NavHostController")

        private val HILT_VIEW_MODEL_GENERIC_REGEX =
            Regex("""hiltViewModel<\s*([A-Z][A-Za-z0-9_]*ViewModel)\b""")

        /**
         * Exact-set ratcheting allowlist for ViewModels bound by more than one
         * `@Composable`. Removing a consumer passes automatically; adding any
         * new consumer or new multi-consumer ViewModel fails the architecture test.
         */
        private val ALLOWED_MULTI_CONSUMER_VIEWMODELS: Map<String, Set<String>> =
            mapOf(
                // Temporary Settings debt tracked by ENC-887 / ENC-888 / ENC-889
                "SettingsViewModel" to
                    setOf(
                        "SettingsRoute.kt:SettingsRoute",
                        "ByokConfigureScreen.kt:ByokConfigureRoute",
                        "ByokConfigureScreen.kt:TtsConfigureRoute",
                        "ByokConfigureScreen.kt:LiveVoiceConfigureRoute",
                        "ByokCustomHeadersScreen.kt:ByokCustomHeadersRoute",
                        "CacConfigureScreen.kt:CacConfigureRoute",
                        "LocalModelConfigureScreen.kt:LocalModelConfigureRoute",
                        "MediaConfigureScreen.kt:MediaConfigureRoute",
                        "ModelConfigurationScreen.kt:ModelConfigurationRoute",
                    ),
                // Single Chat screen + its ChatNavGraph host/shared wrappers
                "ChatViewModel" to
                    setOf(
                        "ChatRoute.kt:ChatRoute",
                        "ChatNavGraph.kt:HostedChatRoute",
                        "ChatNavGraph.kt:SharedChatRoute",
                    ),
                // Sanctioned parent-detail survival (GalleryDetailRoute scopes to Gallery)
                "GalleryViewModel" to
                    setOf(
                        "GalleryScreen.kt:GalleryRoute",
                        "StudioNavGraph.kt:GalleryDetailRoute",
                    ),
                // Sanctioned parent-detail survival (StudioDetailRoute scopes to Studio)
                "MultimodalViewModel" to
                    setOf(
                        "StudioNavGraph.kt:StudioRoute",
                        "StudioScreen.kt:StudioScreen",
                        "StudioNavGraph.kt:StudioDetailRoute",
                    ),
                // Reusable stateless save-feedback ViewModel shared across detail previews
                "FullscreenMediaSaveViewModel" to
                    setOf(
                        "GalleryDetailScreen.kt:GalleryDetailScreen",
                        "StudioDetailScreen.kt:StudioDetailScreen",
                    ),
            )

        /**
         * Exact-set ratcheting allowlist for pre-existing `*Screen`/`*BottomSheet`
         * entrypoints that bind a ViewModel directly instead of a `*Route` wrapper.
         */
        private val ALLOWED_NON_ROUTE_VIEWMODEL_COMPOSABLES: Set<String> =
            setOf(
                "ModelDownloadScreen.kt:ModelDownloadScreen",
                "LocalModelsBottomSheet.kt:LocalModelsBottomSheet",
                "GalleryDetailScreen.kt:GalleryDetailScreen",
                "StudioScreen.kt:StudioScreen",
                "StudioDetailScreen.kt:StudioDetailScreen",
            )
    }
}
