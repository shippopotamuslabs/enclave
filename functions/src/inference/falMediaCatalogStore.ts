import { Bucket } from '@google-cloud/storage';
import * as admin from 'firebase-admin';
import { randomUUID } from 'node:crypto';
import { isRecord } from './byokShared';
import type { FalModelDescriptor } from './falModelCatalog';

/**
 * ENC-1315: Persistence for the published Fal media catalog.
 *
 * Copies the ENC-1101 pricing store (`falPricingStore.ts`): immutable
 * versioned Cloud Storage blobs paired with a fenced Firestore build
 * lock (`buildToken`) so a slow or failed daily rebuild never
 * overwrites an active build's lock or an existing good blob. One
 * global published catalog shared by all tenants; no per-user copies.
 * The blob holds the exact `FalModelDescriptor` wire objects the live
 * `providedFalModelCatalog` handler serves today.
 */

export const MEDIA_CATALOG_META_COLLECTION = 'server_cache';
export const MEDIA_CATALOG_META_DOC_ID = 'fal_media_catalog_meta';
export const MEDIA_CATALOG_BLOB_PATH_PREFIX = 'server_cache/fal_media_catalog_';

export const MEDIA_CATALOG_BUILD_LOCK_STALE_MS = 10 * 60 * 1000;
export const MEDIA_CATALOG_BUILD_FAILURE_BACKOFF_MS = 5 * 60 * 1000;

export interface FalMediaCatalogBlob {
    builtAt: number;
    modelCount: number;
    models: FalModelDescriptor[];
}

export interface MediaCatalogMeta {
    builtAt: number;
    modelCount: number;
    blobPath: string;
    buildInProgress: boolean;
    buildStartedAt: number | null;
    buildToken: string | null;
    lastFailedAt: number | null;
}

export type MediaCatalogLockAcquireResult =
    | { kind: 'acquired'; token: string }
    | { kind: 'locked'; meta: MediaCatalogMeta };

export type MediaCatalogCommitResult =
    | { committed: true; previousBlobPath: string | null }
    | { committed: false };

export type MediaCatalogBlobReadResult =
    | { kind: 'ok'; blob: FalMediaCatalogBlob }
    | { kind: 'missing' }
    | { kind: 'corrupt'; reason: string; cause?: unknown };

export interface MediaCatalogMetaStore {
    read(): Promise<MediaCatalogMeta | undefined>;
    tryAcquireBuildLock(params: {
        nowMs: number;
        staleAfterMs: number;
        token?: string;
    }): Promise<MediaCatalogLockAcquireResult>;
    /** Commits metadata only if the caller still owns the active lock token. */
    commitBuild(params: {
        token: string;
        builtAt: number;
        modelCount: number;
        blobPath: string;
    }): Promise<MediaCatalogCommitResult>;
    /** Releases the lock only if the caller still owns the active lock token. */
    releaseBuildLock(token: string, failedAtMs?: number): Promise<boolean>;
}

export interface MediaCatalogBlobStore {
    read(path: string): Promise<MediaCatalogBlobReadResult>;
    write(path: string, blob: FalMediaCatalogBlob): Promise<number>;
    delete?(path: string): Promise<void>;
}

export function versionedMediaCatalogBlobPath(builtAt: number, token: string): string {
    return `${MEDIA_CATALOG_BLOB_PATH_PREFIX}${builtAt}_${token}.json`;
}

function finiteOrUndefined(value: unknown): number | undefined {
    return typeof value === 'number' && Number.isFinite(value) ? value : undefined;
}

function nonEmptyString(value: unknown): string | undefined {
    return typeof value === 'string' && value.trim().length > 0 ? value.trim() : undefined;
}

function parseMetaData(data: unknown): MediaCatalogMeta | undefined {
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

export function isMediaCatalogLockActive(
    meta: MediaCatalogMeta | undefined,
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

/** Light shape check for one published descriptor; malformed entries drop (crawl-skip semantics). */
function parsePublishedDescriptor(value: unknown): FalModelDescriptor | undefined {
    if (!isRecord(value) || !nonEmptyString(value.id)) {
        return undefined;
    }
    if (
        typeof value.isImageGenerationCapable !== 'boolean' ||
        typeof value.isVideoGenerationCapable !== 'boolean' ||
        typeof value.isAudioGenerationCapable !== 'boolean' ||
        !Array.isArray(value.tasks) ||
        !value.tasks.every((task) => typeof task === 'string') ||
        !isRecord(value.inputSchema) ||
        !isRecord(value.outputSchema) ||
        !Array.isArray(value.outputSchema.mediaUrlPaths)
    ) {
        return undefined;
    }
    return value as unknown as FalModelDescriptor;
}

export function createFirestoreMediaCatalogMetaStore(
    dbOrProvider: admin.firestore.Firestore | (() => admin.firestore.Firestore),
): MediaCatalogMetaStore {
    const getDb = () => (typeof dbOrProvider === 'function' ? dbOrProvider() : dbOrProvider);
    const docRef = () => getDb().collection(MEDIA_CATALOG_META_COLLECTION).doc(MEDIA_CATALOG_META_DOC_ID);

    return {
        async read(): Promise<MediaCatalogMeta | undefined> {
            const snap = await docRef().get();
            if (!snap.exists) {
                return undefined;
            }
            return parseMetaData(snap.data());
        },

        async tryAcquireBuildLock({ nowMs, staleAfterMs, token }): Promise<MediaCatalogLockAcquireResult> {
            const ref = docRef();
            const ownerToken = token ?? randomUUID();
            return getDb().runTransaction(async (tx) => {
                const snap = await tx.get(ref);
                const meta = snap.exists ? parseMetaData(snap.data()) : undefined;
                if (meta && isMediaCatalogLockActive(meta, nowMs, staleAfterMs)) {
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

        async commitBuild({ token, builtAt, modelCount, blobPath }): Promise<MediaCatalogCommitResult> {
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

export function createStorageMediaCatalogBlobStore(
    bucketOrProvider: Bucket | (() => Bucket),
): MediaCatalogBlobStore {
    const getBucket = () => (typeof bucketOrProvider === 'function' ? bucketOrProvider() : bucketOrProvider);
    return {
        async read(path: string): Promise<MediaCatalogBlobReadResult> {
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
            const models = parsed.models
                .map(parsePublishedDescriptor)
                .filter((model): model is FalModelDescriptor => model !== undefined);
            return {
                kind: 'ok',
                blob: {
                    builtAt: parsed.builtAt,
                    modelCount: models.length,
                    models,
                },
            };
        },

        async write(path: string, blob: FalMediaCatalogBlob): Promise<number> {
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
