package com.browntowndev.enclave.domain.model.chat

/**
 * Represents a resolved image target for the image inspection tool.
 *
 * Contains the minimum data needed by the tool executor to
 * re-read the relevant image through the vision model.
 *
 * @property userMessageId The ID of the user message that carries the image.
 * @property imageUri The URI of the image to inspect.
 */
data class ResolvedImageTarget(
    val userMessageId: MessageId,
    val imageUris: List<String>,
)

/**
 * Selects the latest image-bearing user message for the current turn.
 *
 * Resolution rules: if [currentUserMessage] carries images it wins;
 * otherwise the newest USER message in [history] carrying images,
 * excluding [currentUserMessageId], wins by `createdAt` (null sorts
 * as 0, ties keep the first maximal entry in list order). Returns
 * null when no image-bearing message exists. Passing a null
 * [history] probes [currentUserMessage] only, so callers can defer
 * loading the chat history until the current message is known not
 * to bear images.
 *
 * @param currentUserMessage The current turn's user message, if loaded.
 * @param history The chat history to fall back to, or null to skip it.
 * @param currentUserMessageId The current turn's user message ID.
 * @return A [ResolvedImageTarget] or null if no image-bearing message exists.
 */
fun selectLatestImageBearingUserMessage(
    currentUserMessage: Message?,
    history: List<Message>?,
    currentUserMessageId: MessageId,
): ResolvedImageTarget? {
    if (currentUserMessage != null && currentUserMessage.content.imageUris.isNotEmpty()) {
        return ResolvedImageTarget(
            userMessageId = currentUserMessage.id,
            imageUris = currentUserMessage.content.imageUris,
        )
    }
    if (history == null) return null
    val latestImageMessage =
        history
            .filter { it.role == Role.USER && it.content.imageUris.isNotEmpty() && it.id != currentUserMessageId }
            .maxByOrNull { it.createdAt ?: 0L }
    return latestImageMessage?.let {
        ResolvedImageTarget(
            userMessageId = it.id,
            imageUris = it.content.imageUris,
        )
    }
}
