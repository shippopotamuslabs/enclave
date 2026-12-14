package com.browntowndev.enclave.application.usecase.share

import com.browntowndev.enclave.domain.exception.SubscriptionRequiredException
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException

/**
 * Typed kind of a share failure (ENC-275). Classification only: these
 * identifiers carry no user-facing copy. Presentation maps each kind to its
 * copy and reports it through the app-shell error handler.
 */
enum class ShareFailureKind {
    SUBSCRIPTION_REQUIRED,
    SIGN_IN_REQUIRED,
    MESSAGE_NOT_FOUND,
    NETWORK,
    GENERIC,
}

/**
 * Failure carried by [ShareChatUseCase] results. The exception message is the
 * kind identifier only, never user copy; [kind] is the classification and
 * [cause] is the original failure.
 */
class ShareFailureException(
    val kind: ShareFailureKind,
    cause: Throwable,
) : Exception(kind.name, cause)

/**
 * Classifies a share failure into its typed kind. Branch order and matching
 * rules are ported verbatim from the former copy-producing mapper; this
 * classifier decides *which* failure happened, never how to word it.
 */
internal object ShareFailureClassifier {
    fun kindFor(throwable: Throwable): ShareFailureKind {
        val errors = generateSequence(throwable) { it.cause }.toList()

        if (errors.any { it is SubscriptionRequiredException }) {
            return ShareFailureKind.SUBSCRIPTION_REQUIRED
        }

        val messages = errors.mapNotNull { it.message?.lowercase() }

        if (messages.any { it.contains("unauthenticated") || it.contains("must be logged in") }) {
            return ShareFailureKind.SIGN_IN_REQUIRED
        }

        if (messages.any { it.contains("assistant message not found") }) {
            return ShareFailureKind.MESSAGE_NOT_FOUND
        }

        if (errors.any { it is UpstreamProviderException }) {
            return ShareFailureKind.NETWORK
        }

        return ShareFailureKind.GENERIC
    }
}
