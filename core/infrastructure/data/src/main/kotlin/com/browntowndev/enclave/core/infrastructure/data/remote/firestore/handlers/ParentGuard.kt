package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome

/**
 * The one missing-parent guard for handlers whose entity has a Room foreign-key parent
 * (ENC-928 ApiModelConfig; ENC-1088 message children): when the parent row is absent
 * locally the doc can never be written, and letting Room throw would abort the surrounding
 * sync, so return a typed Skipped. Reconciliation re-scans in dependency order on a later
 * pass, so the doc gets another chance once its parent lands.
 *
 * The layer is deliberately per-handler: the event applier's DependencyGraph resolution
 * refuses events missing parent source docs and the reconciler contains FK violations on
 * its own path, but neither covers a parent absent from Firestore entirely or a doc
 * reaching upsertLocal via the listener path with no local parent (telemetry Crashlytics
 * f136fadfd82f1b62c4a8b15a2366f0ee). [parentExists] must include soft-deleted rows: they
 * exist physically and satisfy the FK. Returns null when the parent exists.
 */
internal fun missingParentSkip(
    parentExists: Boolean,
    entityKind: String,
    entityId: String,
    parentKind: String,
    parentId: String,
): UpsertLocalOutcome.Skipped? =
    if (parentExists) {
        null
    } else {
        UpsertLocalOutcome.Skipped("$entityKind $entityId references missing $parentKind $parentId")
    }
