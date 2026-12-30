import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { onSchedule } from 'firebase-functions/v2/scheduler';
import {
    FalCatalogFetchResult,
    FalModelDescriptor,
    falCatalogUpstreamCauseSnippet,
    fetchAllFalModelDescriptors,
    setPublishedFalCatalogReader,
} from './falModelCatalog';
import { FAL_API_KEY_SECRET } from './falMediaShared';
import {
    createFirestoreMediaCatalogMetaStore,
    createStorageMediaCatalogBlobStore,
    FalMediaCatalogBlob,
    MEDIA_CATALOG_BUILD_LOCK_STALE_MS,
    MediaCatalogBlobStore,
    MediaCatalogMetaStore,
    versionedMediaCatalogBlobPath,
} from './falMediaCatalogStore';
import { INFERENCE_PROXY_SERVICE_ACCOUNT } from './inferenceProxyContract';
import { secretValue } from './providedPipeline';

/**
 * ENC-1315: Published Provided Fal media catalog (D4).
 *
 * Copies the ENC-1101 pricing publish pattern (`providedFalPricing.ts`
 * + `falPricingStore.ts`) rather than the chat catalog pattern: both
 * publish from the same Fal crawl (`fetchAllFalModelDescriptors`
 * under the server `FAL_API_KEY`), on the same daily schedule and
 * service account. The chat pattern's Remote Config freshness floor
 * and manual refresh endpoint exist to bound a ~489-call fan-out
 * behind interactive reads; the media serve below instead falls back
 * to today's single-page live fetch on any blob miss, so it needs
 * neither. A stale blob (rebuild failed after it was built) keeps
 * serving with a warning — the same serve-stale-on-failure semantic
 * the pricing/chat services use after a failed build.
 *
 * The schedule rebuilds the catalog only; `providedFalModelCatalog`
 * serves the blob on its Provided branch and falls back live when
 * the blob is missing, corrupt, or empty. BYOK branches never read
 * this service.
 */

export type FalMediaCatalogRebuildResult =
    | { kind: 'ok'; builtAt: number; modelCount: number; skippedCount: number }
    | { kind: 'error'; status: number; reason: string; cause?: unknown };

export interface FalMediaCatalogServiceDeps {
    metaStore: MediaCatalogMetaStore;
    blobStore: MediaCatalogBlobStore;
    buildDescriptors: () => Promise<FalCatalogFetchResult>;
    nowMs: () => number;
    onBuildCommitted?: (info: { modelCount: number; skippedCount: number; blobBytes: number; blobPath: string; builtAt: number }) => void;
    onBlobCorruption?: (info: { path: string; reason: string; cause?: unknown }) => void;
}

export interface FalMediaCatalogService {
    /** Published descriptors, instance-cached keyed to meta.builtAt; `undefined` on missing/corrupt/empty blob. */
    readPublishedModels(): Promise<FalModelDescriptor[] | undefined>;
    /** Runs a single-flight rebuild unconditionally (used by the daily scheduler). */
    rebuildScheduled(): Promise<FalMediaCatalogRebuildResult>;
}

export function createFalMediaCatalogService(deps: FalMediaCatalogServiceDeps): FalMediaCatalogService {
    let memoryEntry: FalMediaCatalogBlob | undefined;

    const warnIfStale = (builtAt: number, lastFailedAt: number | null): void => {
        if (lastFailedAt !== null && lastFailedAt > builtAt) {
            logger.warn('fal media catalog: serving stale published blob after failed rebuild', {
                builtAt,
                lastFailedAt,
            });
        }
    };

    const runLockedBuild = async (token: string): Promise<FalMediaCatalogRebuildResult> => {
        try {
            const fetched = await deps.buildDescriptors();
            if (fetched.kind === 'error') {
                await deps.metaStore.releaseBuildLock(token, deps.nowMs());
                return { kind: 'error', status: fetched.status, reason: fetched.reason, cause: fetched.cause };
            }
            if (fetched.descriptors.length === 0) {
                await deps.metaStore.releaseBuildLock(token, deps.nowMs());
                return { kind: 'error', status: 502, reason: 'catalog_missing_schema' };
            }
            const builtAt = deps.nowMs();
            const blob: FalMediaCatalogBlob = {
                builtAt,
                modelCount: fetched.descriptors.length,
                models: fetched.descriptors,
            };
            const nextBlobPath = versionedMediaCatalogBlobPath(builtAt, token);
            const blobBytes = await deps.blobStore.write(nextBlobPath, blob);
            const commitResult = await deps.metaStore.commitBuild({
                token,
                builtAt,
                modelCount: blob.modelCount,
                blobPath: nextBlobPath,
            });
            if (!commitResult.committed) {
                await deps.blobStore.delete?.(nextBlobPath);
                return { kind: 'error', status: 409, reason: 'lock_lost' };
            }
            memoryEntry = blob;
            if (commitResult.previousBlobPath && commitResult.previousBlobPath !== nextBlobPath) {
                try {
                    await deps.blobStore.delete?.(commitResult.previousBlobPath);
                } catch {
                    // Superseded-blob cleanup is best-effort.
                }
            }
            try {
                deps.onBuildCommitted?.({
                    modelCount: blob.modelCount,
                    skippedCount: fetched.skippedCount,
                    blobBytes,
                    blobPath: nextBlobPath,
                    builtAt,
                });
            } catch {
                // Notification failure must not mask the committed build.
            }
            return { kind: 'ok', builtAt, modelCount: blob.modelCount, skippedCount: fetched.skippedCount };
        } catch (error) {
            try {
                await deps.metaStore.releaseBuildLock(token, deps.nowMs());
            } catch {
                // Keep the original build failure as the returned cause.
            }
            return { kind: 'error', status: 502, reason: 'build_threw', cause: error };
        }
    };

    return {
        async readPublishedModels(): Promise<FalModelDescriptor[] | undefined> {
            const meta = await deps.metaStore.read();
            if (!meta || meta.builtAt <= 0 || !meta.blobPath) {
                return undefined;
            }
            warnIfStale(meta.builtAt, meta.lastFailedAt);
            if (memoryEntry && memoryEntry.builtAt === meta.builtAt && memoryEntry.models.length > 0) {
                return memoryEntry.models;
            }
            const readResult = await deps.blobStore.read(meta.blobPath);
            if (readResult.kind === 'missing') {
                return undefined;
            }
            if (readResult.kind === 'corrupt') {
                deps.onBlobCorruption?.({ path: meta.blobPath, reason: readResult.reason, cause: readResult.cause });
                return undefined;
            }
            if (readResult.blob.builtAt !== meta.builtAt || readResult.blob.models.length === 0) {
                deps.onBlobCorruption?.({ path: meta.blobPath, reason: 'built_at_mismatch_or_empty' });
                return undefined;
            }
            memoryEntry = readResult.blob;
            return readResult.blob.models;
        },

        async rebuildScheduled(): Promise<FalMediaCatalogRebuildResult> {
            const lock = await deps.metaStore.tryAcquireBuildLock({
                nowMs: deps.nowMs(),
                staleAfterMs: MEDIA_CATALOG_BUILD_LOCK_STALE_MS,
            });
            if (lock.kind !== 'acquired') {
                return { kind: 'error', status: 409, reason: 'build_in_progress' };
            }
            return runLockedBuild(lock.token);
        },
    };
}

/** Failure cause snippet for the scheduled handler log, bounded like the pricing rebuild. */
function rebuildFailureCauseSnippet(cause: unknown): string | undefined {
    const upstreamSnippet = falCatalogUpstreamCauseSnippet(cause);
    if (upstreamSnippet !== undefined) {
        return upstreamSnippet;
    }
    if (cause instanceof Error && cause.message.length > 0) {
        return cause.message.slice(0, 1_000);
    }
    return undefined;
}

export async function handleRebuildFalMediaCatalog(
    service: Pick<FalMediaCatalogService, 'rebuildScheduled'>,
): Promise<void> {
    const result = await service.rebuildScheduled();
    if (result.kind === 'error') {
        if (result.reason === 'build_in_progress') {
            logger.info('fal media catalog scheduled build: skipped (already in progress)');
            return;
        }
        const causeSnippet = rebuildFailureCauseSnippet(result.cause);
        const message =
            `Fal media catalog rebuild failed (${result.reason}, status=${result.status}).` +
            (causeSnippet !== undefined ? ` Cause: ${causeSnippet}` : '');
        throw result.cause !== undefined
            ? Object.assign(new Error(message), { cause: result.cause })
            : new Error(message);
    }
}

let defaultService: FalMediaCatalogService | undefined;

/** Process-wide global published Fal media catalog service shared by serve and scheduler. */
export function getDefaultFalMediaCatalogService(): FalMediaCatalogService {
    defaultService ??= createFalMediaCatalogService({
        metaStore: createFirestoreMediaCatalogMetaStore(() => admin.firestore()),
        blobStore: createStorageMediaCatalogBlobStore(() => admin.storage().bucket()),
        buildDescriptors: () =>
            fetchAllFalModelDescriptors({
                upstreamFetch: fetch,
                apiKey: secretValue(FAL_API_KEY_SECRET),
            }),
        nowMs: () => Date.now(),
        onBuildCommitted: ({ modelCount, skippedCount, blobBytes, blobPath, builtAt }) => {
            logger.info('fal media catalog build complete', {
                modelCount,
                skippedCount,
                builtAt,
                blobBytes,
                blobPath,
            });
        },
        onBlobCorruption: ({ path, reason }) => {
            logger.warn('fal media catalog blob corrupt; falling back to live fetch', { path, reason });
        },
    });
    return defaultService;
}

// Register the published reader with the catalog handler at module
// load (the one-way wiring that keeps `falModelCatalog.ts` free of a
// static import cycle). The reader resolves the default service
// lazily per request, so registration never touches Admin SDK state.
setPublishedFalCatalogReader(() => getDefaultFalMediaCatalogService().readPublishedModels());

// 540s: same headroom as `rebuildFalPricing` — the rebuild crawls the
// full Fal catalog (600 pages of 10 at the API cap) with per-page
// retry backoff before it can commit.
export const rebuildFalMediaCatalogOptions = {
    schedule: 'every 24 hours',
    region: 'us-central1',
    serviceAccount: INFERENCE_PROXY_SERVICE_ACCOUNT,
    secrets: [FAL_API_KEY_SECRET],
    timeoutSeconds: 540,
    memory: '512MiB' as const,
};

export const rebuildFalMediaCatalog = onSchedule(
    rebuildFalMediaCatalogOptions,
    async () => {
        await handleRebuildFalMediaCatalog(getDefaultFalMediaCatalogService());
    },
);
