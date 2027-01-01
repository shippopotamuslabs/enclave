package com.browntowndev.enclave.presentation.navigation

import android.content.Context
import androidx.navigation.NavController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.domain.model.chat.ChatNavArgs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-1457 regression: the GitHub PR destination declared its `prNumber`
 * argument as a nullable [androidx.navigation.NavType.IntType], which throws
 * `IllegalArgumentException: integer does not allow nullable values` when the
 * NavHost graph is built at startup. Building the real [gitHubPrGraph]
 * registration must not throw, and navigation must deliver the absent
 * (null PR) and present cases to the back-stack entry.
 */
@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
class GitHubPrNavGraphTest {
    private fun buildController(): NavController {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = NavController(context)
        controller.navigatorProvider.addNavigator(ComposeNavigator())
        val graph =
            controller.createGraph(startDestination = Routes.CHAT) {
                composable(Routes.CHAT) {}
                gitHubPrGraph(controller)
            }
        controller.graph = graph
        return controller
    }

    @Test
    fun `github pr graph builds and navigates with absent pr number`() {
        val controller = buildController()

        controller.navigate(Routes.gitHubPr(chatId = "chat-1", prNumber = null))

        val entry = controller.currentBackStackEntry
        assertNotNull(entry)
        assertEquals("chat-1", entry!!.arguments?.getString(ChatNavArgs.CHAT_ID))
        // Absent PR number: the destination argument falls back to its
        // default of 0, which the graph maps to a null PR (resolve by list).
        assertEquals(0, entry.arguments?.getInt(ChatNavArgs.PR_NUMBER))
    }

    @Test
    fun `github pr graph builds and navigates with pr number`() {
        val controller = buildController()

        controller.navigate(Routes.gitHubPr(chatId = "chat-1", prNumber = 579))

        val entry = controller.currentBackStackEntry
        assertNotNull(entry)
        assertEquals("chat-1", entry!!.arguments?.getString(ChatNavArgs.CHAT_ID))
        assertEquals(579, entry.arguments?.getInt(ChatNavArgs.PR_NUMBER))
    }
}
