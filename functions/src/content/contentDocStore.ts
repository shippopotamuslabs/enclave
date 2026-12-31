import * as admin from 'firebase-admin';

/** User-content doc store (ENC-1362): sealed fields under users/{uid}/{collection}/{entityId}. */

export interface StoredField {
    envelope: string;
    contentHashSha3Hex?: string;
}

export interface ContentDocStore {
    putField(
        uid: string,
        collection: string,
        entityId: string,
        field: string,
        envelope: string,
        contentHashSha3Hex: string,
        updatedAtMs: number,
    ): Promise<void>;
    getField(
        uid: string,
        collection: string,
        entityId: string,
        field: string,
    ): Promise<StoredField | undefined>;
}

export function createFirestoreContentDocStore(
    firestore: admin.firestore.Firestore,
): ContentDocStore {
    const docRef = (uid: string, collection: string, entityId: string) =>
        firestore.collection('users').doc(uid).collection(collection).doc(entityId);
    return {
        async putField(uid, collection, entityId, field, envelope, contentHashSha3Hex, updatedAtMs) {
            await docRef(uid, collection, entityId).set(
                {
                    [field]: envelope,
                    [`${field}ContentHashSha3Hex`]: contentHashSha3Hex,
                    contentUpdatedAtMs: updatedAtMs,
                },
                { merge: true },
            );
        },
        async getField(uid, collection, entityId, field) {
            const snap = await docRef(uid, collection, entityId).get();
            if (!snap.exists) {
                return undefined;
            }
            const data = snap.data();
            const envelope = data?.[field];
            if (typeof envelope !== 'string' || envelope.length === 0) {
                return undefined;
            }
            const hash = data?.[`${field}ContentHashSha3Hex`];
            return {
                envelope,
                contentHashSha3Hex: typeof hash === 'string' ? hash : undefined,
            };
        },
    };
}
