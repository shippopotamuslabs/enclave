package com.browntowndev.enclave.feature.onboarding.steps

/**
 * Typed FULL-flow timeline position (ENC-1376): each step renders the
 * shared wizard step bar with [filledCount] of [TOTAL_STEPS] segments
 * filled. Welcome precedes the timeline (0 filled); the RESTORED
 * single-page flow passes no step at all and renders no bar.
 */
enum class OnboardingTimelineStep(
    val filledCount: Int,
) {
    WELCOME(0),
    SIGN_IN(1),
    PLAN(2),
    MEDIA(3),
    COMPLETION(4),
    ;

    companion object {
        const val TOTAL_STEPS = 4
    }
}
