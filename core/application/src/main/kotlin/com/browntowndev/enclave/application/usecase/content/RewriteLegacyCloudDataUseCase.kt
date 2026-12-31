package com.browntowndev.enclave.application.usecase.content

import com.browntowndev.enclave.application.port.auth.AuthManagerPort
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.application.port.content.LEGACY_REWRITE_OPERATION
import com.browntowndev.enclave.application.port.content.LegacyCloudDocRewritePort
import com.browntowndev.enclave.application.port.content.LegacyDocRewriteOutcome
import com.browntowndev.enclave.application.port.content.UserContentEnrollResult
import com.browntowndev.enclave.application.port.content.UserContentException
import com.browntowndev.enclave.application.port.content.UserContentPort
import com.browntowndev.enclave.application.port.content.encryptBlobToManifest
import com.browntowndev.enclave.application.port.content.isBlobManifest
import com.browntowndev.enclave.application.port.content.libraryBlobEntityId
import com.browntowndev.enclave.application.port.content.libraryPreviewEntityId
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.sync.LibraryBlobDownloadSyncPort
import com.browntowndev.enclave.application.port.sync.LibraryBlobUploadSyncPort
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobDownload
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.emitFailureOutcomeSafely
import com.browntowndev.enclave.application.telemetry.emitSuccessOutcomeSafely
import com.browntowndev.enclave.application.usecase.security.LocalDataOwner
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.typedSignalOperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Per-startup bound for the rewrite pass: at most this many Firestore docs
 * and this many library blobs convert in one run. Remaining legacy data
 * converts on the next startup (the pass is idempotent, and converted
 * docs/blobs are skipped by their v2 marker/manifest).
 */
const val LEGACY_REWRITE_MAX_DOCS_PER_RUN: Int = 1_000

const val LEGACY_REWRITE_MAX_BLOBS_PER_RUN: Int = 1_000

/**
 * Startup legacy rewrite (ENC-1389): after sign-in (and an idempotent
 * enroll, mirroring [ObserveUserContentEnrollUseCase]), converts cloud
 * data still in legacy device-key form to the ENC-1387/1388 forms:
 * Firestore docs through [LegacyCloudDocRewritePort] and legacy library
 * blobs by downloading the device-key Storage bytes, sealing them through
 * the chunked user-content endpoints, and recording the manifest through
 * the existing mark-uploaded path so metadata sync carries it. The legacy
 * Storage object is deliberately NOT deleted here: deletion is only safe
 * after the manifest metadata has synced, which is ENC-1390/storage-
 * lifecycle territory; orphaned legacy objects are harmless until then.
 *
 * Fail-open: enrollment failures, an account-switch owner mismatch, and
 * per-item failures are recorded through [Telemetry] with the bounded
 * [LEGACY_REWRITE_OPERATION] name and never block startup or sync;
 * undecryptable legacy items stay legacy and retry next startup.
 */
// ENC-943 (LongParameterList, 11 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
@Suppress("LongParameterList")
class RewriteLegacyCloudDataUseCase
    @Inject
    constructor(
        private val authManager: AuthManagerPort,
        private val userContentPort: UserContentPort,
        private val docRewritePort: LegacyCloudDocRewritePort,
        private val downloadSyncPort: LibraryBlobDownloadSyncPort,
        private val uploadSyncPort: LibraryBlobUploadSyncPort,
        private val cloudStoragePort: CloudStoragePort,
        private val cryptoManager: CryptoManagerPort,
        private val localDataOwner: LocalDataOwner,
        private val telemetry: Telemetry,
        private val clock: Clock,
    ) {
        private var rewriteAttemptedForUid: String? = null

        fun start(scope: CoroutineScope) {
            scope.launch {
                authManager.authState.collect { authState ->
                    when (authState) {
                        is AuthState.Authenticated -> onSignedIn(authState.user.uid)
                        AuthState.Unauthenticated -> rewriteAttemptedForUid = null
                        AuthState.Loading -> Unit
                        is AuthState.Error -> Unit
                    }
                }
            }
        }

        /** Runs one bounded rewrite pass for [uid] unless one already ran for that uid this sign-in. */
        internal suspend fun onSignedIn(uid: String) {
            if (rewriteAttemptedForUid == uid) return
            rewriteAndRecord(uid)
        }

        private suspend fun rewriteAndRecord(uid: String) {
            try {
                // ENC-1387 pattern: verify the signed-in uid against the
                // persisted local-data owner BEFORE any server encrypt side
                // effect. A mismatch aborts the pass with zero encrypt calls.
                if (localDataOwner.isAccountSwitch(uid)) {
                    emitFailure(OperationErrorType.AUTH_UNAUTHENTICATED)
                    return
                }
                // Enroll first (idempotent) so server encrypt side effects
                // below are authorized even if the enroll observer is slower.
                when (val enroll = userContentPort.enroll()) {
                    is UserContentEnrollResult.Enrolled -> Unit
                    is UserContentEnrollResult.Failed -> {
                        emitFailure(enroll.errorType)
                        return
                    }
                    UserContentEnrollResult.NotSignedIn -> return
                }
                // Mark attempted only after the owner check and enroll
                // pass: an enroll failure leaves the uid unmarked so the
                // next distinct sign-in emission retries the pass.
                rewriteAttemptedForUid = uid
                if (!isSessionValid(uid)) {
                    emitFailure(OperationErrorType.TRANSIENT_RETRY)
                    return
                }
                val docOutcome = docRewritePort.rewriteLegacyDocs(uid, LEGACY_REWRITE_MAX_DOCS_PER_RUN)
                if (!isSessionValid(uid)) {
                    emitFailure(docOutcome.firstFailureErrorType ?: OperationErrorType.TRANSIENT_RETRY)
                    return
                }
                val blobResult = rewriteLegacyBlobs(uid)
                emitRunOutcome(docOutcome, blobResult)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitFailure(errorTypeFor(e))
            }
        }

        private suspend fun emitRunOutcome(
            docOutcome: LegacyDocRewriteOutcome,
            blobResult: BlobRewriteResult,
        ) {
            val complete =
                docOutcome.failedDocs == 0 &&
                    docOutcome.firstFailureErrorType == null &&
                    !docOutcome.reachedCap &&
                    !blobResult.capConsumed &&
                    !blobResult.sessionAborted &&
                    blobResult.failures.isEmpty()
            if (complete) {
                telemetry.emitSuccessOutcomeSafely(
                    operationName = LEGACY_REWRITE_OPERATION,
                    isTerminal = false,
                    timestampMs = clock.currentTimeMillis(),
                    onFailure = {},
                )
            } else {
                // Cap/abort deferrals record as TRANSIENT_RETRY: the
                // EXPECTED type for resumable incomplete work (the
                // next startup pass retries), not a validation error.
                emitFailure(
                    docOutcome.firstFailureErrorType
                        ?: blobResult.failures.firstOrNull()?.let(::errorTypeFor)
                        ?: OperationErrorType.TRANSIENT_RETRY,
                )
            }
        }

        private data class BlobRewriteResult(
            val failures: List<Throwable>,
            val capConsumed: Boolean,
            val sessionAborted: Boolean,
        )

        private suspend fun rewriteLegacyBlobs(uid: String): BlobRewriteResult {
            // Candidate enumeration ignores local file presence (the
            // download port's legacy rows), so entities whose bytes already
            // landed locally still convert; pendingDownloads stays the
            // download path only.
            val candidates =
                downloadSyncPort
                    .legacyBlobCandidateRows()
                    .filter { it.hasLegacyBlobState }
            val pending = candidates.take(LEGACY_REWRITE_MAX_BLOBS_PER_RUN)
            val failures = mutableListOf<Throwable>()
            var sessionAborted = false
            for (item in pending) {
                if (!isSessionValid(uid)) {
                    sessionAborted = true
                    break
                }
                try {
                    rewriteOneBlobItem(uid, item)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures += e
                }
            }
            return BlobRewriteResult(
                failures = failures,
                capConsumed = candidates.size > LEGACY_REWRITE_MAX_BLOBS_PER_RUN,
                sessionAborted = sessionAborted,
            )
        }

        private suspend fun rewriteOneBlobItem(
            uid: String,
            item: PendingLibraryBlobDownload,
        ) {
            val primaryManifest =
                if (item.needsPrimaryBlob && !item.remoteUrl.isNullOrBlank()) {
                    val location = downloadSyncPort.primaryBlobLocation(uid, item.id, item.sourceKind)
                    val plaintext =
                        decryptLegacyBytes(cloudStoragePort.downloadBytes(location.path), location.aad)
                    userContentPort.encryptBlobToManifest(libraryBlobEntityId(item.id), plaintext).encode()
                } else {
                    null
                }
            if (!isSessionValid(uid)) return
            val previewManifest =
                if (item.needsPreviewBlob && !item.remotePreviewUrl.isNullOrBlank()) {
                    val location = downloadSyncPort.previewBlobLocation(uid, item.id)
                    val plaintext =
                        decryptLegacyBytes(cloudStoragePort.downloadBytes(location.path), location.aad)
                    userContentPort.encryptBlobToManifest(libraryPreviewEntityId(item.id), plaintext).encode()
                } else {
                    null
                }
            // Record the manifest(s) through the same mark-uploaded path the
            // upload sync uses, so pending metadata sync carries them. The
            // legacy Storage object stays (see class doc): no delete here.
            if (primaryManifest != null) {
                uploadSyncPort.markUploaded(item.id, primaryManifest, previewManifest)
            } else if (previewManifest != null) {
                uploadSyncPort.markPreviewUploaded(item.id, previewManifest)
            }
        }

        /**
         * The one remaining legacy device-key decrypt, rewrite seam only:
         * tries the bound cloud-blob AAD, then the pre-AAD null form, so
         * pre-AAD studio blobs convert too. Every other cloud path decrypts
         * bound-AAD only (ENC-1389 deleted the shared fallback helpers).
         */
        private fun decryptLegacyBytes(
            ciphertext: ByteArray,
            aad: ByteArray,
        ): ByteArray =
            cryptoManager
                .decryptBytes(ciphertext, aad)
                .recoverCatching { cryptoManager.decryptBytes(ciphertext, null).getOrThrow() }
                .getOrThrow()

        private fun isSessionValid(uid: String): Boolean =
            (authManager.authState.value as? AuthState.Authenticated)?.user?.uid == uid &&
                cryptoManager.isDeviceKeyAvailable()

        private suspend fun emitFailure(errorType: OperationErrorType) {
            telemetry.emitFailureOutcomeSafely(
                operationName = LEGACY_REWRITE_OPERATION,
                errorType = errorType,
                isTerminal = false,
                timestampMs = clock.currentTimeMillis(),
                onFailure = {},
            )
        }

        private fun errorTypeFor(throwable: Throwable): OperationErrorType =
            (throwable as? UserContentException)?.errorType
                ?: typedSignalOperationErrorType(throwable)
                ?: OperationErrorType.UNKNOWN
    }

private val PendingLibraryBlobDownload.hasLegacyBlobState: Boolean
    get() =
        (needsPrimaryBlob && !remoteUrl.isNullOrBlank() && !isBlobManifest(remoteUrl)) ||
            (needsPreviewBlob && !remotePreviewUrl.isNullOrBlank() && !isBlobManifest(remotePreviewUrl))
