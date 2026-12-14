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
}
