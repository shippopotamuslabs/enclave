package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.core.logging.LoggingPort
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SensitivePersistenceSelfHealer
    @Inject
    constructor(
        private val localEncryption: LocalDataEncryptionService,
        private val loggingPort: LoggingPort,
    ) {
        fun repairString(
            ref: SensitiveFieldRef,
            entityId: String,
            value: String?,
            sourceSide: String = ref.boundary.name,
        ): SensitiveRepairResult {
            if (value == null) {
                return SensitiveRepairResult(value = null, action = SensitiveRepairAction.NONE)
            }
            if (localEncryption.isEncrypted(value)) {
                return SensitiveRepairResult(value = value, action = SensitiveRepairAction.NONE)
            }

            return if (localEncryption.isUnlocked()) {
                val aad = AadContext(ref.owner, ref.field, entityId).toBytes()
                val encrypted = localEncryption.encryptString(value, aad)
                val event = SensitiveRepairEvent(ref, SensitiveRepairAction.REPAIRED, entityId, sourceSide)
                logRepair(event)
                SensitiveRepairResult(value = encrypted, action = SensitiveRepairAction.REPAIRED, event = event)
            } else {
                val event = SensitiveRepairEvent(ref, SensitiveRepairAction.DEFERRED_LOCKED, entityId, sourceSide)
                logRepair(event)
                SensitiveRepairResult(value = value, action = SensitiveRepairAction.DEFERRED_LOCKED, event = event)
            }
        }

        fun requireEncrypted(
            ref: SensitiveFieldRef,
            entityId: String,
            value: String?,
            sourceSide: String = ref.boundary.name,
        ): String? {
            val repaired = repairString(ref = ref, entityId = entityId, value = value, sourceSide = sourceSide)
            if (repaired.action == SensitiveRepairAction.DEFERRED_LOCKED) {
                throw SensitivePersistenceLockedException("Vault locked")
            }
            return repaired.value
        }

        fun decryptForRead(
            ref: SensitiveFieldRef,
            entityId: String,
            value: String?,
            sourceSide: String = ref.boundary.name,
            readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
        ): String? =
            decryptForReadWithLegacyFallback(
                ref = ref,
                legacyRefs = emptyList(),
                entityId = entityId,
                value = value,
                sourceSide = sourceSide,
                readRepairs = readRepairs,
            )

        @Suppress("LongParameterList")
        fun decryptForReadWithLegacyFallback(
            ref: SensitiveFieldRef,
            legacyRefs: List<SensitiveFieldRef>,
            entityId: String,
            value: String?,
            sourceSide: String = ref.boundary.name,
            readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
        ): String? {
            if (value == null) return null
            if (!localEncryption.isEncrypted(value)) {
                return decryptPlaintextForRead(
                    ref = ref,
                    entityId = entityId,
                    value = value,
                    sourceSide = sourceSide,
                    readRepairs = readRepairs,
                )
            }
            return decryptStoredValueWithFallback(
                ref = ref,
                legacyRefs = legacyRefs,
                entityId = entityId,
                value = value,
                sourceSide = sourceSide,
                readRepairs = readRepairs,
            )
        }

        private fun decryptPlaintextForRead(
            ref: SensitiveFieldRef,
            entityId: String,
            value: String,
            sourceSide: String,
            readRepairs: MutableList<SensitiveRoomReadRepair>?,
        ): String? {
            val repaired = repairString(ref = ref, entityId = entityId, value = value, sourceSide = sourceSide)
            // A locked vault must not return stored plaintext. Writers already fail closed via
            // requireEncrypted; reads used to fall through to `return value` on DEFERRED_LOCKED.
            if (repaired.action == SensitiveRepairAction.DEFERRED_LOCKED) {
                throw SensitivePersistenceLockedException("Vault locked")
            }
            val encrypted = repaired.value
            if (repaired.action == SensitiveRepairAction.REPAIRED && encrypted != null && ref.boundary == PersistenceBoundary.ROOM) {
                readRepairs?.add(SensitiveRoomReadRepair(ref = ref, entityId = entityId, encryptedValue = encrypted))
                return decryptStoredValueWithFallback(
                    ref = ref,
                    legacyRefs = emptyList(),
                    entityId = entityId,
                    value = encrypted,
                    sourceSide = sourceSide,
                    readRepairs = null,
                )
            }
            return value
        }

        private sealed interface DecryptAttempt {
            data class Ok(
                val value: String,
            ) : DecryptAttempt

            data class Failed(
                val error: Exception,
                val isMalformed: Boolean,
            ) : DecryptAttempt
        }

        private fun tryDecryptWithAad(
            ref: SensitiveFieldRef,
            entityId: String,
            value: String,
        ): DecryptAttempt =
            try {
                val aad = AadContext(ref.owner, ref.field, entityId).toBytes()
                DecryptAttempt.Ok(localEncryption.decryptString(value, aad))
            } catch (e: IllegalStateException) {
                throw SensitivePersistenceLockedException("Vault locked").also { it.initCause(e) }
            } catch (e: MalformedEnvelopeException) {
                DecryptAttempt.Failed(e, isMalformed = true)
            } catch (e: Exception) {
                DecryptAttempt.Failed(e, isMalformed = false)
            }

        @Suppress("LongParameterList")
        private fun decryptStoredValueWithFallback(
            ref: SensitiveFieldRef,
            legacyRefs: List<SensitiveFieldRef>,
            entityId: String,
            value: String,
            sourceSide: String,
            readRepairs: MutableList<SensitiveRoomReadRepair>?,
        ): String? {
            val primaryAttempt = tryDecryptWithAad(ref, entityId, value)
            if (primaryAttempt is DecryptAttempt.Ok) return primaryAttempt.value

            for (legacyRef in legacyRefs) {
                val attempt = tryDecryptWithAad(legacyRef, entityId, value)
                if (attempt is DecryptAttempt.Ok) {
                    if (ref.boundary == PersistenceBoundary.ROOM && readRepairs != null && localEncryption.isUnlocked()) {
                        val reEncrypted = localEncryption.encryptString(attempt.value, AadContext(ref.owner, ref.field, entityId).toBytes())
                        readRepairs.add(SensitiveRoomReadRepair(ref = ref, entityId = entityId, encryptedValue = reEncrypted))
                    }
                    return attempt.value
                }
            }

            val failure = primaryAttempt as DecryptAttempt.Failed
            if (failure.isMalformed) {
                val event = SensitiveRepairEvent(ref, SensitiveRepairAction.REJECTED_MALFORMED_ENVELOPE, entityId, sourceSide)
                logRepair(event)
                loggingPort.error(TAG, "Malformed envelope for ${ref.owner}.${ref.field}", failure.error)
            } else {
                val event = SensitiveRepairEvent(ref, SensitiveRepairAction.REJECTED_INVALID_CIPHERTEXT, entityId, sourceSide)
                logRepair(event)
                loggingPort.error(TAG, "Sensitive persistence decrypt failed for ${ref.owner}.${ref.field}", failure.error)
            }
            return null
        }

        fun isEncrypted(value: String?): Boolean = value == null || localEncryption.isEncrypted(value)

        private fun logRepair(event: SensitiveRepairEvent) {
            loggingPort.warning(
                TAG,
                "Sensitive persistence self-heal owner=${event.ref.owner} field=${event.ref.field} " +
                    "boundary=${event.ref.boundary} entity=${event.entityId} source=${event.sourceSide} action=${event.action}",
            )
        }

        private companion object {
            const val TAG = "SensitiveSelfHeal"
        }
    }
