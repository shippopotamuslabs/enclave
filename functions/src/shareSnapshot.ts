import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { CallableRequest, HttpsError, onCall } from 'firebase-functions/v2/https';
import { randomUUID } from 'node:crypto';
import { USER_CONTENT_SERVICE_ACCOUNT } from './coreFunctionsRuntime';
import { assertUserEntitled } from './entitlement/assertEntitled';
import { KmsEnvelopeClient } from './inference/byokKms';
import {
    decryptUserContent,
    encryptUserContent,
    sha3_256Hex,
    withUserDek,
} from './content/contentEnvelope';
import { createFirestoreUserDekStore, UserDekStore } from './content/userDekStore';
import { getDefaultUserContentKms } from './content/userContentKms';
import {
    recordRateLimitAttempt,
    requireGuardedCallerV2,
    SHARE_UPLOAD_RATE_LIMIT,
} from './security/callableGuard';
import {
    APP_DOMAIN,
    isValidShareId,
    MAX_SHARED_CHAT_MEDIA,
    SHARE_TTL_MS,
} from './sharedChatUpload';

/**
 * ENC-1378: server-side share snapshots (slice 4a of ENC-1365).
 * The server encrypts the payload and media with the owner's DEK and
 * stores v2 envelopes. Legacy client-encrypted shares stay untouched.
 */

export const MAX_SNAPSHOT_PAYLOAD_CHARS = 1_000_000;
export const MAX_SNAPSHOT_MEDIA_BYTES = 4 * 1024 * 1024;
export const MAX_SNAPSHOT_TOTAL_MEDIA_BYTES = 8 * 1024 * 1024;

const COLLECTION = 'shared_chats';

// Allowlist only: hostile types (text/html, image/svg+xml) must never reach
// the media route's Content-Type header. Compared lowercased.
const ALLOWED_MEDIA_MIME_TYPES = new Set([
    'image/png',
    'image/jpeg',
    'image/gif',
    'image/webp',
    'image/avif',
    'video/mp4',
    'video/webm',
    'audio/mpeg',
    'audio/wav',
    'audio/x-wav',
    'audio/ogg',
]);

type DecryptFailureStage = 'unwrap' | 'decrypt' | 'hash' | 'parse';

function warnDecryptFailure(
    shareId: string,
    ownerId: string,
    stage: DecryptFailureStage,
): void {
    logger.warn('share snapshot decrypt failed', { shareId, ownerId, stage });
}

// Linear scan, not a repeated-group regex: the V8 regex engine overflows
// its stack on multi-megabyte base64 strings (one frame per 4-char group).
function isStrictBase64(value: string): boolean {
    if (value.length === 0 || value.length % 4 !== 0) return false;
    let padding = 0;
    while (padding < value.length && value[value.length - 1 - padding] === '=') {
        padding += 1;
    }
    if (padding > 2) return false;
    const bodyEnd = value.length - padding;
    if (bodyEnd < 2) return false;
    for (let i = 0; i < bodyEnd; i += 1) {
        const c = value.charCodeAt(i);
        const valid =
            (c >= 65 && c <= 90) ||
            (c >= 97 && c <= 122) ||
            (c >= 48 && c <= 57) ||
            c === 43 ||
            c === 47;
        if (!valid) return false;
    }
    return true;
}

export interface ShareSnapshotMediaMeta {
    id: string;
    storagePath: string;
    mime: string;
}

export interface ShareSnapshotDoc {
    id: string;
    ownerId: string;
    status: 'ready';
    revoked: boolean;
    revokedAt?: number;
    createdAt: number;
    expiresAt: number;
    shareUrl: string;
    payloadEnvelope: string;
    payloadHashSha3Hex: string;
    media: ShareSnapshotMediaMeta[];
}

export interface ShareSnapshotRepository {
    reserveCreateSlot(uid: string, nowMs: number): Promise<void>;
    createReadyAtomic(document: ShareSnapshotDoc, nowMs: number): Promise<void>;
    getById(shareId: string): Promise<ShareSnapshotDoc | null>;
    revokeAtomic(shareId: string, uid: string, nowMs: number): Promise<void>;
}

export interface ShareSnapshotStorage {
    save(path: string, bytes: Buffer, contentType: string): Promise<void>;
    download(path: string): Promise<Buffer>;
    delete(path: string): Promise<void>;
}

interface ShareSnapshotBucket {
    file(path: string): {
        save(bytes: Buffer, options: { contentType: string }): Promise<unknown>;
        download(): Promise<[Buffer]>;
        delete(): Promise<unknown>;
    };
}

export function createShareSnapshotStorage(
    bucket: ShareSnapshotBucket,
): ShareSnapshotStorage {
    return {
        async save(path, bytes, contentType) {
            await bucket.file(path).save(bytes, { contentType });
        },
        async download(path) {
            const [bytes] = await bucket.file(path).download();
            return bytes;
        },
        async delete(path) {
            await bucket.file(path).delete();
        },
    };
}

export class InMemoryShareSnapshotRepository implements ShareSnapshotRepository {
    readonly docs = new Map<string, ShareSnapshotDoc>();
    private readonly rateLimits = new Map<string, number[]>();

    async reserveCreateSlot(uid: string, nowMs: number): Promise<void> {
        const updated = recordRateLimitAttempt(
            this.rateLimits.get(uid),
            SHARE_UPLOAD_RATE_LIMIT,
            nowMs,
        );
        this.rateLimits.set(uid, updated);
    }

    async createReadyAtomic(document: ShareSnapshotDoc, nowMs: number): Promise<void> {
        void nowMs;
        if (this.docs.has(document.id)) {
            throw new HttpsError('already-exists', 'A shared chat with this ID already exists.');
        }
        this.docs.set(document.id, { ...document, media: document.media.map((m) => ({ ...m })) });
    }

    async getById(shareId: string): Promise<ShareSnapshotDoc | null> {
        const doc = this.docs.get(shareId);
        return doc ? { ...doc, media: doc.media.map((m) => ({ ...m })) } : null;
    }

    async revokeAtomic(shareId: string, uid: string, nowMs: number): Promise<void> {
        const doc = this.docs.get(shareId);
        if (!doc) {
            throw new HttpsError('not-found', 'Shared chat not found.');
        }
        if (doc.ownerId !== uid) {
            throw new HttpsError('permission-denied', 'Cannot revoke another user\'s shared chat.');
        }
        if (!doc.revoked) {
            doc.revoked = true;
            doc.revokedAt = nowMs;
        }
    }
}

export function createFirestoreShareSnapshotRepository(
    firestore: admin.firestore.Firestore,
): ShareSnapshotRepository {
    const shareRef = (shareId: string) => firestore.collection(COLLECTION).doc(shareId);
    return {
        async reserveCreateSlot(uid, nowMs) {
            const rateLimitRef = firestore.collection('share_rate_limits').doc(uid);
            await firestore.runTransaction(async (tx) => {
                const rateLimitSnap = await tx.get(rateLimitRef);
                const updated = recordRateLimitAttempt(
                    rateLimitSnap.exists ? rateLimitSnap.data()?.recentTimestamps : undefined,
                    SHARE_UPLOAD_RATE_LIMIT,
                    nowMs,
                );
                tx.set(rateLimitRef, { recentTimestamps: updated, updatedAt: nowMs });
            });
        },
        async createReadyAtomic(document, nowMs) {
            void nowMs;
            await firestore.runTransaction(async (tx) => {
                const shareSnap = await tx.get(shareRef(document.id));
                if (shareSnap.exists) {
                    throw new HttpsError(
                        'already-exists',
                        'A shared chat with this ID already exists.',
                    );
                }
                tx.create(shareRef(document.id), { ...document });
            });
        },
        async getById(shareId) {
            const snap = await shareRef(shareId).get();
            return snap.exists ? (snap.data() as ShareSnapshotDoc) : null;
        },
        async revokeAtomic(shareId, uid, nowMs) {
            const ref = shareRef(shareId);
            await firestore.runTransaction(async (tx) => {
                const snap = await tx.get(ref);
                if (!snap.exists) {
                    throw new HttpsError('not-found', 'Shared chat not found.');
                }
                const doc = snap.data() as ShareSnapshotDoc;
                if (doc.ownerId !== uid) {
                    throw new HttpsError(
                        'permission-denied',
                        'Cannot revoke another user\'s shared chat.',
                    );
                }
                if (doc.revoked !== true) {
                    tx.update(ref, { revoked: true, revokedAt: nowMs });
                }
            });
        },
    };
}

export interface ShareSnapshotDeps {
    repository: ShareSnapshotRepository;
    dekStore: UserDekStore;
    kms: KmsEnvelopeClient;
    storage: ShareSnapshotStorage;
    assertEntitled: (uid: string) => Promise<void>;
    generateId: () => string;
    nowMs: () => number;
}

export type ShareSnapshotReadDeps = Pick<
    ShareSnapshotDeps,
    'dekStore' | 'kms' | 'storage' | 'nowMs'
>;

function invalidArgument(message: string): never {
    throw new HttpsError('invalid-argument', message);
}

interface ParsedMediaInput {
    mime: string;
    bytes: Buffer;
}

function parseCreateInput(data: unknown): { payloadJson: string; media: ParsedMediaInput[] } {
    if (!data || typeof data !== 'object' || Array.isArray(data)) {
        invalidArgument('Request payload must be an object.');
    }
    const { payloadJson, media } = data as { payloadJson?: unknown; media?: unknown };
    if (
        typeof payloadJson !== 'string' ||
        payloadJson.length < 1 ||
        payloadJson.length > MAX_SNAPSHOT_PAYLOAD_CHARS
    ) {
        invalidArgument('payloadJson must be a string of 1 to 1000000 characters.');
    }
    try {
        JSON.parse(payloadJson);
    } catch {
        invalidArgument('payloadJson must be valid JSON.');
    }
    if (media !== undefined && !Array.isArray(media)) {
        invalidArgument('media must be an array.');
    }
    const items = (media ?? []) as unknown[];
    if (items.length > MAX_SHARED_CHAT_MEDIA) {
        invalidArgument(`Too many media items (max ${MAX_SHARED_CHAT_MEDIA}).`);
    }
    let totalBytes = 0;
    const parsed = items.map((item, index) => {
        if (!item || typeof item !== 'object' || Array.isArray(item)) {
            invalidArgument(`media[${index}] must be an object.`);
        }
        const { mime, bytesB64 } = item as { mime?: unknown; bytesB64?: unknown };
        if (typeof mime !== 'string' || !ALLOWED_MEDIA_MIME_TYPES.has(mime.toLowerCase())) {
            invalidArgument(`media[${index}].mime is invalid.`);
        }
        if (typeof bytesB64 !== 'string' || !isStrictBase64(bytesB64)) {
            invalidArgument(`media[${index}].bytesB64 must be strict base64.`);
        }
        const bytes = Buffer.from(bytesB64, 'base64');
        if (bytes.length > MAX_SNAPSHOT_MEDIA_BYTES) {
            invalidArgument(`media[${index}] exceeds the 4 MiB per-item limit.`);
        }
        totalBytes += bytes.length;
        if (totalBytes > MAX_SNAPSHOT_TOTAL_MEDIA_BYTES) {
            invalidArgument('Total media size exceeds the 8 MiB limit.');
        }
        return { mime: mime.toLowerCase(), bytes };
    });
    return { payloadJson, media: parsed };
}

function newValidId(deps: ShareSnapshotDeps): string {
    const id = deps.generateId();
    if (!isValidShareId(id)) {
        throw new HttpsError('internal', 'Generated invalid shareId.');
    }
    return id;
}

// ENC-1379 fix1: the server assigns media ids positionally for wire
// media[i], so the payload's client ids must be rewritten to the server
// ids before encryption or the fetch-side zip cannot align them.
// Defensive: absent/non-array fields stay unchanged; shape surprises
// never throw (parseCreateInput already ensured valid JSON).
function rewritePayloadMediaIds(payloadJson: string, mediaIds: string[]): string {
    let parsed: unknown;
    try {
        parsed = JSON.parse(payloadJson);
    } catch {
        return payloadJson;
    }
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        return payloadJson;
    }
    const root = parsed as Record<string, unknown>;
    if (!Array.isArray(root.media)) {
        return payloadJson;
    }
    const idMap = new Map<string, string>();
    root.media.forEach((entry, index) => {
        if (
            entry &&
            typeof entry === 'object' &&
            !Array.isArray(entry) &&
            typeof (entry as { id?: unknown }).id === 'string' &&
            mediaIds[index] !== undefined
        ) {
            const clientId = (entry as { id: string }).id;
            idMap.set(clientId, mediaIds[index]);
            (entry as { id: string }).id = mediaIds[index];
        }
    });
    if (Array.isArray(root.messages)) {
        for (const message of root.messages) {
            if (!message || typeof message !== 'object' || Array.isArray(message)) {
                continue;
            }
            const record = message as Record<string, unknown>;
            for (const field of ['attachedImageMediaIds', 'generatedMediaIds']) {
                const refs = record[field];
                if (Array.isArray(refs)) {
                    record[field] = refs.map((ref) =>
                        typeof ref === 'string' && idMap.has(ref) ? idMap.get(ref) : ref,
                    );
                }
            }
        }
    }
    return JSON.stringify(root);
}

export async function handleCreateShareSnapshot(
    uid: string,
    data: unknown,
    deps: ShareSnapshotDeps,
): Promise<{ shareId: string; shareUrl: string }> {
    const { payloadJson, media } = parseCreateInput(data);
    const nowMs = deps.nowMs();
    // Reserve before any KMS/storage work so a failed create still costs
    // quota; that stops retry loops from free-riding past the limit.
    await deps.repository.reserveCreateSlot(uid, nowMs);
    const shareId = newValidId(deps);
    const mediaIds = media.map(() => newValidId(deps));
    const rewrittenPayloadJson = rewritePayloadMediaIds(payloadJson, mediaIds);
    const wrapped = await deps.dekStore.getWrappedDek(uid);
    if (!wrapped) {
        throw new HttpsError('failed-precondition', 'User is not enrolled for user content.');
    }
    const savedMediaPaths: string[] = [];
    try {
        const { envelope, contentHashSha3Hex, mediaMeta } = await withUserDek(
            deps.kms,
            wrapped,
            async (dek) => {
                const encrypted = encryptUserContent(
                    dek,
                    { uid, collection: COLLECTION, field: 'payload', entityId: shareId },
                    rewrittenPayloadJson,
                );
                const metas: ShareSnapshotMediaMeta[] = [];
                for (let i = 0; i < media.length; i += 1) {
                    const mediaId = mediaIds[i];
                    const storagePath = `shared_chat_media/${shareId}/${mediaId}`;
                    const mediaEnvelope = encryptUserContent(
                        dek,
                        { uid, collection: COLLECTION, field: 'media', entityId: mediaId },
                        media[i].bytes,
                    );
                    savedMediaPaths.push(storagePath);
                    await deps.storage.save(
                        storagePath,
                        Buffer.from(mediaEnvelope.envelope, 'utf8'),
                        'application/octet-stream',
                    );
                    metas.push({ id: mediaId, storagePath, mime: media[i].mime });
                }
                return { ...encrypted, mediaMeta: metas };
            },
        );
        const document: ShareSnapshotDoc = {
            id: shareId,
            ownerId: uid,
            status: 'ready',
            revoked: false,
            createdAt: nowMs,
            expiresAt: nowMs + SHARE_TTL_MS,
            shareUrl: `https://${APP_DOMAIN}/share/${shareId}`,
            payloadEnvelope: envelope,
            payloadHashSha3Hex: contentHashSha3Hex,
            media: mediaMeta,
        };
        await deps.repository.createReadyAtomic(document, nowMs);
        return { shareId, shareUrl: document.shareUrl };
    } catch (error) {
        for (const path of savedMediaPaths) {
            try {
                await deps.storage.delete(path);
            } catch {
                logger.warn('share snapshot media cleanup failed', { shareId });
            }
        }
        throw error;
    }
}

export async function handleRevokeShareSnapshot(
    uid: string,
    data: unknown,
    deps: ShareSnapshotDeps,
): Promise<{ shareId: string; revoked: true }> {
    if (!data || typeof data !== 'object' || Array.isArray(data)) {
        invalidArgument('Request payload must be an object.');
    }
    const shareId = (data as { shareId?: unknown }).shareId;
    if (!isValidShareId(shareId)) {
        invalidArgument('shareId must be a valid UUIDv4.');
    }
    await deps.repository.revokeAtomic(shareId, uid, deps.nowMs());
    return { shareId, revoked: true };
}

async function runGuarded<T>(
    req: CallableRequest<unknown>,
    deps: ShareSnapshotDeps,
    operation: (uid: string) => Promise<T>,
    requireEntitlement: boolean,
): Promise<T> {
    const uid = await requireGuardedCallerV2(req, {
        unauthenticatedMessage: 'User must be logged in to share chats.',
        ...(requireEntitlement
            ? { beforeRateLimit: (callerUid: string) => deps.assertEntitled(callerUid) }
            : {}),
    });
    return operation(uid);
}

export async function runCreateShareSnapshot(
    req: CallableRequest<unknown>,
    deps: ShareSnapshotDeps,
): Promise<{ shareId: string; shareUrl: string }> {
    return runGuarded(req, deps, (uid) => handleCreateShareSnapshot(uid, req.data, deps), true);
}

export async function runRevokeShareSnapshot(
    req: CallableRequest<unknown>,
    deps: ShareSnapshotDeps,
): Promise<{ shareId: string; revoked: true }> {
    // Revoke stays auth-only (no entitlement gate) so an owner can always
    // kill a share, even after entitlement lapses.
    return runGuarded(req, deps, (uid) => handleRevokeShareSnapshot(uid, req.data, deps), false);
}

export type ShareSnapshotDocRecord = Record<string, unknown>;

export function isShareSnapshotDoc(
    doc: ShareSnapshotDocRecord | null,
): doc is ShareSnapshotDocRecord & { payloadEnvelope: string } {
    return typeof doc?.payloadEnvelope === 'string' && doc.payloadEnvelope.length > 0;
}

interface LiveSnapshotDoc {
    ownerId: string;
    payloadEnvelope: string;
    createdAt: number;
    expiresAt: number;
}

function liveSnapshotDoc(
    doc: ShareSnapshotDocRecord,
    nowMs: number,
): LiveSnapshotDoc | null {
    // Fail closed: only a ready doc with a finite future expiry is live.
    if (doc.revoked === true || doc.status !== 'ready') return null;
    if (
        typeof doc.expiresAt !== 'number' ||
        !Number.isFinite(doc.expiresAt) ||
        doc.expiresAt <= nowMs
    ) {
        return null;
    }
    if (typeof doc.ownerId !== 'string' || doc.ownerId.length === 0) return null;
    if (typeof doc.payloadEnvelope !== 'string' || doc.payloadEnvelope.length === 0) return null;
    return {
        ownerId: doc.ownerId,
        payloadEnvelope: doc.payloadEnvelope,
        createdAt: typeof doc.createdAt === 'number' ? doc.createdAt : 0,
        expiresAt: doc.expiresAt,
    };
}

async function unwrapShareDek<T>(
    shareId: string,
    live: LiveSnapshotDoc,
    deps: ShareSnapshotReadDeps,
    fn: (dek: Buffer) => Promise<T | null> | T | null,
): Promise<T | null> {
    try {
        const wrapped = await deps.dekStore.getWrappedDek(live.ownerId);
        if (!wrapped) {
            warnDecryptFailure(shareId, live.ownerId, 'unwrap');
            return null;
        }
        return await withUserDek(deps.kms, wrapped, fn);
    } catch {
        warnDecryptFailure(shareId, live.ownerId, 'unwrap');
        return null;
    }
}

function decryptPayloadWithDek(
    shareId: string,
    live: LiveSnapshotDoc,
    doc: ShareSnapshotDocRecord,
    dek: Buffer,
): string | null {
    let plaintext: Buffer;
    try {
        plaintext = decryptUserContent(
            dek,
            { uid: live.ownerId, collection: COLLECTION, field: 'payload', entityId: shareId },
            live.payloadEnvelope,
        );
    } catch {
        warnDecryptFailure(shareId, live.ownerId, 'decrypt');
        return null;
    }
    const expectedHash = doc.payloadHashSha3Hex;
    if (
        typeof expectedHash === 'string' &&
        expectedHash.length > 0 &&
        sha3_256Hex(plaintext) !== expectedHash
    ) {
        warnDecryptFailure(shareId, live.ownerId, 'hash');
        return null;
    }
    return plaintext.toString('utf8');
}

/** Decrypts the v2 payload with the owner's DEK. Any failure returns null. */
export async function decryptShareSnapshotPayload(
    shareId: string,
    doc: ShareSnapshotDocRecord,
    deps: ShareSnapshotReadDeps,
): Promise<string | null> {
    const live = liveSnapshotDoc(doc, deps.nowMs());
    if (!live) return null;
    return unwrapShareDek(shareId, live, deps, (dek) =>
        decryptPayloadWithDek(shareId, live, doc, dek),
    );
}

function mediaEntry(
    doc: ShareSnapshotDocRecord,
    mediaId: string,
    shareId: string,
): { storagePath: string; mime: string } | null {
    if (!isValidShareId(mediaId)) return null;
    const expectedPath = `shared_chat_media/${shareId}/${mediaId}`;
    if (!Array.isArray(doc.media)) return null;
    for (const entry of doc.media) {
        if (!entry || typeof entry !== 'object') continue;
        const meta = entry as { id?: unknown; storagePath?: unknown; mime?: unknown };
        if (meta.id === mediaId && meta.storagePath === expectedPath) {
            return {
                storagePath: expectedPath,
                mime: typeof meta.mime === 'string' ? meta.mime : 'application/octet-stream',
            };
        }
    }
    return null;
}

async function decryptMediaWithDek(
    shareId: string,
    live: LiveSnapshotDoc,
    entry: { storagePath: string; mime: string },
    mediaId: string,
    dek: Buffer,
    deps: ShareSnapshotReadDeps,
): Promise<{ mime: string; bytes: Buffer } | null> {
    try {
        const envelope = (await deps.storage.download(entry.storagePath)).toString('utf8');
        const bytes = decryptUserContent(
            dek,
            { uid: live.ownerId, collection: COLLECTION, field: 'media', entityId: mediaId },
            envelope,
        );
        return { mime: entry.mime, bytes };
    } catch {
        warnDecryptFailure(shareId, live.ownerId, 'decrypt');
        return null;
    }
}

export async function decryptShareSnapshotMedia(
    shareId: string,
    doc: ShareSnapshotDocRecord,
    mediaId: string,
    deps: ShareSnapshotReadDeps,
): Promise<{ mime: string; bytes: Buffer } | null> {
    const live = liveSnapshotDoc(doc, deps.nowMs());
    const entry = live ? mediaEntry(doc, mediaId, shareId) : null;
    if (!live || !entry) return null;
    return unwrapShareDek(shareId, live, deps, (dek) =>
        decryptMediaWithDek(shareId, live, entry, mediaId, dek, deps),
    );
}

/**
 * JSON-mode contract (ENC-1378): GET /share/{shareId}?format=json on a
 * live v2 doc returns {payloadJson, media:[{id,mime,bytesB64}],
 * createdAt, expiresAt}. Revoked, expired, missing, legacy, or
 * undecryptable shares return 404 {error:'not_found'}.
 */
export async function loadShareSnapshotJson(
    shareId: string,
    doc: ShareSnapshotDocRecord,
    deps: ShareSnapshotReadDeps,
): Promise<{
    payloadJson: string;
    media: Array<{ id: string; mime: string; bytesB64: string }>;
    createdAt: number;
    expiresAt: number;
} | null> {
    const live = liveSnapshotDoc(doc, deps.nowMs());
    if (!live) return null;
    // One unwrap for the payload plus every media item.
    return unwrapShareDek(shareId, live, deps, async (dek) => {
        const payloadJson = decryptPayloadWithDek(shareId, live, doc, dek);
        if (payloadJson === null) return null;
        const media: Array<{ id: string; mime: string; bytesB64: string }> = [];
        const entries = Array.isArray(doc.media) ? doc.media : [];
        for (const entry of entries) {
            if (!entry || typeof entry !== 'object') return null;
            const mediaId = (entry as { id?: unknown }).id;
            if (typeof mediaId !== 'string') return null;
            const validated = mediaEntry(doc, mediaId, shareId);
            if (!validated) return null;
            const decrypted = await decryptMediaWithDek(
                shareId,
                live,
                validated,
                mediaId,
                dek,
                deps,
            );
            if (!decrypted) return null;
            media.push({
                id: mediaId,
                mime: decrypted.mime,
                bytesB64: decrypted.bytes.toString('base64'),
            });
        }
        return { payloadJson, media, createdAt: live.createdAt, expiresAt: live.expiresAt };
    });
}

function defaultShareSnapshotDeps(): ShareSnapshotDeps {
    const firestore = admin.firestore();
    return {
        repository: createFirestoreShareSnapshotRepository(firestore),
        dekStore: createFirestoreUserDekStore(firestore),
        kms: getDefaultUserContentKms(),
        storage: createShareSnapshotStorage(admin.storage().bucket()),
        assertEntitled: assertUserEntitled,
        generateId: () => randomUUID(),
        nowMs: () => Date.now(),
    };
}

export const shareSnapshotCallOptions = {
    region: 'us-central1',
    serviceAccount: USER_CONTENT_SERVICE_ACCOUNT,
};

export const createShareSnapshot = onCall<unknown>(shareSnapshotCallOptions, (req) =>
    runCreateShareSnapshot(req, defaultShareSnapshotDeps()),
);

export const revokeShareSnapshot = onCall<unknown>(shareSnapshotCallOptions, (req) =>
    runRevokeShareSnapshot(req, defaultShareSnapshotDeps()),
);

