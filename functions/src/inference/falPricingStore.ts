import { Bucket } from '@google-cloud/storage';
import * as admin from 'firebase-admin';
import { randomUUID } from 'node:crypto';
import { isRecord } from './byokShared';

/**
 * ENC-1101: Persistence for the global live Fal pricing cache.
 *
 * Mirrors the ENC-1082 OpenRouter catalog store
 * (`openRouterCatalogStore.ts`): immutable versioned Cloud Storage
 * blobs paired with a fenced Firestore build lock (`buildToken`) so
 * slow or failed builds never overwrite an active build's lock or an
 * existing good blob. There is one global cache shared by all
 * tenants; no per-user copies.
 *
 * The meta shape mirrors `CatalogMeta` field for field; `modelCount`
 * here holds the priced-model count. The Remote Config freshness
 * floor is reused unchanged from the catalog cache (same parameter,
 * same parser and clamp) — see `providedFalPricing.ts`.
 */

export const PRICING_META_COLLECTION = 'server_cache';
export const PRICING_META_DOC_ID = 'fal_pricing_meta';
export const PRICING_BLOB_PATH_PREFIX = 'server_cache/fal_pricing_';

export const PRICING_BUILD_LOCK_STALE_MS = 10 * 60 * 1000;
export const PRICING_BUILD_FAILURE_BACKOFF_MS = 5 * 60 * 1000;

export type FalPricingKind = 'image' | 'video';

export interface FalPricingEntry {
    kind: FalPricingKind;
    /** Per-unit charge in integer micro-USD (1 USD = 1,000,000). */
    unitPriceMicroUsd: number;
    /** Billing unit as returned by Fal, normalized lowercase (e.g. `image`). */
    billingUnit: string;
    /** Currency as returned by Fal, normalized uppercase (e.g. `USD`). */
    currency: string;
}

export interface FalPricingBlob {
    builtAt: number;
    modelCount: number;
    entries: Record<string, FalPricingEntry>;
}

export interface PricingMeta {
    builtAt: number;
    modelCount: number;
    blobPath: string;
    buildInProgress: boolean;
    buildStartedAt: number | null;
    buildToken: string | null;
    lastFailedAt: number | null;
}

export type PricingLockAcquireResult =
    | { kind: 'acquired'; token: string }
    | { kind: 'fresh'; meta: PricingMeta }
    | { kind: 'locked'; meta: PricingMeta }
    | { kind: 'stale_meta'; meta: PricingMeta }
    | { kind: 'backoff'; meta: PricingMeta };

export type PricingCommitResult =
    | { committed: true; previousBlobPath: string | null }
    | { committed: false };

export type PricingBlobReadResult =
    | { kind: 'ok'; blob: FalPricingBlob }
    | { kind: 'missing' }
    | { kind: 'corrupt'; reason: string; cause?: unknown };

export interface PricingMetaStore {
    read(): Promise<PricingMeta | undefined>;
    tryAcquireBuildLock(params: {
        nowMs: number;
        staleAfterMs: number;
        minAgeMs?: number;
        failureBackoffMs?: number;
        expectedMissingBlobPath?: string;
        token?: string;
    }): Promise<PricingLockAcquireResult>;
    /** Commits metadata only if the caller still owns the active lock token. */
    commitBuild(params: {
        token: string;
        builtAt: number;
        modelCount: number;
        blobPath: string;
    }): Promise<PricingCommitResult>;
    /** Releases the lock only if the caller still owns the active lock token. */
    releaseBuildLock(token: string, failedAtMs?: number): Promise<boolean>;
}

export interface PricingBlobStore {
    read(path: string): Promise<PricingBlobReadResult>;
    write(path: string, blob: FalPricingBlob): Promise<number>;
    delete?(path: string): Promise<void>;
}

export function versionedPricingBlobPath(builtAt: number, token: string): string {
    return `${PRICING_BLOB_PATH_PREFIX}${builtAt}_${token}.json`;
}

function finiteOrUndefined(value: unknown): number | undefined {
    return typeof value === 'number' && Number.isFinite(value) ? value : undefined;
}

function nonEmptyString(value: unknown): string | undefined {
    return typeof value === 'string' && value.trim().length > 0 ? value.trim() : undefined;
}

function parseMetaData(data: unknown): PricingMeta | undefined {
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

export function isPricingLockActive(
    meta: PricingMeta | undefined,
    nowMs: number,
    staleAfterMs: number,
): boolean {
    return (
        meta !== undefined &&
        meta.buildInProgress &&
        meta.buildStartedAt !== null &&
        nowMs - meta.buildStartedAt < staleAfterMs
    );
}

function parsePricingEntry(value: unknown): FalPricingEntry | undefined {
    if (!isRecord(value)) {
        return undefined;
    }
    if (value.kind !== 'image' && value.kind !== 'video') {
        return undefined;
    }
    const unitPriceMicroUsd = value.unitPriceMicroUsd;
    if (
        typeof unitPriceMicroUsd !== 'number' ||
        !Number.isFinite(unitPriceMicroUsd) ||
        !Number.isInteger(unitPriceMicroUsd) ||
        unitPriceMicroUsd <= 0
    ) {
        return undefined;
    }
    const billingUnit = nonEmptyString(value.billingUnit)?.toLowerCase();
    const currency = nonEmptyString(value.currency)?.toUpperCase();
    if (!billingUnit || !currency || currency !== 'USD') {
        return undefined;
    }
    return { kind: value.kind, unitPriceMicroUsd, billingUnit, currency };
}

export function createFirestorePricingMetaStore(
    dbOrProvider: admin.firestore.Firestore | (() => admin.firestore.Firestore),
): PricingMetaStore {
    const getDb = () => (typeof dbOrProvider === 'function' ? dbOrProvider() : dbOrProvider);
    const docRef = () => getDb().collection(PRICING_META_COLLECTION).doc(PRICING_META_DOC_ID);

    return {
        async read(): Promise<PricingMeta | undefined> {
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
        }): Promise<PricingLockAcquireResult> {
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
                if (meta && isPricingLockActive(meta, nowMs, staleAfterMs)) {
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

        async commitBuild({ token, builtAt, modelCount, blobPath }): Promise<PricingCommitResult> {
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

export function createStoragePricingBlobStore(
    bucketOrProvider: Bucket | (() => Bucket),
): PricingBlobStore {
    const getBucket = () => (typeof bucketOrProvider === 'function' ? bucketOrProvider() : bucketOrProvider);
    return {
        async read(path: string): Promise<PricingBlobReadResult> {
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
                !isRecord(parsed.entries)
            ) {
                return { kind: 'corrupt', reason: 'invalid_shape' };
            }
            const entries: Record<string, FalPricingEntry> = {};
            for (const [endpointId, rawEntry] of Object.entries(parsed.entries)) {
                const entry = parsePricingEntry(rawEntry);
                if (entry) {
                    entries[endpointId] = entry;
                }
            }
            return {
                kind: 'ok',
                blob: {
                    builtAt: parsed.builtAt,
                    modelCount: Object.keys(entries).length,
                    entries,
                },
            };
        },

        async write(path: string, blob: FalPricingBlob): Promise<number> {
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

