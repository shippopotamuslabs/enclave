package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileAnalysisRunDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptingProfileCorpusDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptingProfileFindingsDao
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomRepairSink
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Profile DAO providers. Corpus and findings rows are sensitive, so their
 * providers wrap the raw DAOs in encrypting delegates.
 */
@Module
@InstallIn(SingletonComponent::class)
object DataProfileDaoModule {
    @Provides
    fun provideProfileCorpusDao(
        database: EnclaveDatabase,
        healer: SensitivePersistenceSelfHealer,
        readRepairApplier: SensitiveRoomRepairSink,
    ): ProfileCorpusDao = EncryptingProfileCorpusDao(database.profileCorpusDao(), healer, readRepairApplier)

    @Provides
    fun provideProfileFindingsDao(
        database: EnclaveDatabase,
        healer: SensitivePersistenceSelfHealer,
        readRepairApplier: SensitiveRoomRepairSink,
    ): ProfileFindingsDao = EncryptingProfileFindingsDao(database.profileFindingsDao(), healer, readRepairApplier)

    @Provides
    fun provideProfileAnalysisRunDao(database: EnclaveDatabase): ProfileAnalysisRunDao = database.profileAnalysisRunDao()
}
