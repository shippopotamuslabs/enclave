package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.cac.CacStateMigrations
import com.browntowndev.enclave.domain.model.cac.LivingPublishPlan
import com.browntowndev.enclave.domain.model.cac.PublishGateFailure

/** Staged candidate handed to the publish gate (ENC-1096). */
data class LivingPublishGateRequest(
    val htmlText: String,
    val savedStateJson: String? = null,
    val migrations: CacStateMigrations? = null,
    val existingCarriesStateOrSchema: Boolean = false,
    val manifestSchemaVersion: Int? = null,
    val manifestSchemaHash: String? = null,
)

/** Typed gate verdict (ENC-1096): publish plan, or every failure reason. */
sealed interface LivingPublishGateOutcome {
    data class Passed(
        val plan: LivingPublishPlan,
    ) : LivingPublishGateOutcome

    data class Failed(
        val reasons: List<PublishGateFailure>,
    ) : LivingPublishGateOutcome
}

/**
 * Publish gate for living-document edits (ENC-1096): pure static/state
 * checks decide in domain policy; the data implementation additionally
 * load-tests staged HTML in a headless WebView serving migrated state.
 * A failure means the live item and its saved state stay untouched.
 */
interface LivingPublishGatePort {
    suspend fun evaluate(request: LivingPublishGateRequest): LivingPublishGateOutcome
}
