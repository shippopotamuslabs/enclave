package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.auth.AuthManagerPort
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.repository.ByokEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.ByokFalMediaEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.EnabledModelsPort
import com.browntowndev.enclave.application.port.repository.LocalEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.ProvidedMediaEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.ProvidedCatalogPort
import com.browntowndev.enclave.application.port.repository.ProvidedModelRoutingPort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.port.repository.ThemePreferencesPort
import com.browntowndev.enclave.application.port.repository.UiSelectionPort
import com.browntowndev.enclave.core.infrastructure.data.auth.FirebaseGoogleAuthManager
import com.browntowndev.enclave.application.port.billing.CheckoutSessionPort
import com.browntowndev.enclave.core.infrastructure.data.entitlement.EntitlementGraceStore
import com.browntowndev.enclave.core.infrastructure.data.entitlement.FirebaseCheckoutSessionPort
import com.browntowndev.enclave.core.infrastructure.data.entitlement.FirebaseEntitlementPort
import com.browntowndev.enclave.core.infrastructure.data.entitlement.SharedPreferencesEntitlementGraceStore
import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreDataSource
import com.browntowndev.enclave.core.infrastructure.data.repository.DataStoreByokEnabledModelsRepository
import com.browntowndev.enclave.core.infrastructure.data.repository.DataStoreByokFalMediaEnabledModelsRepository
import com.browntowndev.enclave.core.infrastructure.data.repository.DataStoreEnabledModelsRepository
import com.browntowndev.enclave.core.infrastructure.data.repository.DataStoreLocalEnabledModelsRepository
import com.browntowndev.enclave.core.infrastructure.data.repository.DataStoreProvidedMediaEnabledModelsRepository
import com.browntowndev.enclave.core.infrastructure.data.repository.DataStoreProvidedModelRoutingRepository
import com.browntowndev.enclave.core.infrastructure.data.repository.FirebaseProvidedCatalogPort
import com.browntowndev.enclave.core.infrastructure.data.repository.DataStoreThemePreferencesRepository
import com.browntowndev.enclave.core.infrastructure.data.repository.SettingsRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.UiSelectionRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Account, entitlement, settings, theme, and share bindings. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
// ENC-943 (TooManyFunctions, 12 functions): Hilt binding module: one bind per port in this cohesive account/settings group.; grouping rejected: splitting would scatter one DI provision site across modules.
@Suppress("TooManyFunctions")
abstract class DataAccountRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindAuthManager(impl: FirebaseGoogleAuthManager): AuthManagerPort

    @Binds
    @Singleton
    abstract fun bindEntitlementPort(impl: FirebaseEntitlementPort): EntitlementPort

    @Binds
    @Singleton
    abstract fun bindEntitlementGraceStore(
        impl: SharedPreferencesEntitlementGraceStore,
    ): EntitlementGraceStore

    @Binds
    @Singleton
    abstract fun bindCheckoutSessionPort(impl: FirebaseCheckoutSessionPort): CheckoutSessionPort

    @Binds
    @Singleton
    abstract fun bindCloudSyncPort(impl: FirestoreDataSource): CloudSyncPort

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsPort

    @Binds
    @Singleton
    abstract fun bindCleanupRepository(
        impl: com.browntowndev.enclave.core.infrastructure.data.repository.CleanupRepositoryImpl,
    ): com.browntowndev.enclave.application.port.repository.CleanupPort

    @Binds
    @Singleton
    abstract fun bindEnabledModelsRepository(impl: DataStoreEnabledModelsRepository): EnabledModelsPort

    @Binds
    @Singleton
    abstract fun bindByokEnabledModelsRepository(impl: DataStoreByokEnabledModelsRepository): ByokEnabledModelsPort

    @Binds
    @Singleton
    abstract fun bindLocalEnabledModelsRepository(impl: DataStoreLocalEnabledModelsRepository): LocalEnabledModelsPort

    @Binds
    @Singleton
    abstract fun bindByokFalMediaEnabledModelsRepository(
        impl: DataStoreByokFalMediaEnabledModelsRepository,
    ): ByokFalMediaEnabledModelsPort

    @Binds
    @Singleton
    abstract fun bindProvidedMediaEnabledModelsRepository(
        impl: DataStoreProvidedMediaEnabledModelsRepository,
    ): ProvidedMediaEnabledModelsPort

    @Binds
    @Singleton
    abstract fun bindProvidedModelRoutingRepository(
        impl: DataStoreProvidedModelRoutingRepository,
    ): ProvidedModelRoutingPort

    @Binds
    @Singleton
    abstract fun bindProvidedCatalogPort(
        impl: FirebaseProvidedCatalogPort,
    ): ProvidedCatalogPort

    @Binds
    @Singleton
    abstract fun bindThemePreferencesRepository(impl: DataStoreThemePreferencesRepository): ThemePreferencesPort

    @Binds
    @Singleton
    abstract fun bindUiSelectionRepository(impl: UiSelectionRepositoryImpl): UiSelectionPort

    @Binds
    @Singleton
    abstract fun bindShareRepository(
        impl: com.browntowndev.enclave.core.infrastructure.data.repository.FirestoreShareRepository,
    ): com.browntowndev.enclave.application.port.repository.SharePort
}
