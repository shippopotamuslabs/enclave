package com.browntowndev.enclave.presentation.navigation

import com.browntowndev.enclave.feature.chat.service.ChatNotificationDeepLink
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
class RoutesTest {
    @Test
    fun `github pr route carries chat id and nullable pr number`() {
        assertEquals(
            "github-pr?chatId={chatId}&prNumber={prNumber}",
            Routes.GITHUB_PR,
        )
        assertEquals("github-pr?chatId=chat-1&prNumber=579", Routes.gitHubPr("chat-1", 579))
        assertEquals("github-pr?chatId=chat-1&prNumber=", Routes.gitHubPr("chat-1", null))
    }

    @Test
    fun `chat route declares notification deep link pattern`() {
        assertEquals(ChatNotificationDeepLink.URI_PATTERN, Routes.CHAT_DEEP_LINK_PATTERN)
    }

    @Test
    fun `library routes and transition depth levels are declared`() {
        assertEquals("library", Routes.LIBRARY)
        assertEquals("library_detail?albumId={albumId}&assetId={assetId}", Routes.LIBRARY_DETAIL)
        assertEquals(4, getRouteLevel(Routes.LIBRARY))
        assertEquals(5, getRouteLevel(Routes.LIBRARY_DETAIL))
    }

    @Test
    fun `studio route declares notification deep link pattern`() {
        assertEquals("enclave://studio", Routes.STUDIO_DEEP_LINK_PATTERN)
    }

    @Test
    fun `shared chat deep link pattern is share id only`() {
        assertEquals("enclave://shared/{shareId}", Routes.SHARED_CHAT_DEEP_LINK_PATTERN)
    }

    @Test
    fun `shared chat deep link is allowed only from the chat startup route`() {
        assertTrue(Routes.isSharedChatDeepLinkAllowed(Routes.CHAT))
        assertFalse(Routes.isSharedChatDeepLinkAllowed(Routes.ONBOARDING))
        assertFalse(Routes.isSharedChatDeepLinkAllowed(Routes.MODEL_DOWNLOAD))
    }

    @Test
    fun `parseSharedChatDeepLinkRoute reads share id only and ignores any key`() {
        assertEquals(
            "shared?shareId=550e8400-e29b-41d4-a716-446655440000",
            Routes.parseSharedChatDeepLinkRoute(
                "enclave://shared/550e8400-e29b-41d4-a716-446655440000#key=secret-key",
            ),
        )
        assertEquals(
            "shared?shareId=550e8400-e29b-41d4-a716-446655440000",
            Routes.parseSharedChatDeepLinkRoute(
                "enclave://shared/550e8400-e29b-41d4-a716-446655440000?key=leaked-query-key",
            ),
        )
    }
}
