package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.usecase.security.LocalDataOwner
import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreSensitiveFieldRepairer
import com.browntowndev.enclave.core.infrastructure.data.repository.SettingsRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.sync.SearchToolSettingsSyncQueue
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncExpectedFailureEmitter
import com.google.firebase.firestore.FirebaseFirestore
import java.util.concurrent.atomic.AtomicBoolean

// ENC-1433: sync dependency holder assembled by FirestoreDataSource wiring; each parameter is a collaborator the sync delegates read from it.
@Suppress("LongParameterList")
internal class FirestoreSyncDependencies(
    private val firestoreProvider: () -> FirebaseFirestore,
    val daos: FirestoreSyncDaos,
    val localEncryption: LocalDataEncryptionService,
    val sensitiveSelfHealer: SensitivePersistenceSelfHealer,
    val firestoreSensitiveFieldRepairer: FirestoreSensitiveFieldRepairer,
    val cryptoManager: CryptoManagerPort,
    val emitter: SyncExpectedFailureEmitter,
    val apiKeyManager: ApiKeyManager,
    val embeddingCoordinator: EmbeddingRegenerationCoordinator,
    val userIdProvider: () -> String?,
    val purgeInProgress: AtomicBoolean = AtomicBoolean(false),
    val searchToolSettingsSyncQueue: SearchToolSettingsSyncQueue? = null,
    val settingsRepository: SettingsRepositoryImpl? = null,
    val localDataOwner: LocalDataOwner,
) {
    // ENC-1433: secondary constructor mirrors the primary constructor list with a FirebaseFirestore instance instead of a provider lambda.
    @Suppress("LongParameterList")
    constructor(
        firestore: FirebaseFirestore,
        daos: FirestoreSyncDaos,
        localEncryption: LocalDataEncryptionService,
        sensitiveSelfHealer: SensitivePersistenceSelfHealer,
        firestoreSensitiveFieldRepairer: FirestoreSensitiveFieldRepairer,
        cryptoManager: CryptoManagerPort,
        emitter: SyncExpectedFailureEmitter,
        apiKeyManager: ApiKeyManager,
        embeddingCoordinator: EmbeddingRegenerationCoordinator,
        userIdProvider: () -> String?,
        purgeInProgress: AtomicBoolean = AtomicBoolean(false),
        searchToolSettingsSyncQueue: SearchToolSettingsSyncQueue? = null,
        settingsRepository: SettingsRepositoryImpl? = null,
        localDataOwner: LocalDataOwner,
    ) : this(
        firestoreProvider = { firestore },
        daos = daos,
        localEncryption = localEncryption,
        sensitiveSelfHealer = sensitiveSelfHealer,
        firestoreSensitiveFieldRepairer = firestoreSensitiveFieldRepairer,
        cryptoManager = cryptoManager,
        emitter = emitter,
        apiKeyManager = apiKeyManager,
        embeddingCoordinator = embeddingCoordinator,
        userIdProvider = userIdProvider,
        purgeInProgress = purgeInProgress,
        searchToolSettingsSyncQueue = searchToolSettingsSyncQueue,
        settingsRepository = settingsRepository,
        localDataOwner = localDataOwner,
    )

    val firestore: FirebaseFirestore
        get() = firestoreProvider()

    fun toContext(): FirestoreSyncContext =
        FirestoreSyncContext(
            firestoreProvider = firestoreProvider,
            daos = daos,
            localEncryption = localEncryption,
            sensitiveSelfHealer = sensitiveSelfHealer,
            firestoreSensitiveFieldRepairer = firestoreSensitiveFieldRepairer,
            cryptoManager = cryptoManager,
            emitter = emitter,
            apiKeyManager = apiKeyManager,
            embeddingCoordinator = embeddingCoordinator,
            userIdProvider = userIdProvider,
            purgeInProgress = purgeInProgress,
            searchToolSettingsSyncQueue = searchToolSettingsSyncQueue,
            settingsRepository = settingsRepository,
            localDataOwner = localDataOwner,
        )
}
