import * as admin from 'firebase-admin';
import { KmsEnvelopeClient } from '../inference/byokKms';
import { generateWrappedUserDek } from './contentEnvelope';

/** User DEK store (ENC-1366, ENC-1383): the wrapped DEK lives in the
 *  server-only users/{uid}/contentDek/current doc. The legacy
 *  users/{uid}.contentWrappedDekB64 field stays readable as a fallback
 *  until every live uid has moved (ENC-1383 live proof). */

export const USER_DEK_FIELD = 'contentWrappedDekB64';
export const USER_DEK_CREATED_FIELD = 'contentDekCreatedAtMs';
export const CONTENT_DEK_COLLECTION = 'contentDek';
export const CONTENT_DEK_DOC_ID = 'current';

export interface UserDekStore {
    getWrappedDek(uid: string): Promise<string | undefined>;
    putWrappedDekIfAbsent(
        uid: string,
        wrappedDekB64: string,
        createdAtMs: number,
    ): Promise<string>;
    deleteWrappedDek(uid: string): Promise<void>;
}

function readWrappedDekField(snap: {
    exists: boolean;
    data(): Record<string, unknown> | undefined;
}): string | undefined {
    if (!snap.exists) {
        return undefined;
    }
    const value = snap.data()?.[USER_DEK_FIELD];
    return typeof value === 'string' && value.length > 0 ? value : undefined;
}

function isNotFound(error: unknown): boolean {
    const code = (error as { code?: unknown } | null | undefined)?.code;
    // Firestore errors carry 'not-found'; gRPC errors carry numeric 5.
    return code === 'not-found' || code === 5;
}

export function createFirestoreUserDekStore(
    firestore: admin.firestore.Firestore,
): UserDekStore {
    const userDoc = (uid: string) => firestore.collection('users').doc(uid);
    const dekDoc = (uid: string) =>
        firestore.doc(`users/${uid}/${CONTENT_DEK_COLLECTION}/${CONTENT_DEK_DOC_ID}`);
    return {
        async getWrappedDek(uid) {
            const current = readWrappedDekField(await dekDoc(uid).get());
            if (current !== undefined) {
                return current;
            }
            return readWrappedDekField(await userDoc(uid).get());
        },
        async putWrappedDekIfAbsent(uid, wrappedDekB64, createdAtMs) {
            const ref = dekDoc(uid);
            return firestore.runTransaction(async (tx) => {
                const existing =
                    readWrappedDekField(await tx.get(ref)) ??
                    readWrappedDekField(await tx.get(userDoc(uid)));
                if (existing !== undefined) {
                    return existing;
                }
                tx.create(ref, {
                    [USER_DEK_FIELD]: wrappedDekB64,
                    [USER_DEK_CREATED_FIELD]: createdAtMs,
                });
                return wrappedDekB64;
            });
        },
        async deleteWrappedDek(uid) {
            await dekDoc(uid).delete();
            try {
                await userDoc(uid).update({
                    [USER_DEK_FIELD]: admin.firestore.FieldValue.delete(),
                    [USER_DEK_CREATED_FIELD]: admin.firestore.FieldValue.delete(),
                });
            } catch (error) {
                if (!isNotFound(error)) {
                    throw error;
                }
            }
        },
    };
}

/**
 * Returns the existing wrapped DEK when present. Otherwise mints a
 * new DEK and stores it create-if-absent, so concurrent enrollments
 * for one uid converge on a single winning wrapped DEK. The minted
 * plaintext DEK is zeroed whether this caller wins or loses the race.
 */
export async function enrollUserDek(
    store: UserDekStore,
    kms: KmsEnvelopeClient,
    uid: string,
    nowMs: () => number,
): Promise<{ wrappedDekB64: string; created: boolean }> {
    const existing = await store.getWrappedDek(uid);
    if (existing) {
        return { wrappedDekB64: existing, created: false };
    }
    const { dek, wrappedDekB64: candidateWrappedDekB64 } = await generateWrappedUserDek(kms);
    let winner: string;
    try {
        winner = await store.putWrappedDekIfAbsent(uid, candidateWrappedDekB64, nowMs());
    } finally {
        dek.fill(0);
    }
    return { wrappedDekB64: winner, created: winner === candidateWrappedDekB64 };
}
