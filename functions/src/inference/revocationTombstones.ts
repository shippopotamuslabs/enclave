import * as admin from 'firebase-admin';

/**
 * ENC-1036 slice 9 (staged): durable revocation tombstones in top-level
 * `account_key_revocations` (survives the recursive user delete). The
 * deleteUserAccount writer/caller is follow-up Part B; once wired it writes
 * before deleting the user record, clears on endpoint 200, and the daily
 * reconcileOpenRouterKeys sweep drains leftovers for eventual revocation.
 */
export const REVOCATION_TOMBSTONES_COLLECTION = 'account_key_revocations';

export interface RevocationTombstoneStore {
    write(uid: string, nowMs: number): Promise<void>;
    list(): Promise<string[]>;
    delete(uid: string): Promise<void>;
}

/** Firebase uid charset (alnum/-/_ , 1-128); rejects '.'/'..' and reserved '__.*__' (F7). */
export function isValidRevocationUid(uid: unknown): uid is string {
    return typeof uid === 'string' && /^[A-Za-z0-9_-]{1,128}$/.test(uid) && !/^__.*__$/.test(uid);
}

export class InMemoryRevocationTombstoneStore implements RevocationTombstoneStore {
    readonly docs = new Map<string, number>();
    async write(uid: string, nowMs: number): Promise<void> { this.docs.set(uid, nowMs); }
    async list(): Promise<string[]> { return [...this.docs.keys()]; }
    async delete(uid: string): Promise<void> { this.docs.delete(uid); }
}

export function createFirestoreRevocationTombstoneStore(
    db: admin.firestore.Firestore = admin.firestore(),
): RevocationTombstoneStore {
    const collection = () => db.collection(REVOCATION_TOMBSTONES_COLLECTION);
    return {
        async write(uid, nowMs) { await collection().doc(uid).set({ uid, requestedAt: nowMs }, { merge: true }); },
        async list() {
            const snap = await collection().get();
            return snap.docs.map((doc) => doc.id).filter((uid) => isValidRevocationUid(uid));
        },
        async delete(uid) { await collection().doc(uid).delete(); },
    };
}
