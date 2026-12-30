import type * as admin from 'firebase-admin';

// ENC-1380: the legacy fragment-key upload callables are deleted. This
// module keeps only the constants and helpers the v2 snapshot path and
// the share page still import.
export const APP_DOMAIN = 'enclave-app.com';
export const MAX_SHARED_CHAT_MEDIA = 50;
export const SHARE_TTL_MS = 7 * 24 * 60 * 60 * 1000;

const UUID_V4_REGEX =
    /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

export function isValidShareId(value: unknown): value is string {
    return typeof value === 'string' && UUID_V4_REGEX.test(value);
}

export interface SharedChatDocumentLookup {
    getById(shareId: string): Promise<Record<string, unknown> | null>;
}

export function createFirestoreSharedChatDocumentLookup(
    firestore: admin.firestore.Firestore,
): SharedChatDocumentLookup {
    return {
        async getById(shareId: string): Promise<Record<string, unknown> | null> {
            const snap = await firestore.collection('shared_chats').doc(shareId).get();
            return snap.exists ? (snap.data() as Record<string, unknown>) : null;
        },
    };
}
