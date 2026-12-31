package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.feature.chat.ChatToolDeps
import kotlinx.coroutines.CoroutineScope

/**
 * Optional feature-pack prompt actions for
 * [com.browntowndev.enclave.feature.chat.ChatViewModel] (ENC-1395). Pack state and
 * work live in the optional-pack coordinator from [ChatToolDeps].
 */
class ChatOptionalPackActions(
    private val toolDeps: ChatToolDeps,
    private val scope: CoroutineScope,
) {
    fun onDownloadOptionalPack() = toolDeps.optionalPackCoordinator.onDownload(scope)

    fun onDeclineOptionalPack() = toolDeps.optionalPackCoordinator.onDecline(scope)

    fun onRepairOptionalPack() = toolDeps.optionalPackCoordinator.onRepair(scope)

    fun onUnassignBrokenOptionalPack() = toolDeps.optionalPackCoordinator.onUnassign(scope)
}
