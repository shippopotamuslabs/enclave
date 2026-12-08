package com.browntowndev.enclave.core.data.security

import com.browntowndev.enclave.core.data.local.ProfileFindingsDao
import com.browntowndev.enclave.core.data.local.ProfileFindingsEntity

/**
 * Encrypts profile finding content in the existing string column. Category stays plaintext so
 * category queries still match.
 */
class EncryptingProfileFindingsDao(
    private val delegate: ProfileFindingsDao,
    private val healer: SensitivePersistenceSelfHealer,
) : ProfileFindingsDao {
    override suspend fun insert(entity: ProfileFindingsEntity): Long {
        val encrypted = SensitiveEntityFieldEncryptors.encrypt(entity, healer)
        return delegate.insert(encrypted)
    }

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
        val encryptedContent = repairs.firstOrNull { it.ref.field == "content" }?.encryptedValue
        if (encryptedContent != null) {
            delegate.insert(raw.copy(content = encryptedContent))
        }
        return decrypted
    }
}
