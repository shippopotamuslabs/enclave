package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.component.sheet.TOS_TEXT
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import com.browntowndev.enclave.application.usecase.security.AdoptCloudVaultUseCase
import com.browntowndev.enclave.application.usecase.security.BootstrapCloudVaultFromLocalUseCase
import com.browntowndev.enclave.application.usecase.security.CreateVaultUseCase
import com.browntowndev.enclave.application.usecase.security.DetectVaultReconciliationStateUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsAuthUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class TosSheetTest {
    private val preferencesUseCases = FakeSettingsPreferencesUseCases()
    private val authUseCases = FakeSettingsAuthUseCases()
    private val errorHandler = FakeViewModelErrorHandler()
    private val detectVaultReconciliationStateUseCase = FakeDetectVaultReconciliationStateUseCase()
    private val adoptCloudVaultUseCase = FakeAdoptCloudVaultUseCase()
    private val bootstrapCloudVaultFromLocalUseCase = FakeBootstrapCloudVaultFromLocalUseCase()
    private val createVaultUseCase = FakeCreateVaultUseCase()
    private val cryptoManager = com.browntowndev.enclave.core.testing.FakeCryptoManagerPort()
    private val vaultMetadataPort = com.browntowndev.enclave.core.testing.FakeVaultMetadataPort()
    private val cloudSyncPort = com.browntowndev.enclave.core.testing.FakeCloudSyncPort()

    private lateinit var delegate: SettingsGeneralDelegate
    private lateinit var sheetVisibility: MutableStateFlow<SheetVisibilityState>

    @BeforeEach
    fun setup() {
        delegate =
            SettingsGeneralDelegate(
                preferencesUseCases = preferencesUseCases,
                authUseCases = authUseCases,
                errorHandler = errorHandler,
                detectVaultReconciliationStateUseCase = detectVaultReconciliationStateUseCase,
                adoptCloudVaultUseCase = adoptCloudVaultUseCase,
                bootstrapCloudVaultFromLocalUseCase = bootstrapCloudVaultFromLocalUseCase,
                createVaultUseCase = createVaultUseCase,
                unlockVaultFromStoredMetadataUseCase = FakeUnlockVaultFromStoredMetadataUseCase(),
                startCloudSyncListeningUseCase = FakeStartCloudSyncListeningUseCase(),
                vaultCryptoUseCase = com.browntowndev.enclave.application.usecase.security.VaultCryptoUseCase(cryptoManager),
                vaultMetadataUseCase = com.browntowndev.enclave.application.usecase.security.VaultMetadataUseCase(vaultMetadataPort),
                cloudSyncControlUseCase = com.browntowndev.enclave.application.usecase.sync.CloudSyncControlUseCase(cloudSyncPort),
            )
        sheetVisibility = MutableStateFlow(SheetVisibilityState())
    }

    // S1: TOS sheet opens when onShowTosSheet(true) is called
    @Test
    fun `S1 onShowTosSheet true sets tos visibility to true`() {
        delegate.onShowTosSheet(sheetVisibility, show = true)

        assertTrue(sheetVisibility.value.tos)
    }

    // S2: TOS sheet closes when onShowTosSheet(false) is called
    @Test
    fun `S2 onShowTosSheet false clears tos visibility`() {
        sheetVisibility.value = SheetVisibilityState(tos = true)

        delegate.onShowTosSheet(sheetVisibility, show = false)

        assertFalse(sheetVisibility.value.tos)
    }

    // S3: TOS sheet is not shown by default
    @Test
    fun `S3 SheetVisibilityState defaults tos to false`() {
        assertFalse(SheetVisibilityState().tos)
    }

    @Test
    fun `S3 SettingsHomeUiState defaults isTosSheetOpen to false`() {
        assertFalse(SettingsHomeUiState().isTosSheetOpen)
    }

    @Test
    fun `S3 SettingsUiState home defaults isTosSheetOpen to false`() {
        assertFalse(SettingsUiState().home.isTosSheetOpen)
    }

    // S4: TOS content contains required legal sections
    @Test
    fun `S4 TOS text contains as-is warranty disclaimer`() {
        assertTrue(TOS_TEXT.contains("as is", ignoreCase = true))
    }

    @Test
    fun `S4 TOS text contains limitation of liability section`() {
        assertTrue(TOS_TEXT.contains("limitation of liability", ignoreCase = true))
    }

    @Test
    fun `S4 TOS text contains age requirement of 18`() {
        assertTrue(TOS_TEXT.contains("18"))
    }

    @Test
    fun `S4 TOS text contains API key user responsibility`() {
        assertTrue(TOS_TEXT.contains("api key", ignoreCase = true))
    }

    @Test
    fun `S4 TOS text contains governing law section`() {
        assertTrue(TOS_TEXT.contains("governing law", ignoreCase = true))
    }

    @Test
    fun `S4 TOS text contains indemnification clause`() {
        assertTrue(TOS_TEXT.contains("indemnif", ignoreCase = true))
    }

    @Test
    fun `S4 TOS text contains acceptable use section`() {
        assertTrue(TOS_TEXT.contains("acceptable use", ignoreCase = true))
    }

    // ENC-356 slice D: privacy section states the encrypted/plaintext split plainly.
    @Test
    fun `ENC-356 TOS privacy names encrypted content and plain metadata`() {
        assertTrue(TOS_TEXT.contains("Plain metadata includes"))
        assertTrue(TOS_TEXT.contains("timestamps"))
        assertTrue(TOS_TEXT.contains("credential alias"))
        assertTrue(TOS_TEXT.contains("keyed fingerprint"))
        assertTrue(TOS_TEXT.contains("vault salt"))
        assertFalse(TOS_TEXT.contains("only ciphertext is ever stored remotely"))
        assertFalse(TOS_TEXT.contains("All user data"))
        assertFalse(TOS_TEXT.contains("zero-knowledge architecture", ignoreCase = true))
    }

    // M2: Mutation defense — SettingsHomeUiState isTosSheetOpen always defaults false
    @Test
    fun `M2 SettingsHomeUiState isTosSheetOpen always defaults to false`() {
        assertFalse(SettingsHomeUiState().isTosSheetOpen)
    }

    @Test
    fun `M2 SettingsUiState home isTosSheetOpen always defaults to false`() {
        assertFalse(SettingsUiState().home.isTosSheetOpen)
    }
}
