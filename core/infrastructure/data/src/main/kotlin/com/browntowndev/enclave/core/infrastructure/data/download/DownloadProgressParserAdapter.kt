package com.browntowndev.enclave.core.infrastructure.data.download

import androidx.work.Data
import androidx.work.NetworkType
import androidx.work.WorkInfo
import com.browntowndev.enclave.application.port.download.DownloadProgressParserPort
import com.browntowndev.enclave.core.infrastructure.data.repository.DownloadWorkRepository
import com.browntowndev.enclave.domain.model.download.DownloadProgressUpdate
import com.browntowndev.enclave.domain.model.download.FileProgress
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [DownloadProgressParserPort] backed by the WorkInfo parser (ENC-21).
 *
 * Reads the current work synchronously at parse time (ENC-863). The
 * previous implementation collected the repository flow into an
 * asynchronously updated cache; the download screen triggers parsing
 * from its OWN collection of the same flow, so on the terminal FAILED
 * emission the cache could still hold the pre-failure RUNNING work.
 * Parsing that stale snapshot applied a DOWNLOADING update and, with
 * no further emission pending, the terminal failure never reached
 * the UI (screen frozen at full size). Querying the repository at
 * parse time observes the same DB state the caller's emission came
 * from, so the terminal update is always parsed.
 */
@Singleton
class DownloadProgressParserAdapter
    @Inject
    constructor(
        private val repository: DownloadWorkRepository,
        private val parser: WorkProgressParser,
    ) : DownloadProgressParserPort {
        override suspend fun parseProgress(currentDownloads: List<FileProgress>): DownloadProgressUpdate? =
            repository.getCurrentWorkInfo()?.let { parser.parse(it.toObservedDownloadWork(), currentDownloads) }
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
