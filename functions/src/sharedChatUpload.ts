import * as functions from 'firebase-functions/v1';
import type * as admin from 'firebase-admin';

export const APP_DOMAIN = 'enclave-app.com';
export const MAX_SHARED_CHAT_MEDIA = 50;
export const SHARE_TTL_MS = 7 * 24 * 60 * 60 * 1000;
export const PENDING_SHARE_TTL_MS = 60 * 60 * 1000;
export const MAX_ENCRYPTED_PAYLOAD_LENGTH = 1_000_000;
export const MIN_IV_LENGTH = 16;
export const MAX_IV_LENGTH = 32;
export const MAX_SALT_LENGTH = 64;
export const SHARE_RATE_LIMIT_WINDOW_MS = 60 * 60 * 1000;
export const MAX_SHARES_PER_WINDOW = 20;

const UUID_V4_REGEX =
    /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const STANDARD_BASE64_REGEX =
    /^(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$/;
const MEDIA_FILENAME_REGEX = /^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$/;

export type ShareStatus = 'pending' | 'ready';

export interface UploadSharedChatRequest {
    shareId?: unknown;
    encryptedPayload?: unknown;
    iv?: unknown;
    salt?: unknown;
    mediaPaths?: unknown;
    encryptionVersion?: unknown;
}

export interface SharedChatDocument {
    id: string;
    ownerId: string;
    status?: ShareStatus;
    createdAt: number;
    expiresAt: number;
    shareUrl: string;
    encryptedPayload: string;
    iv: string;
    salt: string;
    mediaPaths: string[];
}

export interface SharedChatRepository {
    createPendingAtomic(document: SharedChatDocument, nowMs: number): Promise<void>;
    finalizeOrCreateAtomic(document: SharedChatDocument, nowMs: number): Promise<void>;
}

export function isValidShareId(value: unknown): value is string {
    return typeof value === 'string' && UUID_V4_REGEX.test(value);
}

function isStrictBase64(value: unknown, minLength: number, maxLength: number): value is string {
    return (
        typeof value === 'string' &&
        value.length >= minLength &&
        value.length <= maxLength &&
        value.length % 4 === 0 &&
        STANDARD_BASE64_REGEX.test(value)
    );
}

function pruneWindow(timestamps: unknown, nowMs: number): number[] {
    if (!Array.isArray(timestamps)) return [];
    return timestamps.filter(
        (ts): ts is number =>
            typeof ts === 'number' &&
            Number.isFinite(ts) &&
            ts <= nowMs + 60_000 &&
            nowMs - ts < SHARE_RATE_LIMIT_WINDOW_MS,
    );
}

export class InMemorySharedChatRepository implements SharedChatRepository {
    private readonly docs = new Map<string, SharedChatDocument>();
    private readonly rateLimits = new Map<string, number[]>();

    get saved(): SharedChatDocument[] {
        return Array.from(this.docs.values());
    }

    getById(shareId: string): SharedChatDocument | undefined {
        const doc = this.docs.get(shareId);
        return doc ? { ...doc, mediaPaths: [...doc.mediaPaths] } : undefined;
    }

    private assertAndRecordRateLimit(ownerId: string, nowMs: number): void {
        const recent = pruneWindow(this.rateLimits.get(ownerId), nowMs);
        if (recent.length >= MAX_SHARES_PER_WINDOW) {
            throw new functions.https.HttpsError(
                'resource-exhausted',
                'Share rate limit exceeded. Please try again later.',
            );
        }
        this.rateLimits.set(ownerId, [...recent, nowMs]);
    }

    async createPendingAtomic(document: SharedChatDocument, nowMs: number): Promise<void> {
        if (this.docs.has(document.id)) {
            throw new functions.https.HttpsError(
                'already-exists',
                'A shared chat with this ID already exists.',
            );
        }
        this.assertAndRecordRateLimit(document.ownerId, nowMs);
        this.docs.set(document.id, {
            ...document,
            status: 'pending',
            mediaPaths: [...document.mediaPaths],
        });
    }

    async finalizeOrCreateAtomic(document: SharedChatDocument, nowMs: number): Promise<void> {
        const existing = this.docs.get(document.id);
        if (existing) {
            if (existing.ownerId !== document.ownerId) {
                throw new functions.https.HttpsError(
                    'permission-denied',
                    'Cannot modify another user\'s shared chat.',
                );
            }
            if (existing.status !== 'pending') {
                throw new functions.https.HttpsError(
                    'already-exists',
                    'A shared chat with this ID already exists.',
                );
            }
            if (existing.expiresAt <= nowMs) {
                throw new functions.https.HttpsError(
                    'deadline-exceeded',
                    'Shared chat upload session expired.',
                );
            }
            this.docs.set(document.id, {
                ...document,
                createdAt: existing.createdAt,
                status: 'ready',
                mediaPaths: [...document.mediaPaths],
            });
            return;
        }

        if (document.mediaPaths.length > 0) {
            throw new functions.https.HttpsError(
                'failed-precondition',
                'Must initialize upload session before uploading media.',
            );
        }
        this.assertAndRecordRateLimit(document.ownerId, nowMs);
        this.docs.set(document.id, {
            ...document,
            status: 'ready',
            mediaPaths: [...document.mediaPaths],
        });
    }
}

export function createFirestoreSharedChatRepository(
    firestore: admin.firestore.Firestore,
): SharedChatRepository {
    return {
        async createPendingAtomic(document: SharedChatDocument, nowMs: number): Promise<void> {
            const shareRef = firestore.collection('shared_chats').doc(document.id);
            const rateLimitRef = firestore.collection('share_rate_limits').doc(document.ownerId);

            await firestore.runTransaction(async (tx) => {
                const rateLimitSnap = await tx.get(rateLimitRef);
                const shareSnap = await tx.get(shareRef);
                const recent = pruneWindow(
                    rateLimitSnap.exists ? rateLimitSnap.data()?.recentTimestamps : undefined,
                    nowMs,
                );
                if (recent.length >= MAX_SHARES_PER_WINDOW) {
                    throw new functions.https.HttpsError(
                        'resource-exhausted',
                        'Share rate limit exceeded. Please try again later.',
                    );
                }
                if (shareSnap.exists) {
                    throw new functions.https.HttpsError(
                        'already-exists',
                        'A shared chat with this ID already exists.',
                    );
                }
                tx.set(rateLimitRef, { recentTimestamps: [...recent, nowMs], updatedAt: nowMs });
                tx.create(shareRef, { ...document, status: 'pending' });
            });
        },

        async finalizeOrCreateAtomic(document: SharedChatDocument, nowMs: number): Promise<void> {
            const shareRef = firestore.collection('shared_chats').doc(document.id);
            const rateLimitRef = firestore.collection('share_rate_limits').doc(document.ownerId);

            await firestore.runTransaction(async (tx) => {
                const shareSnap = await tx.get(shareRef);
                if (shareSnap.exists) {
                    const existing = shareSnap.data() as Partial<SharedChatDocument>;
                    if (existing.ownerId !== document.ownerId) {
                        throw new functions.https.HttpsError(
                            'permission-denied',
                            'Cannot modify another user\'s shared chat.',
                        );
                    }
                    if (existing.status !== 'pending') {
                        throw new functions.https.HttpsError(
                            'already-exists',
                            'A shared chat with this ID already exists.',
                        );
                    }
                    if (typeof existing.expiresAt === 'number' && existing.expiresAt <= nowMs) {
                        throw new functions.https.HttpsError(
                            'deadline-exceeded',
                            'Shared chat upload session expired.',
                        );
                    }
                    tx.set(shareRef, {
                        ...document,
                        createdAt: existing.createdAt ?? document.createdAt,
                        status: 'ready',
                    });
                    return;
                }

                if (document.mediaPaths.length > 0) {
                    throw new functions.https.HttpsError(
                        'failed-precondition',
                        'Must initialize upload session before uploading media.',
                    );
                }

                const rateLimitSnap = await tx.get(rateLimitRef);
                const recent = pruneWindow(
                    rateLimitSnap.exists ? rateLimitSnap.data()?.recentTimestamps : undefined,
                    nowMs,
                );
                if (recent.length >= MAX_SHARES_PER_WINDOW) {
                    throw new functions.https.HttpsError(
                        'resource-exhausted',
                        'Share rate limit exceeded. Please try again later.',
                    );
                }
                tx.set(rateLimitRef, { recentTimestamps: [...recent, nowMs], updatedAt: nowMs });
                tx.create(shareRef, { ...document, status: 'ready' });
            });
        },
    };
}

export function validateMediaPaths(shareId: string, mediaPaths: unknown): string[] {
    if (mediaPaths === undefined) return [];
    if (!Array.isArray(mediaPaths)) {
        throw new functions.https.HttpsError('invalid-argument', 'mediaPaths must be an array.');
    }
    if (mediaPaths.length > MAX_SHARED_CHAT_MEDIA) {
        throw new functions.https.HttpsError('invalid-argument', 'Too many media items (max 50).');
    }

    const expectedPrefix = `shared_chat_media/${shareId}/`;
    return mediaPaths.map((entry: unknown) => {
        if (typeof entry !== 'string' || entry.includes('..') || !entry.startsWith(expectedPrefix)) {
            throw new functions.https.HttpsError('invalid-argument', `Invalid media path: ${String(entry)}`);
        }
        const mediaId = entry.slice(expectedPrefix.length);
        if (!MEDIA_FILENAME_REGEX.test(mediaId)) {
            throw new functions.https.HttpsError('invalid-argument', `Invalid media path: ${entry}`);
        }
        return entry;
    });
}

export function buildSharedChatDocument(
    shareId: string,
    ownerId: string,
    data: UploadSharedChatRequest,
    nowMs: number,
): SharedChatDocument {
    if (!isValidShareId(shareId)) {
        throw new functions.https.HttpsError('invalid-argument', 'shareId must be a valid UUIDv4.');
    }
    if (!isStrictBase64(data.encryptedPayload, 1, MAX_ENCRYPTED_PAYLOAD_LENGTH)) {
        throw new functions.https.HttpsError(
            'invalid-argument',
            'encryptedPayload must be a valid non-empty Base64 string within size limits.',
        );
    }
    if (!isStrictBase64(data.iv, MIN_IV_LENGTH, MAX_IV_LENGTH)) {
        throw new functions.https.HttpsError('invalid-argument', 'iv must be a valid Base64 string.');
    }
    let validatedSalt = '';
    if (data.salt !== undefined && data.salt !== '') {
        if (!isStrictBase64(data.salt, 1, MAX_SALT_LENGTH)) {
            throw new functions.https.HttpsError('invalid-argument', 'salt must be a valid Base64 string.');
        }
        validatedSalt = data.salt;
    }

    const validatedMediaPaths = validateMediaPaths(shareId, data.mediaPaths);
    return {
        id: shareId,
        ownerId,
        status: 'ready',
        createdAt: nowMs,
        expiresAt: nowMs + SHARE_TTL_MS,
        shareUrl: `https://${APP_DOMAIN}/share/${shareId}`,
        encryptedPayload: data.encryptedPayload,
        iv: data.iv,
        salt: validatedSalt,
        mediaPaths: validatedMediaPaths,
    };
}

export async function handleInitSharedChatUpload(
    ownerId: string,
    repository: SharedChatRepository,
    options: { generateShareId: () => string; nowMs?: number },
): Promise<{ shareId: string; shareUrl: string }> {
    const shareId = options.generateShareId();
    if (!isValidShareId(shareId)) {
        throw new functions.https.HttpsError('internal', 'Generated invalid shareId.');
    }
    const nowMs = options.nowMs ?? Date.now();
    const pendingDoc: SharedChatDocument = {
        id: shareId,
        ownerId,
        status: 'pending',
        createdAt: nowMs,
        expiresAt: nowMs + PENDING_SHARE_TTL_MS,
        shareUrl: `https://${APP_DOMAIN}/share/${shareId}`,
        encryptedPayload: '',
        iv: '',
        salt: '',
        mediaPaths: [],
    };
    await repository.createPendingAtomic(pendingDoc, nowMs);
    return { shareId, shareUrl: pendingDoc.shareUrl };
}

export async function handleUploadSharedChat(
    data: UploadSharedChatRequest,
    ownerId: string,
    repository: SharedChatRepository,
    options: { generateShareId?: () => string; nowMs?: number } = {},
): Promise<{ shareId: string; shareUrl: string }> {
    if (data === null || typeof data !== 'object' || Array.isArray(data)) {
        throw new functions.https.HttpsError('invalid-argument', 'Request payload must be an object.');
    }

    const shareId = data.shareId !== undefined ? data.shareId : options.generateShareId?.();
    if (!isValidShareId(shareId)) {
        throw new functions.https.HttpsError('invalid-argument', 'shareId must be a valid UUIDv4.');
    }

    const nowMs = options.nowMs ?? Date.now();
    const sharedChat = buildSharedChatDocument(shareId, ownerId, data, nowMs);
    await repository.finalizeOrCreateAtomic(sharedChat, nowMs);

    return { shareId, shareUrl: sharedChat.shareUrl };
}
