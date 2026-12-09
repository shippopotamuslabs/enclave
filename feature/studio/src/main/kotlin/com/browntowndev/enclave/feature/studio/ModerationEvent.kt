package com.browntowndev.enclave.feature.studio

/**
 * One-shot moderation events consumed by [StudioScreen] to drive snackbars.
 * Emitted via `Channel<ModerationEvent>` from the ViewModel and coordinators.
 */
sealed interface ModerationEvent {
    /**
     * Media generation was blocked by moderation.
     *
     * @param prompt The prompt that was blocked.
     */
    data class Blocked(val prompt: String) : ModerationEvent
}
