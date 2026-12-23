package com.browntowndev.enclave.core.infrastructure.data.download

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.download.DownloadWorkSchedulerPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.DownloadWorkRequest
import com.browntowndev.enclave.domain.model.download.ModelConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class DownloadWorkScheduler
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val workManager: WorkManager,
        private val loggingPort: LoggingPort,
    ) : DownloadWorkSchedulerPort {
        companion object {
            private const val TAG = "DownloadWorkScheduler"
            private const val MAX_WORK_DATA_BYTES = Data.MAX_DATA_BYTES
        }

        open override fun enqueue(request: DownloadWorkRequest) {
            if (request.isLocalOnly) {
                val storageConstraints =
                    Constraints
                        .Builder()
                        .setRequiresStorageNotLow(true)
                        .build()
                val finalizeRequest = buildFinalizeRequest(request, storageConstraints, localOnly = true)
                workManager
                    .beginUniqueWork(ModelConfig.WORK_TAG, ExistingWorkPolicy.REPLACE, finalizeRequest)
                    .enqueue()
                return
            }

            // Build network constraints
            val networkType = if (request.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            val constraints =
                Constraints
                    .Builder()
                    .setRequiredNetworkType(networkType)
                    .setRequiresStorageNotLow(true)
                    .build()

            // Serialize DownloadFileSpec list to JSON via its WorkManager DTO shape
            val downloadFilesJson = Json.encodeToString(request.files.map { it.toDto() })

            // Build download worker input — WorkManager rejects payloads over MAX_DATA_BYTES at enqueue time.
            val downloadInput =
                try {
                    workDataOf(
                        DownloadWorkKeys.KEY_SESSION_ID to request.sessionId,
                        DownloadWorkKeys.KEY_REQUEST_KIND to request.requestKind.name,
                        DownloadWorkKeys.KEY_DOWNLOAD_FILES to downloadFilesJson,
                        DownloadWorkKeys.KEY_TARGET_MODEL_ID to request.targetModelId?.value,
                    )
                } catch (e: IllegalArgumentException) {
                    loggingPort.error(
                        TAG,
                        "Download work payload exceeds $MAX_WORK_DATA_BYTES bytes for ${request.files.size} file specs",
                        e,
                    )
                    throw DownloadWorkPayloadTooLargeException(request.files.size, e)
                }

            // Build download worker request
            val downloadRequest =
                OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                    .setConstraints(constraints)
                    .setInputData(downloadInput)
                    .addTag(ModelConfig.WORK_TAG)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()

            val finalizeRequest = buildFinalizeRequest(request, constraints, localOnly = false)

            // Enqueue as a chained work sequence
            // The chain automatically passes output data from each worker to the next
            workManager
                .beginUniqueWork(ModelConfig.WORK_TAG, ExistingWorkPolicy.REPLACE, downloadRequest)
                .then(finalizeRequest)
                .enqueue()
        }

        private fun buildFinalizeRequest(
            request: DownloadWorkRequest,
            constraints: Constraints,
            localOnly: Boolean,
        ): OneTimeWorkRequest {
            // Static request metadata ensures the finalizer is self-sufficient and does not rely
            // solely on parent output merged by OverwritingInputMerger.
            val dataBuilder =
                Data
                    .Builder()
                    .putString(DownloadWorkKeys.KEY_SESSION_ID, request.sessionId)
                    .putString(DownloadWorkKeys.KEY_REQUEST_KIND, request.requestKind.name)
                    .putString(DownloadWorkKeys.KEY_TARGET_MODEL_ID, request.targetModelId?.value ?: "")
                    .putBoolean(DownloadWorkKeys.KEY_LOCAL_ONLY, localOnly)
            if (request.localInstallShas.isNotEmpty()) {
                dataBuilder.putString(
                    DownloadWorkKeys.KEY_LOCAL_INSTALL_SHAS,
                    Json.encodeToString(request.localInstallShas),
                )
            }
            return OneTimeWorkRequestBuilder<DownloadFinalizeWorker>()
                .setConstraints(constraints)
                .setInputData(dataBuilder.build())
                .addTag(ModelConfig.WORK_TAG)
                .build()
        }

        open override fun cancel() {
            workManager.cancelUniqueWork(ModelConfig.WORK_TAG)
        }

        open override suspend fun cleanupTempFiles() {
            withContext(Dispatchers.IO) {
                val modelsDir = File(context.getExternalFilesDir(null), ModelConfig.MODELS_DIR)
                modelsDir.listFiles()?.forEach { file ->
                    if (file.extension == "tmp" || file.name.endsWith(ModelConfig.TEMP_META_EXTENSION)) {
                        loggingPort.debug(TAG, "Deleting partial file: ${file.name}")
                        file.delete()
                    }
                }
            }
        }
    }
