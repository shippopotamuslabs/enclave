import { expect } from 'chai';
import 'mocha';
import { ACCOUNT_DELETION_SERVICE_ACCOUNT } from './coreFunctionsRuntime';
import {
    DeleteUserAccountDeps,
    deleteUserAccountOptions,
    handleDeleteUserAccount,
    handleDeleteUserAccountCallable,
    requestRevocationForAccountDeletion,
    RevocationEndpointError,
} from './deleteUserAccount';
import { InMemoryRevocationTombstoneStore } from './inference/revocationTombstones';

const NOW_MS = Date.UTC(2026, 11, 18, 12, 0, 0);
const REVOCATION_URL = 'https://revokeKeyForAccountDeletion-123-uc.a.run.app';

function baseDeps(overrides: Partial<DeleteUserAccountDeps> = {}): DeleteUserAccountDeps {
    return {
        listOwnedShareIds: async () => [],
        deleteStoragePrefix: async () => undefined,
        deleteShareDoc: async () => undefined,
        revokeInferenceKey: async () => 'not-provisioned',
        tombstones: new InMemoryRevocationTombstoneStore(),
        nowMs: () => NOW_MS,
        markAccountDeleted: async () => undefined,
        deleteStripeCustomerMappings: async () => undefined,
        recursiveDeleteUserDoc: async () => undefined,
        deleteRateLimitDocs: async () => undefined,
        deleteAuthUser: async () => undefined,
        ...overrides,
    };
}

function recordingTombstones(calls: string[]) {
    const inner = new InMemoryRevocationTombstoneStore();
    return {
        inner,
        store: {
            write: async (uid: string, nowMs: number) => { calls.push(`tombstoneWrite:${uid}`); await inner.write(uid, nowMs); },
            list: () => inner.list(),
            delete: async (uid: string) => { calls.push(`tombstoneDelete:${uid}`); await inner.delete(uid); },
        },
    };
}

describe('deleteUserAccount (ENC-350)', () => {
    it('pins the account-deletion SA in us-central1 and rejects unauthenticated callers', async () => {
        expect(deleteUserAccountOptions.region).to.equal('us-central1');
        expect(deleteUserAccountOptions.serviceAccount).to.equal(ACCOUNT_DELETION_SERVICE_ACCOUNT);
        let caught: unknown;
        try {
            await handleDeleteUserAccountCallable({ auth: null, data: {} } as never, baseDeps());
        } catch (error) {
            caught = error;
        }
        expect((caught as { code?: string }).code).to.equal('unauthenticated');
    });

    it('rejects a body-supplied uid mismatching the auth token with zero writes', async () => {
        const calls: string[] = [];
        const deps = baseDeps({
            deleteAuthUser: async (uid) => { calls.push(`deleteAuthUser:${uid}`); },
            markAccountDeleted: async (uid) => { calls.push(`markAccountDeleted:${uid}`); },
        });
        let caught: unknown;
        try {
            await handleDeleteUserAccountCallable({ auth: { uid: 'uid-a' }, data: { uid: 'uid-b' } } as never, deps);
        } catch (error) {
            caught = error;
        }
        expect((caught as { code?: string }).code).to.equal('invalid-argument');
        expect(calls).to.deep.equal([]);
        expect(await deps.tombstones.list()).to.deep.equal([]);
    });

    it('deletes owned shared chats, revokes the inference key, tombstones the account, deletes stripe mappings and the user subtree, auth user, then rate limits', async () => {
        const calls: string[] = [];
        const { inner: tombstoneInner, store: tombstones } = recordingTombstones(calls);
        const deps: DeleteUserAccountDeps = {
            tombstones,
            nowMs: () => NOW_MS,
            listOwnedShareIds: async (uid) => {
                calls.push(`listOwnedShareIds:${uid}`);
                return ['share-1', 'share-2'];
            },
            deleteStoragePrefix: async (prefix) => {
                calls.push(`deleteStoragePrefix:${prefix}`);
            },
            deleteShareDoc: async (shareId) => {
                calls.push(`deleteShareDoc:${shareId}`);
            },
            revokeInferenceKey: async (uid) => {
                calls.push(`revokeInferenceKey:${uid}`);
                return 'revoked';
            },
            markAccountDeleted: async (uid) => {
                calls.push(`markAccountDeleted:${uid}`);
            },
            deleteStripeCustomerMappings: async (uid) => {
                calls.push(`deleteStripeCustomerMappings:${uid}`);
            },
            recursiveDeleteUserDoc: async (uid) => {
                calls.push(`recursiveDeleteUserDoc:${uid}`);
            },
            deleteRateLimitDocs: async (uid) => {
                calls.push(`deleteRateLimitDocs:${uid}`);
            },
            deleteAuthUser: async (uid) => {
                calls.push(`deleteAuthUser:${uid}`);
            },
        };

        const result = await handleDeleteUserAccount('uid-123', deps);

        expect(result).to.deep.equal({
            deleted: true,
            deletedShareCount: 2,
            inferenceKeyCleanup: 'revoked',
        });
        expect(calls).to.deep.equal([
            'listOwnedShareIds:uid-123',
            'deleteStoragePrefix:shared_chat_media/share-1/',
            'deleteShareDoc:share-1',
            'deleteStoragePrefix:shared_chat_media/share-2/',
            'deleteShareDoc:share-2',
            // Revocation tombstone written first (survives the recursive
            // delete), endpoint revocation next, tombstone cleared on
            // success — all before the user record is deleted. The account
            // tombstone and mapping deletion also precede it so webhook
            // writes for this uid are dropped from that point on.
            'tombstoneWrite:uid-123',
            'revokeInferenceKey:uid-123',
            'tombstoneDelete:uid-123',
            'markAccountDeleted:uid-123',
            'deleteStripeCustomerMappings:uid-123',
            'deleteStoragePrefix:users/uid-123/',
            'recursiveDeleteUserDoc:uid-123',
            'deleteAuthUser:uid-123',
            'deleteRateLimitDocs:uid-123',
        ]);
        expect(await tombstoneInner.list()).to.deep.equal([]);
    });

    it('treats auth/user-not-found as idempotent success on retries', async () => {
        const deps = baseDeps({
            deleteAuthUser: async () => {
                const err = new Error('User record not found') as Error & { code: string };
                err.code = 'auth/user-not-found';
                throw err;
            },
        });

        const result = await handleDeleteUserAccount('uid-gone', deps);
        expect(result).to.deep.equal({
            deleted: true,
            deletedShareCount: 0,
            inferenceKeyCleanup: 'not-provisioned',
        });
    });

    it('propagates unexpected auth deletion errors without wiping rate-limit buckets', async () => {
        let rateLimitDeleted = false;
        const deps = baseDeps({
            deleteRateLimitDocs: async () => {
                rateLimitDeleted = true;
            },
            deleteAuthUser: async () => {
                throw new Error('internal auth failure');
            },
        });

        let caught: unknown;
        try {
            await handleDeleteUserAccount('uid-fail', deps);
        } catch (error) {
            caught = error;
        }

        expect((caught as Error).message).to.equal('internal auth failure');
        expect(rateLimitDeleted).to.equal(false);
    });
});

describe('deleteUserAccount delegated revocation (ENC-1036 slice 9B)', () => {
    it('writes the tombstone before deleting the user record, calls the endpoint with the token uid, and clears it on success', async () => {
        const calls: string[] = [];
        const { inner, store } = recordingTombstones(calls);
        const deps = baseDeps({
            tombstones: store,
            revokeInferenceKey: async (uid) => { calls.push(`revokeInferenceKey:${uid}`); return 'revoked'; },
            deleteAuthUser: async (uid) => { calls.push(`deleteAuthUser:${uid}`); },
        });
        const result = await handleDeleteUserAccount('uid-key', deps);
        expect(result.inferenceKeyCleanup).to.equal('revoked');
        // Tombstone first, endpoint second, clear third — record deletion later.
        expect(calls.indexOf('tombstoneWrite:uid-key')).to.be.lessThan(calls.indexOf('revokeInferenceKey:uid-key'));
        expect(calls.indexOf('revokeInferenceKey:uid-key')).to.be.lessThan(calls.indexOf('tombstoneDelete:uid-key'));
        expect(calls.indexOf('tombstoneDelete:uid-key')).to.be.lessThan(calls.indexOf('deleteAuthUser:uid-key'));
        expect(await inner.list()).to.deep.equal([]);
    });

    it('keeps the tombstone and proceeds with deletion on transient endpoint failure', async () => {
        const tombstones = new InMemoryRevocationTombstoneStore();
        let authDeleted = false;
        const deps = baseDeps({
            tombstones,
            revokeInferenceKey: async () => { throw new Error('endpoint unavailable'); },
            deleteAuthUser: async () => { authDeleted = true; },
        });
        const result = await handleDeleteUserAccount('uid-key', deps);
        expect(result).to.deep.equal({ deleted: true, deletedShareCount: 0, inferenceKeyCleanup: 'failed' });
        expect(authDeleted).to.equal(true);
        expect(await tombstones.list()).to.deep.equal(['uid-key']);
    });

    it('keeps the tombstone and proceeds with deletion on 409 in-flight', async () => {
        const tombstones = new InMemoryRevocationTombstoneStore();
        let authDeleted = false;
        const deps = baseDeps({
            tombstones,
            revokeInferenceKey: async () => { throw new RevocationEndpointError(409); },
            deleteAuthUser: async () => { authDeleted = true; },
        });
        const result = await handleDeleteUserAccount('uid-prov', deps);
        expect(result.inferenceKeyCleanup).to.equal('failed');
        expect(authDeleted).to.equal(true);
        expect(await tombstones.list()).to.deep.equal(['uid-prov']);
    });

    it('POSTs {uid} with an ID token whose audience is exactly the revocation URL', async () => {
        let audience = '';
        let sentUrl = '';
        let sentBody = '';
        let sentAuth = '';
        const fetchFn = async (url: string, init: { headers: Record<string, string>; body: string }) => {
            sentUrl = url; sentBody = init.body; sentAuth = init.headers.Authorization;
            return { ok: true, status: 200, json: async () => ({ status: 'revoked' }) } as Response;
        };
        const outcome = await requestRevocationForAccountDeletion('uid-key', {
            url: REVOCATION_URL,
            fetchIdToken: async (aud) => { audience = aud; return 'id-token'; },
            fetchFn: fetchFn as typeof fetch,
        });
        expect(outcome).to.equal('revoked');
        expect(audience).to.equal(REVOCATION_URL); expect(sentUrl).to.equal(REVOCATION_URL);
        expect(sentAuth).to.equal('Bearer id-token'); expect(JSON.parse(sentBody)).to.deep.equal({ uid: 'uid-key' });
    });

    it('surfaces non-200 endpoint responses as RevocationEndpointError', async () => {
        let caught: unknown;
        try {
            await requestRevocationForAccountDeletion('uid-key', {
                url: REVOCATION_URL,
                fetchIdToken: async () => 'id-token',
                fetchFn: (async () => ({ ok: false, status: 409, json: async () => ({}) })) as unknown as typeof fetch,
            });
        } catch (error) { caught = error; }
        expect(caught).to.be.instanceOf(RevocationEndpointError);
        expect((caught as RevocationEndpointError).status).to.equal(409);
    });
});
