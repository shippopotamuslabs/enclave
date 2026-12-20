package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.download.DownloadCheckResult
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.application.port.repository.DeviceEnvironmentPort
import javax.inject.Inject

class ValidateDownloadConditionsUseCase
    @Inject
    constructor(
        private val deviceEnvironmentRepository: DeviceEnvironmentPort,
    ) {
        suspend operator fun invoke(
            missingModels: List<LocalModelAsset>,
            wifiOnly: Boolean,
        ): DownloadCheckResult {
            if (missingModels.isEmpty()) {
                return DownloadCheckResult(true, null, missingModels)
            }

            val isWifi = deviceEnvironmentRepository.isWifiConnected()

            if (wifiOnly && !isWifi) {
                return DownloadCheckResult(
                    false,
                    "WiFi-only mode enabled but not connected to WiFi",
                    missingModels,
                )
            }

            if (!deviceEnvironmentRepository.hasRequiredStorage(ModelConfig.REQUIRED_FREE_SPACE_BYTES)) {
                return DownloadCheckResult(
                    false,
                    "Insufficient storage space. Need at least 15 GB free.",
                    missingModels,
                )
            }

            return DownloadCheckResult(true, null, missingModels)
        }
    }
