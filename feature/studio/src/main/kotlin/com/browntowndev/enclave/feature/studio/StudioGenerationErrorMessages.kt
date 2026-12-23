package com.browntowndev.enclave.feature.studio

/**
 * Maps provider/queue technical failures into short copy for Studio snackbars.
 */
internal object StudioGenerationErrorMessages {
    private const val DEFAULT_MESSAGE = "Generation failed. Try again."

    fun toSnackbarMessage(raw: String?): String {
        if (raw.isNullOrBlank()) return DEFAULT_MESSAGE
        extractProviderMessage(raw)?.let { return mapProviderMessage(it) }
        return raw.truncateForSnackbar()
    }

    /**
     * Returns true when the raw generation error string originates from a provider-side
     * content-policy / sensitive-content block rather than a generic network or API failure.
     * Used to route moderation failures to a dedicated snackbar with a "GOT IT WRONG?" action.
     */
    fun isModerationError(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        extractProviderMessage(raw)?.let { return isModerationProviderMessage(it) }
        return isModerationProviderMessage(raw)
    }
}
