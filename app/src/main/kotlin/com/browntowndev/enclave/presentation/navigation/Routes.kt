package com.browntowndev.enclave.presentation.navigation

import com.browntowndev.enclave.domain.model.chat.ChatNavArgs
import com.browntowndev.enclave.feature.chat.service.ChatNotificationDeepLink

object Routes {
    const val CHAT = "chat"
    const val CHAT_WITH_ID = "chat?" + ChatNavArgs.CHAT_ID + "={" + ChatNavArgs.CHAT_ID + "}"
    const val CHAT_DEEP_LINK_PATTERN = ChatNotificationDeepLink.URI_PATTERN
    const val HISTORY = "history"
    const val STUDIO = "studio"
    const val STUDIO_DEEP_LINK_PATTERN = "enclave://studio"

    @Suppress("MaxLineLength")
    const val STUDIO_WITH_ARGS =
        "studio?editAssetId={editAssetId}&animateAssetId={animateAssetId}" +
            "&animatePrompt={animatePrompt}&autoAnimate={autoAnimate}" +
            "&rehydrateIds={rehydrateIds}&rehydrateUris={rehydrateUris}" +
            "&rehydrateTypes={rehydrateTypes}&rehydratePrompts={rehydratePrompts}"
    const val STUDIO_DETAIL = "studio_detail?assetId={assetId}&animatePrompt={animatePrompt}&autoAnimate={autoAnimate}"
    const val LIBRARY = "library"
    const val LIBRARY_DETAIL = "library_detail?albumId={albumId}&assetId={assetId}"
    const val WORKBENCH = "workbench"
    const val WORKBENCH_WITH_ARGS = "workbench?environmentName={environmentName}"
    const val WORKING_DIFF = "working-diff?" + ChatNavArgs.CHAT_ID + "={" + ChatNavArgs.CHAT_ID + "}"
    const val GITHUB_PR = "github-pr?" + ChatNavArgs.CHAT_ID + "={" + ChatNavArgs.CHAT_ID + "}"
    const val SETTINGS_GRAPH = "settings_graph"
    const val SETTINGS_MAIN = "settings_main"
    const val MODEL_DOWNLOAD = "model_download"
    const val ONBOARDING = "onboarding"
    const val BYOK_CONFIGURE = "byok_configure"
    const val PROFILE_BUILDER_GRAPH = "profile_builder_graph"
    const val PROFILE_BUILDER_MAIN = "profile_builder_main"

    const val SHARED_CHAT = "shared?shareId={shareId}&key={key}"
    const val SHARED_CHAT_DEEP_LINK_PATTERN = "enclave://shared/{shareId}#key={key}"

    fun sharedChat(
        shareId: String,
        decryptionKey: String? = null,
    ): String {
        val encodedShareId = android.net.Uri.encode(shareId)
        val encodedKey = decryptionKey?.let { android.net.Uri.encode(it) }
        return if (encodedKey != null) {
            "shared?shareId=$encodedShareId&key=$encodedKey"
        } else {
            "shared?shareId=$encodedShareId"
        }
    }

    fun parseSharedChatDeepLinkRoute(uriString: String): String? {
        val uri = runCatching { java.net.URI(uriString.trim()) }.getOrNull() ?: return null
        if (uri.scheme != "enclave" || uri.host != "shared") return null
        val shareId = uri.path?.trim('/')?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: return null
        val fragmentKey =
            uri.rawFragment
                ?.split("&")
                ?.firstOrNull { segment -> segment.substringBefore("=") == "key" }
                ?.substringAfter("=", missingDelimiterValue = "")
                ?.takeIf { it.isNotBlank() }
                ?.let { encoded ->
                    runCatching {
                        java.net.URLDecoder.decode(encoded, java.nio.charset.StandardCharsets.UTF_8.name())
                    }.getOrNull()
                }
        return sharedChat(shareId, fragmentKey)
    }

    /**
     * A shared-chat deep link may fetch, preview, and import only after startup
     * routes the app to chat. Onboarding and model download routes keep the
     * deep link parked with no fetch until setup finishes; once startup
     * reaches chat, the parked link proceeds into the same confirmation-gated
     * flow as a fresh link.
     */
    fun isSharedChatDeepLinkAllowed(initialRoute: String): Boolean = initialRoute == CHAT

    /**
     * Library detail route. A null [albumId] (chat deep-link, ENC-1089) leaves
     * it empty; the detail screen then resolves the album by asset.
     */
    fun libraryDetail(
        albumId: String?,
        assetId: String,
    ): String =
        LIBRARY_DETAIL
            .replace("{albumId}", albumId?.let { android.net.Uri.encode(it) }.orEmpty())
            .replace("{assetId}", android.net.Uri.encode(assetId))

    fun studioWithEditAsset(assetId: String): String = "$STUDIO?editAssetId=$assetId"

    fun studioWithAnimateAsset(
        assetId: String,
        autoAnimate: Boolean = false,
        prompt: String? = null,
    ): String =
        "$STUDIO?animateAssetId=$assetId&autoAnimate=$autoAnimate" +
            if (prompt != null) "&animatePrompt=$prompt" else ""

    fun studioDetailWithAnimateAsset(
        assetId: String,
        autoAnimate: Boolean = false,
        prompt: String? = null,
    ): String =
        "studio_detail?assetId=$assetId&autoAnimate=$autoAnimate" +
            if (prompt != null) "&animatePrompt=$prompt" else ""

    fun studioWithRehydration(
        ids: List<String>,
        uris: List<String>,
        types: List<String>,
        prompts: List<String>,
    ): String {
        val json = kotlinx.serialization.json.Json
        val encodedIds = android.net.Uri.encode(json.encodeToString(ids))
        val encodedUris = android.net.Uri.encode(json.encodeToString(uris))
        val encodedTypes = android.net.Uri.encode(json.encodeToString(types))
        val encodedPrompts = android.net.Uri.encode(json.encodeToString(prompts))

        return "$STUDIO?rehydrateIds=$encodedIds&rehydrateUris=$encodedUris&rehydrateTypes=$encodedTypes&rehydratePrompts=$encodedPrompts"
    }
}
