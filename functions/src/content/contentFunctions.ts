import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { USER_CONTENT_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import { assertUserEntitled } from '../entitlement/assertEntitled';
import { KmsEnvelopeClient } from '../inference/byokKms';
import { parseRequestJson, runByokGate } from '../inference/byokShared';
import {
    CallableRateLimiter, enforceCallableRateLimit, INFERENCE_PROXY_RATE_LIMIT,
    recordCallableRateLimitAttempts,
} from '../security/callableGuard';
import {
    HttpProxyRequestLike, HttpProxyResponseLike, sendError, verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
import { isStrictBase64 } from '../security/strictBase64';
import { decryptUserContent, encryptUserContent, withUserDek } from './contentEnvelope';
import { ContentDocStore, createFirestoreContentDocStore } from './contentDocStore';
import { createFirestoreUserDekStore, enrollUserDek, UserDekStore } from './userDekStore';
import { getDefaultUserContentKms } from './userContentKms';

/**
 * ENC-1362: user-content HTTP handlers (enroll/encrypt/decrypt) + wiring.
 * Content functions gate on ID-token auth + entitlement + rate limit.
 */

// ENC-1387: exactly the collections the client Firestore-boundary mapping
// covers (StaticSensitiveFieldCatalog.firestoreFields). putField/getField are
// collection-generic, so whitelisting is the whole server change.
const CONTENT_COLLECTIONS = [
    'chats',
    'messages',
    'chat_summaries',
    'memories',
    'vision_analysis',
    'message_files',
    'web_search_sources',
    'message_transcript_segments',
    'api_model_configs',
    'local_model_configs',
    'tts_providers',
    'live_voice_providers',
    'media_providers',
    'api_credentials',
    'studio_albums',
    'studio_gallery',
    'documents',
    'library_item_states',
] as const;
type ContentCollection = (typeof CONTENT_COLLECTIONS)[number];

const ENTITY_ID_RE = /^[A-Za-z0-9_-]{1,128}$/;
const FIELD_RE = /^[a-z][A-Za-z0-9]{0,31}$/;
const MAX_PLAINTEXT_CHARS = 524288;
const DEFAULT_FIELD = 'body';
const MAX_BATCH_ITEMS = 100;
const MAX_BATCH_PLAINTEXT_CHARS = 1_000_000;
// 'blobs' is whitelisted for the chunk handlers only (ENC-1385). The batch
// handlers keep CONTENT_COLLECTIONS (extended in ENC-1387).
const CHUNK_COLLECTION = 'blobs';
const MAX_CHUNK_INDEX = 100_000;
const MAX_CHUNK_BYTES = 262_144;
const MAX_ENCRYPT_CHUNK_B64_CHARS = 349_528;
const MAX_DECRYPT_CHUNK_ENVELOPE_CHARS = 349_577;
// The gate charges one slot per request; batch handlers top up to one slot per item.
const CONTENT_RATE_LIMIT_POLICY = INFERENCE_PROXY_RATE_LIMIT;

function isContentCollection(value: unknown): value is ContentCollection {
    return typeof value === 'string' && (CONTENT_COLLECTIONS as readonly string[]).includes(value);
}

function isValidEntityId(value: unknown): value is string {
    return typeof value === 'string' && ENTITY_ID_RE.test(value);
}

function isValidField(value: unknown): value is string {
    // Reserved keys would clobber hash/timestamp siblings written beside the seal.
    return typeof value === 'string' && FIELD_RE.test(value) &&
        value !== 'contentUpdatedAtMs' && !value.endsWith('ContentHashSha3Hex');
}

export interface ContentFunctionsDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    dekStore: UserDekStore;
    docStore: ContentDocStore;
    kms: KmsEnvelopeClient;
    nowMs: () => number;
}

const GATE_MESSAGES = {
    unauthenticated: 'User must be logged in to use user content.',
    rateLimited: 'User content rate limit exceeded. Please try again later.',
};

/** POST check + gate + labeled 500 on body failure, shared by all handlers. */
async function runContentHandler(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ContentFunctionsDeps,
    logLabel: string,
    handler: (uid: string) => Promise<void>,
): Promise<void> {
    if (req.method !== 'POST') {
        sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
        return;
    }
    let uid: string | undefined;
    try {
        uid = await runByokGate(req, res, {
            verifyIdToken: deps.verifyIdToken,
            assertEntitled: deps.assertEntitled,
            rateLimiter: deps.rateLimiter,
            nowMs: deps.nowMs,
        }, GATE_MESSAGES, { rateLimitPolicy: CONTENT_RATE_LIMIT_POLICY });
    } catch {
        logger.error(logLabel + ' gate failed', { uid: 'unknown' });
        sendError(res, 500, 'internal', 'Internal error.');
        return;
    }
    if (uid === undefined) {
        return;
    }
    try {
        await handler(uid);
    } catch {
        logger.error(logLabel, { uid });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

/** Sends 409 not_enrolled and returns undefined when no wrapped DEK exists. */
async function requireWrapped(
    deps: ContentFunctionsDeps, uid: string, res: HttpProxyResponseLike,
): Promise<string | undefined> {
    const wrapped = await deps.dekStore.getWrappedDek(uid);
    if (!wrapped) {
        sendError(res, 409, 'not_enrolled', 'User content is not enrolled.');
    }
    return wrapped;
}

interface ContentTarget {
    collection: ContentCollection;
    entityId: string;
    field: string;
}

function parseTarget(body: Record<string, unknown> | undefined): ContentTarget | undefined {
    if (!body || !isContentCollection(body.collection) || !isValidEntityId(body.entityId)) {
        return undefined;
    }
    if (body.field !== undefined && !isValidField(body.field)) {
        return undefined;
    }
    return {
        collection: body.collection,
        entityId: body.entityId,
        field: typeof body.field === 'string' ? body.field : DEFAULT_FIELD,
    };
}

export async function handleUserContentEnroll(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ContentFunctionsDeps,
): Promise<void> {
    await runContentHandler(req, res, deps, 'user content: enrollment failed', async (uid) => {
        const { created } = await enrollUserDek(deps.dekStore, deps.kms, uid, deps.nowMs);
        res.status(200).json({ enrolled: true, created });
    });
}

export async function handleUserContentEncrypt(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ContentFunctionsDeps,
): Promise<void> {
    await runContentHandler(req, res, deps, 'user content: encrypt failed', async (uid) => {
        const body = parseRequestJson(req);
        const target = parseTarget(body);
        const plaintext = body?.plaintext;
        if (
            !target ||
            typeof plaintext !== 'string' ||
            plaintext.length === 0 ||
            plaintext.length > MAX_PLAINTEXT_CHARS
        ) {
            sendError(res, 400, 'invalid_request', 'Invalid user content encrypt request.');
            return;
        }
        const wrapped = await requireWrapped(deps, uid, res);
        if (!wrapped) return;
        const { collection, entityId, field } = target;
        const { envelope, contentHashSha3Hex } = await withUserDek(deps.kms, wrapped, (dek) =>
            encryptUserContent(dek, { uid, collection, field, entityId }, plaintext),
        );
        await deps.docStore.putField(
            uid, collection, entityId, field, envelope, contentHashSha3Hex, deps.nowMs(),
        );
        res.status(200).json({ collection, entityId, field, contentHashSha3Hex });
    });
}

export async function handleUserContentDecrypt(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ContentFunctionsDeps,
): Promise<void> {
    await runContentHandler(req, res, deps, 'user content: decrypt failed', async (uid) => {
        const target = parseTarget(parseRequestJson(req));
        if (!target) {
            sendError(res, 400, 'invalid_request', 'Invalid user content decrypt request.');
            return;
        }
        const { collection, entityId, field } = target;
        const stored = await deps.docStore.getField(uid, collection, entityId, field);
        if (!stored) {
            sendError(res, 404, 'content_not_found', 'User content not found.');
            return;
        }
        const wrapped = await requireWrapped(deps, uid, res);
        if (!wrapped) return;
        let stage: 'unwrap' | 'decrypt' = 'unwrap';
        let plaintext: string;
        try {
            plaintext = await withUserDek(deps.kms, wrapped, (dek) => {
                stage = 'decrypt';
                return decryptUserContent(dek, { uid, collection, field, entityId }, stored.envelope)
                    .toString('utf8');
            });
        } catch {
            if (stage === 'unwrap') {
                logger.error('user content: decrypt unwrap failed', { uid, collection, entityId, field });
                sendError(res, 500, 'internal', 'Internal error.');
            } else {
                logger.warn('user content: decrypt failed', { uid, collection, entityId, field });
                sendError(res, 400, 'decrypt_failed', 'User content decryption failed.');
            }
            return;
        }
        res.status(200).json({ plaintext });
    });
}

function asRecord(value: unknown): Record<string, unknown> | undefined {
    return typeof value === 'object' && value !== null && !Array.isArray(value)
        ? (value as Record<string, unknown>)
        : undefined;
}

type BatchEcho = { collection: string; entityId: string; field: string };

function echoTarget(item: Record<string, unknown> | undefined): BatchEcho {
    return {
        collection: isContentCollection(item?.collection) ? item.collection : '',
        entityId: isValidEntityId(item?.entityId) ? item.entityId : '',
        field: item?.field === undefined
            ? DEFAULT_FIELD
            : (isValidField(item.field) ? item.field : ''),
    };
}

/** Tops up the gate charge so total recorded attempts equal the item count. */
async function chargeBatchItems(
    deps: ContentFunctionsDeps,
    uid: string,
    res: HttpProxyResponseLike,
    itemCount: number,
): Promise<boolean> {
    if (itemCount <= 1) return true;
    try {
        if (deps.rateLimiter.recordAttempts) {
            await deps.rateLimiter.recordAttempts(
                uid, CONTENT_RATE_LIMIT_POLICY, itemCount - 1, deps.nowMs(),
            );
        } else {
            for (let i = 0; i < itemCount - 1; i += 1) {
                await deps.rateLimiter.assertAndRecord(
                    uid, CONTENT_RATE_LIMIT_POLICY, deps.nowMs(),
                );
            }
        }
    } catch (error) {
        if ((error as { code?: string })?.code === 'resource-exhausted') {
            sendError(res, 429, 'rate_limited', GATE_MESSAGES.rateLimited);
            return false;
        }
        throw error;
    }
    return true;
}

function errorNameAndCode(error: unknown): { errorName: string; errorCode: string } {
    const e = error as { name?: unknown; code?: unknown } | undefined;
    return {
        errorName: typeof e?.name === 'string' ? e.name : 'Error',
        errorCode: typeof e?.code === 'string' ? e.code : '',
    };
}

function logBatchFailures(uid: string, results: ReadonlyArray<{ ok: boolean; error?: string }>): void {
    const failureCounts: Record<string, number> = {};
    for (const r of results) {
        if (!r.ok && r.error) failureCounts[r.error] = (failureCounts[r.error] ?? 0) + 1;
    }
    if (Object.keys(failureCounts).length > 0) {
        logger.warn('user content: batch items failed', { uid, failureCounts });
    }
}

/** First failing per-item rule, in the single-item validation order. */
function batchTargetError(item: Record<string, unknown> | undefined): string {
    if (!item) return 'invalid_item';
    if (!isContentCollection(item.collection)) return 'invalid_collection';
    if (!isValidEntityId(item.entityId)) return 'invalid_entity_id';
    return 'invalid_field';
}

function batchItems(body: Record<string, unknown> | undefined): unknown[] | undefined {
    const items = body?.items;
    if (!Array.isArray(items) || items.length === 0 || items.length > MAX_BATCH_ITEMS) {
        return undefined;
    }
    return items;
}

/*
 * Client contract: per-item error codes.
 * Encrypt batch: invalid_item, invalid_collection, invalid_entity_id,
 * invalid_field, invalid_plaintext (empty or non-string), plaintext_too_large,
 * duplicate_target, encrypt_failed, store_failed.
 * Decrypt batch: invalid_item, invalid_collection, invalid_entity_id,
 * invalid_field, not_found, decrypt_failed, store_failed, batch_too_large.
 * Echo fields carry the validated collection/entityId/field, or '' when invalid.
 * Batch enrollment-first ordering is deliberate: whole-request caps and the
 * enrollment check run before per-item work, so an unenrolled caller learns
 * 409 not_enrolled instead of per-item detail, and no item is sealed early.
 */
type BatchEncryptResult =
    | (BatchEcho & { ok: true; contentHashSha3Hex: string })
    | (BatchEcho & { ok: false; error: string });

type BatchDecryptResult =
    | (BatchEcho & { ok: true; plaintext: string })
    | (BatchEcho & { ok: false; error: string });

export async function handleUserContentEncryptBatch(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ContentFunctionsDeps,
): Promise<void> {
    await runContentHandler(req, res, deps, 'user content: batch encrypt failed', async (uid) => {
        const body = parseRequestJson(req);
        const items = batchItems(body);
        let totalChars = 0;
        if (items) {
            for (const raw of items) {
                const plaintext = asRecord(raw)?.plaintext;
                if (typeof plaintext === 'string') totalChars += plaintext.length;
            }
        }
        if (!items || totalChars > MAX_BATCH_PLAINTEXT_CHARS) {
            sendError(res, 400, 'invalid_request', 'Invalid user content batch encrypt request.');
            return;
        }
        if (!(await chargeBatchItems(deps, uid, res, items.length))) return;
        const wrapped = await requireWrapped(deps, uid, res);
        if (!wrapped) return;
        const results: BatchEncryptResult[] = [];
        const seenTargets = new Set<string>();
        await withUserDek(deps.kms, wrapped, async (dek) => {
            for (const raw of items) {
                const item = asRecord(raw);
                const echo = echoTarget(item);
                const target = item ? parseTarget(item) : undefined;
                const plaintext = item?.plaintext;
                if (!target) {
                    results.push({ ...echo, ok: false, error: batchTargetError(item) });
                    continue;
                }
                const { collection, entityId, field } = target;
                const targetKey = `${collection}|${entityId}|${field}`;
                if (seenTargets.has(targetKey)) {
                    results.push({ ...echo, ok: false, error: 'duplicate_target' });
                    continue;
                }
                seenTargets.add(targetKey);
                if (typeof plaintext !== 'string' || plaintext.length === 0) {
                    results.push({ ...echo, ok: false, error: 'invalid_plaintext' });
                    continue;
                }
                if (plaintext.length > MAX_PLAINTEXT_CHARS) {
                    results.push({ ...echo, ok: false, error: 'plaintext_too_large' });
                    continue;
                }
                let sealed: ReturnType<typeof encryptUserContent>;
                try {
                    sealed = encryptUserContent(
                        dek, { uid, collection, field, entityId }, plaintext,
                    );
                } catch {
                    results.push({ ...echo, ok: false, error: 'encrypt_failed' });
                    continue;
                }
                try {
                    await deps.docStore.putField(
                        uid, collection, entityId, field,
                        sealed.envelope, sealed.contentHashSha3Hex, deps.nowMs(),
                    );
                } catch (error) {
                    logger.error('user content: batch encrypt store failed', {
                        uid, collection, entityId, field, stage: 'store',
                        ...errorNameAndCode(error),
                    });
                    results.push({ ...echo, ok: false, error: 'store_failed' });
                    continue;
                }
                results.push({ ...echo, ok: true, contentHashSha3Hex: sealed.contentHashSha3Hex });
            }
        });
        logBatchFailures(uid, results);
        res.status(200).json({ results });
    });
}

export async function handleUserContentDecryptBatch(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ContentFunctionsDeps,
): Promise<void> {
    await runContentHandler(req, res, deps, 'user content: batch decrypt failed', async (uid) => {
        const items = batchItems(parseRequestJson(req));
        if (!items) {
            sendError(res, 400, 'invalid_request', 'Invalid user content batch decrypt request.');
            return;
        }
        if (!(await chargeBatchItems(deps, uid, res, items.length))) return;
        const wrapped = await requireWrapped(deps, uid, res);
        if (!wrapped) return;
        const results: BatchDecryptResult[] = [];
        let returnedChars = 0;
        let outputCapExceeded = false;
        await withUserDek(deps.kms, wrapped, async (dek) => {
            for (const raw of items) {
                const item = asRecord(raw);
                const echo = echoTarget(item);
                const target = item ? parseTarget(item) : undefined;
                if (!target) {
                    results.push({ ...echo, ok: false, error: batchTargetError(item) });
                    continue;
                }
                const { collection, entityId, field } = target;
                let stored;
                try {
                    stored = await deps.docStore.getField(uid, collection, entityId, field);
                } catch {
                    results.push({ ...echo, ok: false, error: 'store_failed' });
                    continue;
                }
                if (!stored) {
                    results.push({ ...echo, ok: false, error: 'not_found' });
                    continue;
                }
                let plaintext: string;
                try {
                    plaintext = decryptUserContent(
                        dek, { uid, collection, field, entityId }, stored.envelope,
                    ).toString('utf8');
                } catch {
                    results.push({ ...echo, ok: false, error: 'decrypt_failed' });
                    continue;
                }
                returnedChars += plaintext.length;
                if (outputCapExceeded || returnedChars > MAX_BATCH_PLAINTEXT_CHARS) {
                    outputCapExceeded = true;
                    results.push({ ...echo, ok: false, error: 'batch_too_large' });
                    continue;
                }
                results.push({ ...echo, ok: true, plaintext });
            }
        });
        logBatchFailures(uid, results);
        res.status(200).json({ results });
    });
}

function parseChunkIndex(value: unknown): number | undefined {
    return typeof value === 'number' && Number.isInteger(value) &&
        value >= 0 && value <= MAX_CHUNK_INDEX
        ? value
        : undefined;
}

export async function handleUserContentEncryptChunk(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ContentFunctionsDeps,
): Promise<void> {
    await runContentHandler(req, res, deps, 'user content: chunk encrypt failed', async (uid) => {
        const body = parseRequestJson(req);
        const entityIdRaw = body?.entityId;
        const dataB64Raw = body?.dataB64;
        const index = parseChunkIndex(body?.index);
        if (typeof dataB64Raw === 'string' && dataB64Raw.length > MAX_ENCRYPT_CHUNK_B64_CHARS) {
            sendError(res, 400, 'invalid_request', 'Invalid user content chunk encrypt request.');
            return;
        }
        if (
            !body || body.collection !== CHUNK_COLLECTION ||
            !isValidEntityId(entityIdRaw) || index === undefined ||
            typeof dataB64Raw !== 'string' || !isStrictBase64(dataB64Raw)
        ) {
            sendError(res, 400, 'invalid_request', 'Invalid user content chunk encrypt request.');
            return;
        }
        const plaintextBytes = Buffer.from(dataB64Raw, 'base64');
        if (plaintextBytes.length < 1 || plaintextBytes.length > MAX_CHUNK_BYTES) {
            sendError(res, 400, 'invalid_request', 'Invalid user content chunk encrypt request.');
            return;
        }
        const wrapped = await requireWrapped(deps, uid, res);
        if (!wrapped) return;
        const field = `chunk:${index}`;
        const { envelope, chunkHashSha3Hex } = await withUserDek(deps.kms, wrapped, (dek) => {
            const sealed = encryptUserContent(
                dek, { uid, collection: CHUNK_COLLECTION, field, entityId: entityIdRaw }, plaintextBytes,
            );
            return { envelope: sealed.envelope, chunkHashSha3Hex: sealed.contentHashSha3Hex };
        });
        // ENC-1388 (stored chunk retention): retain the sealed chunk beside its
        // hash, mirroring single encrypt, so decrypt-by-index needs no
        // caller-held envelope in the manifest. A putField failure surfaces
        // through runContentHandler as a 500, exactly like single encrypt.
        await deps.docStore.putField(
            uid, CHUNK_COLLECTION, entityIdRaw, field, envelope, chunkHashSha3Hex, deps.nowMs(),
        );
        res.status(200).json({ envelope, chunkHashSha3Hex });
    });
}

export async function handleUserContentDecryptChunk(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ContentFunctionsDeps,
): Promise<void> {
    await runContentHandler(req, res, deps, 'user content: chunk decrypt failed', async (uid) => {
        const body = parseRequestJson(req);
        const entityIdRaw = body?.entityId;
        const envelopeRaw = body?.envelope;
        const index = parseChunkIndex(body?.index);
        if (typeof envelopeRaw === 'string' && envelopeRaw.length > MAX_DECRYPT_CHUNK_ENVELOPE_CHARS) {
            sendError(res, 400, 'invalid_request', 'Invalid user content chunk decrypt request.');
            return;
        }
        // Envelope is optional (ENC-1388 stored-chunk retention): absent or
        // empty means decrypt the server-retained chunk for this index. The
        // encoded-length pre-check above applies only to supplied envelopes.
        const suppliedEnvelope =
            typeof envelopeRaw === 'string' && envelopeRaw.length > 0 ? envelopeRaw : undefined;
        if (
            !body || body.collection !== CHUNK_COLLECTION ||
            !isValidEntityId(entityIdRaw) || index === undefined ||
            (envelopeRaw !== undefined && typeof envelopeRaw !== 'string')
        ) {
            sendError(res, 400, 'invalid_request', 'Invalid user content chunk decrypt request.');
            return;
        }
        const field = `chunk:${index}`;
        let effectiveEnvelope = suppliedEnvelope;
        if (effectiveEnvelope === undefined) {
            const stored = await deps.docStore.getField(uid, CHUNK_COLLECTION, entityIdRaw, field);
            if (!stored) {
                logger.warn('user content: chunk not found',
                    { uid, collection: CHUNK_COLLECTION, entityId: entityIdRaw, field });
                sendError(res, 404, 'chunk_not_found', 'User content chunk not found.');
                return;
            }
            effectiveEnvelope = stored.envelope;
        }
        const wrapped = await requireWrapped(deps, uid, res);
        if (!wrapped) return;
        let stage: 'unwrap' | 'decrypt' = 'unwrap';
        let dataB64: string;
        try {
            dataB64 = await withUserDek(deps.kms, wrapped, (dek) => {
                stage = 'decrypt';
                return decryptUserContent(
                    dek, { uid, collection: CHUNK_COLLECTION, field, entityId: entityIdRaw }, effectiveEnvelope,
                ).toString('base64');
            });
        } catch {
            if (stage === 'unwrap') {
                logger.error('user content: chunk decrypt unwrap failed',
                    { uid, collection: CHUNK_COLLECTION, entityId: entityIdRaw, field });
                sendError(res, 500, 'internal', 'Internal error.');
            } else {
                logger.warn('user content: chunk decrypt failed',
                    { uid, collection: CHUNK_COLLECTION, entityId: entityIdRaw, field });
                sendError(res, 400, 'decrypt_failed', 'User content chunk decryption failed.');
            }
            return;
        }
        res.status(200).json({ dataB64 });
    });
}

function defaultContentFunctionsDeps(): ContentFunctionsDeps {
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: assertUserEntitled,
        rateLimiter: {
            assertAndRecord: (uid, policy, nowMs) => enforceCallableRateLimit(uid, policy, nowMs),
            recordAttempts: (uid, policy, count, nowMs) =>
                recordCallableRateLimitAttempts(uid, policy, count, nowMs),
        },
        dekStore: createFirestoreUserDekStore(admin.firestore()),
        docStore: createFirestoreContentDocStore(admin.firestore()),
        kms: getDefaultUserContentKms(),
        nowMs: () => Date.now(),
    };
}

// ENC-1382: dedicated SA holds roles/datastore.user + roles/firebaseauth.viewer
// plus KMS cryptoKeyEncrypterDecrypter on user-content-key only.
export const contentFunctionOptions = {
    region: 'us-central1',
    invoker: 'public' as const,
    timeoutSeconds: 60,
    serviceAccount: USER_CONTENT_SERVICE_ACCOUNT,
};

/** Fixed options, fresh default deps per request. */
type ContentHandler = (
    req: HttpProxyRequestLike, res: HttpProxyResponseLike, deps: ContentFunctionsDeps,
) => Promise<void>;

function contentFunction(handler: ContentHandler) {
    return onRequest(contentFunctionOptions, async (req, res) => {
        await handler(
            req as unknown as HttpProxyRequestLike,
            res as unknown as HttpProxyResponseLike,
            defaultContentFunctionsDeps(),
        );
    });
}

export const userContentEnroll = contentFunction(handleUserContentEnroll);
export const userContentEncrypt = contentFunction(handleUserContentEncrypt);
export const userContentDecrypt = contentFunction(handleUserContentDecrypt);
export const userContentEncryptBatch = contentFunction(handleUserContentEncryptBatch);
export const userContentDecryptBatch = contentFunction(handleUserContentDecryptBatch);
export const userContentEncryptChunk = contentFunction(handleUserContentEncryptChunk);
export const userContentDecryptChunk = contentFunction(handleUserContentDecryptChunk);
