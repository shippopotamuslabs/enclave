import * as admin from 'firebase-admin';

/**
 * ENC-1036 slice 9: durable OpenRouter revocation tombstones, keyed by
 * uid in the top-level `account_key_revocations` collection. Top-level
 * (not under users/{uid}) so the tombstone survives the recursive user
 * delete during account deletion — the same reason account_deletions
 * (billing tombstones) lives at top level. deleteUserAccount writes a
 * tombstone before the user record is deleted and clears it once the
 * provisioner endpoint confirms revocation; if the endpoint call fails
 * transiently the tombstone stays and the daily reconcileOpenRouterKeys
 * sweep drains it, guaranteeing eventual revocation.
 */
export const REVOCATION_TOMBSTONES_COLLECTION = 'account_key_revocations';

export interface RevocationTombstoneStore {
    write(uid: string, nowMs: number): Promise<void>;
    list(): Promise<string[]>;
    delete(uid: string): Promise<void>;
}

/** Firebase uid shape guard for endpoint/drain inputs. */
export function isValidRevocationUid(uid: unknown): uid is string {
    return (
        typeof uid === 'string' &&
        uid.length >= 1 &&
        uid.length <= 128 &&
        !uid.includes('/') &&
        !uid.includes('..')
    );
}

export class InMemoryRevocationTombstoneStore implements RevocationTombstoneStore {
    readonly docs = new Map<string, number>();

    async write(uid: string, nowMs: number): Promise<void> {
        this.docs.set(uid, nowMs);
    }

    async list(): Promise<string[]> {
        return [...this.docs.keys()];
    }

    async delete(uid: string): Promise<void> {
        this.docs.delete(uid);
    }
}

export function createFirestoreRevocationTombstoneStore(
    db: admin.firestore.Firestore = admin.firestore(),
): RevocationTombstoneStore {
    const collection = () => db.collection(REVOCATION_TOMBSTONES_COLLECTION);
    return {
        async write(uid, nowMs) {
            await collection().doc(uid).set({ uid, requestedAt: nowMs }, { merge: true });
        },
        async list() {
            const snap = await collection().get();
            return snap.docs
                .map((doc) => doc.id)
                .filter((uid) => isValidRevocationUid(uid));
        },
        async delete(uid) {
            await collection().doc(uid).delete();
        },
    };
}
