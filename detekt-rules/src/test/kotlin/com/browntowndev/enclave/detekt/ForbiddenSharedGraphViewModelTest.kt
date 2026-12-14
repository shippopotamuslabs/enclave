package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ForbiddenSharedGraphViewModelTest {
    private fun findings(
        relativePath: String,
        code: String,
    ): Int = countFindings(ForbiddenSharedGraphViewModel(Config.empty), relativePath, code)

    @Test
    fun allowsDefaultAndAssistedHiltViewModel() {
        val count =
            findings(
                "feature/chat/src/main/kotlin/ChatRoute.kt",
                """
                import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
                @Composable
                fun ChatRoute(viewModel: ChatViewModel = hiltViewModel()) {}

                @Composable
                fun DownloadRoute(
                    viewModel: DownloadViewModel = hiltViewModel<DownloadViewModel, DownloadViewModel.Factory>(
                        key = "k",
                        creationCallback = { factory -> factory.create() },
                    ),
                ) {}

                @Composable
                fun InlineRoute() {
                    val vm = hiltViewModel<ChatViewModel>()
                }
                """.trimIndent(),
            )
        assertEquals(0, count)
    }

    @Test
    fun flagsExplicitParentEntryInHiltViewModel() {
        val count =
            findings(
                "feature/settings/src/main/kotlin/MyRoute.kt",
                """
                import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
                @Composable
                fun MyRoute(parentEntry: NavBackStackEntry) {
                    val vm = hiltViewModel<SettingsViewModel>(parentEntry)
                    val vm2: SettingsViewModel = hiltViewModel(viewModelStoreOwner = parentEntry)
                }
                """.trimIndent(),
            )
        assertEquals(2, count)
    }

    @Test
    fun flagsGetBackStackEntryAndActivityViewModels() {
        val count =
            findings(
                "app/src/main/kotlin/presentation/navigation/BadNavGraph.kt",
                """
                import androidx.activity.compose.activityViewModels
                import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
                fun NavGraphBuilder.badGraph(navController: NavController) {
                    composable("dest") { entry ->
                        val parent = navController.getBackStackEntry("graph")
                        val vm = hiltViewModel<SettingsViewModel>(parent)
                    }
                }
                class BadActivity {
                    val vm by activityViewModels<SettingsViewModel>()
                }
                """.trimIndent(),
            )
        assertEquals(3, count)
    }

    @Test
    fun allowsSanctionedStudioNavGraphAndIgnoresTests() {
        val studioCount =
            findings(
                "app/src/main/kotlin/presentation/navigation/StudioNavGraph.kt",
                """
                import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
                fun detail(navController: NavController) {
                    val entry = navController.getBackStackEntry("gallery")
                    val vm = hiltViewModel<GalleryViewModel>(entry)
                }
                """.trimIndent(),
            )
        val testCount =
            findings(
                "feature/settings/src/test/kotlin/SomeTest.kt",
                """
                fun test() {
                    val vm = hiltViewModel<SettingsViewModel>(parentEntry)
                }
                """.trimIndent(),
            )
        assertEquals(0, studioCount)
        assertEquals(0, testCount)
    }

    @Test
    fun flagsAliasedImportsAndFullyQualifiedCalls() {
        val aliasedCount =
            findings(
                "feature/settings/src/main/kotlin/AliasedRoute.kt",
                """
                import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel as hvm
                import androidx.lifecycle.viewmodel.compose.viewModel as vm
                fun route(parentEntry: Any) {
                    val a = hvm<SettingsViewModel>(parentEntry)
                    val b = vm(parentEntry)
                }
                """.trimIndent(),
            )
        val fullyQualifiedCount =
            findings(
                "feature/settings/src/main/kotlin/FullyQualifiedRoute.kt",
                """
                fun route(parentEntry: Any) {
                    val vm = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel<SettingsViewModel>(parentEntry)
                }
                """.trimIndent(),
            )
        assertEquals(2, aliasedCount)
        assertEquals(1, fullyQualifiedCount)
    }

    @Test
    fun ignoresLocalFunctionsSharingForbiddenNames() {
        val count =
            findings(
                "feature/settings/src/main/kotlin/LocalHelpers.kt",
                """
                fun viewModel(owner: Any): Any = owner
                fun route(parentEntry: Any) {
                    val a = viewModel(parentEntry)
                    fun hiltViewModel(owner: Any): Any = owner
                    val b = hiltViewModel(parentEntry)
                    val c = someOwner.hiltViewModel(parentEntry)
                }
                """.trimIndent(),
            )
        assertEquals(0, count)
    }

    @Test
    fun flagsCompositionLocalProviderViewModelStoreOwnerOverride() {
        val count =
            findings(
                "feature/settings/src/main/kotlin/SharingRoute.kt",
                """
                import androidx.compose.runtime.Composable
                import androidx.compose.runtime.CompositionLocalProvider
                import androidx.lifecycle.compose.LocalViewModelStoreOwner
                @Composable
                fun SharingRoute(parentEntry: Any) {
                    CompositionLocalProvider(LocalViewModelStoreOwner provides parentEntry) {}
                    CompositionLocalProvider(LocalContentColor provides parentEntry) {}
                }
                """.trimIndent(),
            )
        assertEquals(1, count)
    }
}
