package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsEntity

/**
 * Encrypts profile finding content in the existing string column. Category stays plaintext so
 * category queries still match.
 */
class EncryptingProfileFindingsDao(
    private val delegate: ProfileFindingsDao,
    private val healer: SensitivePersistenceSelfHealer,
    private val readRepairApplier: SensitiveRoomRepairSink,
) : ProfileFindingsDao {
    override suspend fun insert(entity: ProfileFindingsEntity): Long =
        delegate.insert(SensitiveEntityFieldEncryptors.encrypt(entity, healer))

    override suspend fun getById(id: String): ProfileFindingsEntity? = delegate.getById(id)?.let { decrypt(it) }

    override suspend fun getAll(runId: String): List<ProfileFindingsEntity> = delegate.getAll(runId).map { decrypt(it) }

    override suspend fun getByCategory(
        runId: String,
        category: String,
    ): List<ProfileFindingsEntity> = delegate.getByCategory(runId, category).map { decrypt(it) }

    override suspend fun deleteAll(runId: String) {
        delegate.deleteAll(runId)
    }

    private suspend fun decrypt(raw: ProfileFindingsEntity): ProfileFindingsEntity {
        val repairs = mutableListOf<SensitiveRoomReadRepair>()
        val decrypted = SensitiveEntityFieldEncryptors.decrypt(raw, healer, repairs)
        readRepairApplier.apply(repairs)
        return decrypted
    }
}
