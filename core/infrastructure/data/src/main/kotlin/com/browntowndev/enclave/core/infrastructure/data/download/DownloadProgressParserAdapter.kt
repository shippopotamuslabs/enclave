package com.browntowndev.enclave.core.infrastructure.data.download

import androidx.work.Data
import androidx.work.NetworkType
import androidx.work.WorkInfo
import com.browntowndev.enclave.core.infrastructure.data.repository.DownloadWorkRepository
import com.browntowndev.enclave.domain.model.download.DownloadProgressUpdate
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.application.port.download.DownloadProgressParserPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [DownloadProgressParserPort] backed by the WorkInfo parser (ENC-21).
 * Keeps the latest WorkInfo from the repository flow so callers parse
 * without ever seeing WorkManager types.
 */
@Singleton
class DownloadProgressParserAdapter @Inject constructor(
    repository: DownloadWorkRepository,
    private val parser: WorkProgressParser,
) : DownloadProgressParserPort {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var latestWorkInfo: WorkInfo? = null

    init {
        scope.launch {
            repository.observeDownloadProgress().collect { latestWorkInfo = it }
        }
    }

    override fun parseProgress(currentDownloads: List<FileProgress>): DownloadProgressUpdate? =
        latestWorkInfo?.let { parser.parse(it.toObservedDownloadWork(), currentDownloads) }
}

internal fun WorkInfo.toObservedDownloadWork(): ObservedDownloadWork {
    val requiresUnmetered =
        try {
            constraints.requiredNetworkType == NetworkType.UNMETERED
        } catch (_: Exception) {
            false
        }
    return ObservedDownloadWork(
        state =
            when (state) {
                WorkInfo.State.ENQUEUED -> ObservedDownloadState.ENQUEUED
                WorkInfo.State.RUNNING -> ObservedDownloadState.RUNNING
                WorkInfo.State.SUCCEEDED -> ObservedDownloadState.SUCCEEDED
                WorkInfo.State.FAILED -> ObservedDownloadState.FAILED
                WorkInfo.State.BLOCKED -> ObservedDownloadState.BLOCKED
                WorkInfo.State.CANCELLED -> ObservedDownloadState.CANCELLED
            },
        tags = tags,
        outputData = outputData.toDownloadProgressFields(),
        progress = progress.toDownloadProgressFields(),
        requiresUnmeteredNetwork = requiresUnmetered,
    )
}

internal fun Data.toDownloadProgressFields(): DownloadProgressFields {
    val builder = DownloadProgressFields.builder()
    keyValueMap.forEach { (key, value) ->
        when (value) {
            is String -> builder.putString(key, value)
            null -> builder.putString(key, null)
            is Int -> builder.putInt(key, value)
            is Long -> builder.putLong(key, value)
            is Float -> builder.putFloat(key, value)
            is Double -> builder.putDouble(key, value)
            is Array<*> ->
                builder.putStringArray(
                    key,
                    value.map { element -> element as? String }.toTypedArray(),
                )
            else -> Unit
        }
    }
    return builder.build()
}
