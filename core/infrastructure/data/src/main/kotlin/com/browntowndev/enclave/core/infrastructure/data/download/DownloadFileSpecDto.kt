package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.model.download.DownloadFileSpec

/**
 * WorkManager wire shape for a [DownloadFileSpec].
 *
 * Owned by infrastructure: DownloadWorkScheduler encodes domain specs into
 * WorkManager inputData and ModelDownloadWorker decodes them back. This was
 * formerly a field-for-field copy of the domain model (ENC-942 dedupe); the
 * domain class is now `@Serializable` itself with identical field names,
 * order, and defaults, so payloads enqueued before an app update still
 * decode unchanged. The alias and mapping extensions below are retained so
 * existing call sites keep compiling unchanged.
 */
typealias DownloadFileSpecDto = DownloadFileSpec

fun DownloadFileSpec.toDto(): DownloadFileSpecDto = this

fun DownloadFileSpecDto.toDomain(): DownloadFileSpec = this
