import { Bucket } from '@google-cloud/storage';
import * as admin from 'firebase-admin';
import { randomUUID } from 'node:crypto';
import { isRecord } from './byokShared';
import { readRemoteConfigDefaultValue } from './providedRoster';
import type { MergedCatalogBlob, MergedCatalogModel } from './openRouterCatalogBuilder';

/**
 * ENC-1082: Persistence adapters and Remote Config freshness-floor reader
 * for the global merged OpenRouter catalog day-cache.
 *
 * Uses immutable, versioned Cloud Storage blob paths paired with a
 * fenced Firestore build lock (`buildToken`) so slow or failed builds
 * never overwrite an active build's lock or an existing good blob.
 */

export const CATALOG_META_COLLECTION = 'server_cache';
export const CATALOG_META_DOC_ID = 'openrouter_catalog_meta';
export const CATALOG_BLOB_PATH_PREFIX = 'server_cache/openrouter_catalog_';

export const CATALOG_FRESHNESS_FLOOR_RC_PARAM = 'provided_catalog_freshness_floor_minutes';
export const DEFAULT_FRESHNESS_FLOOR_MINUTES = 30;
export const MIN_FRESHNESS_FLOOR_MINUTES = 15;
export const MAX_FRESHNESS_FLOOR_MINUTES = 30;
export const CATALOG_BUILD_LOCK_STALE_MS = 10 * 60 * 1000;
export const CATALOG_BUILD_FAILURE_BACKOFF_MS = 5 * 60 * 1000;
const FLOOR_CACHE_TTL_MS = 5 * 60 * 1000;

export function versionedCatalogBlobPath(builtAt: number, token: string): string {
    return `${CATALOG_BLOB_PATH_PREFIX}${builtAt}_${token}.json`;
}

export interface CatalogMeta {
    builtAt: number;
    modelCount: number;
    blobPath: string;
    buildInProgress: boolean;
    buildStartedAt: number | null;
    buildToken: string | null;
    lastFailedAt: number | null;
}

export type LockAcquireResult =
    | { kind: 'acquired'; token: string }
    | { kind: 'fresh'; meta: CatalogMeta }
    | { kind: 'locked'; meta: CatalogMeta }
    | { kind: 'stale_meta'; meta: CatalogMeta }
    | { kind: 'backoff'; meta: CatalogMeta };

export type CommitBuildResult =
    | { committed: true; previousBlobPath: string | null }
    | { committed: false };

export type CatalogBlobReadResult =
    | { kind: 'ok'; blob: MergedCatalogBlob }
    | { kind: 'missing' }
    | { kind: 'corrupt'; reason: string; cause?: unknown };

export interface CatalogMetaStore {
    read(): Promise<CatalogMeta | undefined>;
    tryAcquireBuildLock(params: {
        nowMs: number;
        staleAfterMs: number;
        minAgeMs?: number;
        failureBackoffMs?: number;
        expectedMissingBlobPath?: string;
        token?: string;
    }): Promise<LockAcquireResult>;
    /** Commits metadata only if the caller still owns the active lock token. */
    commitBuild(params: {
        token: string;
        builtAt: number;
        modelCount: number;
        blobPath: string;
    }): Promise<CommitBuildResult>;
    /** Releases the lock only if the caller still owns the active lock token. */
    releaseBuildLock(token: string, failedAtMs?: number): Promise<boolean>;
}

export interface CatalogBlobStore {
    read(path: string): Promise<CatalogBlobReadResult>;
    write(path: string, blob: MergedCatalogBlob): Promise<number>;
    delete?(path: string): Promise<void>;
}

function finiteOrUndefined(value: unknown): number | undefined {
    return typeof value === 'number' && Number.isFinite(value) ? value : undefined;
}

function nonEmptyString(value: unknown): string | undefined {
    return typeof value === 'string' && value.trim().length > 0 ? value.trim() : undefined;
}

function parseTrendingModelIds(raw: unknown): string[] | undefined {
    if (!Array.isArray(raw)) {
        return undefined;
    }
    const seen = new Set<string>();
    const result: string[] = [];
    for (const item of raw) {
        const id = nonEmptyString(item);
        if (id && !seen.has(id)) {
            seen.add(id);
            result.push(id);
        }
    }
    return result;
}

function parseMetaData(data: unknown): CatalogMeta | undefined {
    if (!isRecord(data)) {
        return undefined;
    }
    return {
        builtAt: finiteOrUndefined(data.builtAt) ?? 0,
        modelCount: finiteOrUndefined(data.modelCount) ?? 0,
        blobPath: nonEmptyString(data.blobPath) ?? '',
        buildInProgress: data.buildInProgress === true,
        buildStartedAt: finiteOrUndefined(data.buildStartedAt) ?? null,
        buildToken: nonEmptyString(data.buildToken) ?? null,
        lastFailedAt: finiteOrUndefined(data.lastFailedAt) ?? null,
    };
}

function isNotFoundError(error: unknown): boolean {
    if (!isRecord(error)) {
        return false;
    }
    return error.code === 404 || error.code === '404';
}

export function isLockActive(meta: CatalogMeta | undefined, nowMs: number, staleAfterMs: number): boolean {
    return (
        meta !== undefined &&
        meta.buildInProgress &&
        meta.buildStartedAt !== null &&
        nowMs - meta.buildStartedAt < staleAfterMs
    );
}

/**
 * Parses and clamps the Remote Config freshness floor (15..30 minutes).
 * Falls back to 30 minutes when absent or invalid.
 */
export function parseFreshnessFloorMinutes(raw: unknown): number {
    const parsed =
        typeof raw === 'string'
            ? Number.parseFloat(raw.trim())
            : typeof raw === 'number'
                ? raw
                : NaN;
    if (!Number.isFinite(parsed) || parsed <= 0) {
        return DEFAULT_FRESHNESS_FLOOR_MINUTES;
    }
    return Math.min(
        MAX_FRESHNESS_FLOOR_MINUTES,
        Math.max(MIN_FRESHNESS_FLOOR_MINUTES, Math.floor(parsed)),
    );
}

export function extractFreshnessFloorFromTemplate(template: unknown): number {
    return parseFreshnessFloorMinutes(
        readRemoteConfigDefaultValue(template, CATALOG_FRESHNESS_FLOOR_RC_PARAM),
    );
}

export function createRemoteConfigFreshnessFloorReader(
    fetchTemplate: () => Promise<unknown> = () => admin.remoteConfig().getTemplate(),
    nowMs: () => number = () => Date.now(),
    onFallback?: (error: unknown) => void,
): () => Promise<number> {
    let cached: { floorMs: number; expiresAtMs: number } | undefined;
    return async () => {
        const now = nowMs();
        if (cached && now < cached.expiresAtMs) {
            return cached.floorMs;
        }
        let minutes = DEFAULT_FRESHNESS_FLOOR_MINUTES;
        try {
            minutes = extractFreshnessFloorFromTemplate(await fetchTemplate());
        } catch (error) {
            onFallback?.(error);
        }
        const floorMs = minutes * 60 * 1000;
        cached = { floorMs, expiresAtMs: now + FLOOR_CACHE_TTL_MS };
        return floorMs;
    };
}

export function createFirestoreCatalogMetaStore(
    dbOrProvider: admin.firestore.Firestore | (() => admin.firestore.Firestore),
): CatalogMetaStore {
    const getDb = () => (typeof dbOrProvider === 'function' ? dbOrProvider() : dbOrProvider);
    const docRef = () => getDb().collection(CATALOG_META_COLLECTION).doc(CATALOG_META_DOC_ID);

    return {
        async read(): Promise<CatalogMeta | undefined> {
            const snap = await docRef().get();
            if (!snap.exists) {
                return undefined;
            }
            return parseMetaData(snap.data());
        },

        async tryAcquireBuildLock({
            nowMs,
            staleAfterMs,
            minAgeMs,
            failureBackoffMs,
            expectedMissingBlobPath,
            token,
        }): Promise<LockAcquireResult> {
            const ref = docRef();
            const ownerToken = token ?? randomUUID();
            return getDb().runTransaction(async (tx) => {
                const snap = await tx.get(ref);
                const meta = snap.exists ? parseMetaData(snap.data()) : undefined;
                if (
                    meta &&
                    expectedMissingBlobPath &&
                    meta.blobPath.length > 0 &&
                    meta.blobPath !== expectedMissingBlobPath
                ) {
                    return { kind: 'stale_meta', meta };
                }
                if (meta && minAgeMs !== undefined && meta.builtAt > 0 && nowMs - meta.builtAt < minAgeMs) {
                    return { kind: 'fresh', meta };
                }
                if (
                    meta &&
                    failureBackoffMs !== undefined &&
                    meta.lastFailedAt !== null &&
                    nowMs - meta.lastFailedAt < failureBackoffMs
                ) {
                    return { kind: 'backoff', meta };
                }
                if (meta && isLockActive(meta, nowMs, staleAfterMs)) {
                    return { kind: 'locked', meta };
                }
                tx.set(
                    ref,
                    {
                        buildInProgress: true,
                        buildStartedAt: nowMs,
                        buildToken: ownerToken,
                    },
                    { merge: true },
                );
                return { kind: 'acquired', token: ownerToken };
            });
        },

        async commitBuild({ token, builtAt, modelCount, blobPath }): Promise<CommitBuildResult> {
            const ref = docRef();
            return getDb().runTransaction(async (tx) => {
                const snap = await tx.get(ref);
                const meta = snap.exists ? parseMetaData(snap.data()) : undefined;
                if (!meta || !meta.buildInProgress || meta.buildToken !== token) {
                    return { committed: false };
                }
                const previousBlobPath = meta.blobPath.length > 0 ? meta.blobPath : null;
                tx.set(ref, {
                    builtAt,
                    modelCount,
                    blobPath,
                    buildInProgress: false,
                    buildStartedAt: null,
                    buildToken: null,
                    lastFailedAt: null,
                });
                return { committed: true, previousBlobPath };
            });
        },

        async releaseBuildLock(token: string, failedAtMs?: number): Promise<boolean> {
            const ref = docRef();
            return getDb().runTransaction(async (tx) => {
                const snap = await tx.get(ref);
                const meta = snap.exists ? parseMetaData(snap.data()) : undefined;
                if (!meta || !meta.buildInProgress || meta.buildToken !== token) {
                    return false;
                }
                tx.set(
                    ref,
                    {
                        buildInProgress: false,
                        buildStartedAt: null,
                        buildToken: null,
                        ...(failedAtMs !== undefined ? { lastFailedAt: failedAtMs } : {}),
                    },
                    { merge: true },
                );
                return true;
            });
        },
    };
}

export function createStorageCatalogBlobStore(
    bucketOrProvider: Bucket | (() => Bucket),
): CatalogBlobStore {
    const getBucket = () => (typeof bucketOrProvider === 'function' ? bucketOrProvider() : bucketOrProvider);
    return {
        async read(path: string): Promise<CatalogBlobReadResult> {
            let buf: Buffer;
            try {
                [buf] = await getBucket().file(path).download();
            } catch (error) {
                if (isNotFoundError(error)) {
                    return { kind: 'missing' };
                }
                throw error;
            }
            let parsed: unknown;
            try {
                parsed = JSON.parse(buf.toString('utf8'));
            } catch (error) {
                return { kind: 'corrupt', reason: 'invalid_json', cause: error };
            }
            if (
                !isRecord(parsed) ||
                typeof parsed.builtAt !== 'number' ||
                !Number.isFinite(parsed.builtAt) ||
                parsed.builtAt <= 0 ||
                !Array.isArray(parsed.models)
            ) {
                return { kind: 'corrupt', reason: 'invalid_shape' };
            }
            const trendingModelIds = parseTrendingModelIds(parsed.trendingModelIds);
            return {
                kind: 'ok',
                blob: {
                    builtAt: parsed.builtAt,
                    modelCount: finiteOrUndefined(parsed.modelCount) ?? parsed.models.length,
                    models: parsed.models as MergedCatalogModel[],
                    ...(trendingModelIds !== undefined ? { trendingModelIds } : {}),
                },
            };
        },

        async write(path: string, blob: MergedCatalogBlob): Promise<number> {
            const json = Buffer.from(JSON.stringify(blob), 'utf8');
            await getBucket().file(path).save(json, {
                contentType: 'application/json; charset=utf-8',
                resumable: false,
                metadata: { cacheControl: 'no-store' },
            });
            return json.byteLength;
        },

        async delete(path: string): Promise<void> {
            try {
                await getBucket().file(path).delete({ ignoreNotFound: true });
            } catch {
                // Best-effort cleanup of superseded versioned blobs.
            }
        },
    };
}
