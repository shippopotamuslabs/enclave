import { expect } from 'chai';
import 'mocha';
import * as functions from 'firebase-functions/v1';
import {
    DeleteUserAccountDeps,
    deleteUserAccount,
    handleDeleteUserAccount,
} from './deleteUserAccount';

describe('deleteUserAccount (ENC-350)', () => {
    it('rejects unauthenticated callable invocations', async () => {
        const handler = (
            deleteUserAccount as unknown as {
                run: (data: unknown, context: Record<string, unknown>) => Promise<unknown>;
            }
        ).run;

        let caught: unknown;
        try {
            await handler({}, {});
        } catch (error) {
            caught = error;
        }

        expect(caught).to.be.instanceOf(functions.https.HttpsError);
        expect((caught as functions.https.HttpsError).code).to.equal('unauthenticated');
    });

    it('deletes owned shared chats, storage prefixes, user Firestore subtree, rate limits, and auth user', async () => {
        const calls: string[] = [];
        const deps: DeleteUserAccountDeps = {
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
            recursiveDeleteUserDoc: async (uid) => {
                calls.push(`recursiveDeleteUserDoc:${uid}`);
            },
            deleteShareRateLimitDoc: async (uid) => {
                calls.push(`deleteShareRateLimitDoc:${uid}`);
            },
            deleteTelemetryRateLimitDoc: async (uid) => {
                calls.push(`deleteTelemetryRateLimitDoc:${uid}`);
            },
            deleteCallableRateLimitDoc: async (uid) => {
                calls.push(`deleteCallableRateLimitDoc:${uid}`);
            },
            deleteAuthUser: async (uid) => {
                calls.push(`deleteAuthUser:${uid}`);
            },
        };

        const result = await handleDeleteUserAccount('uid-123', deps);

        expect(result).to.deep.equal({
            deleted: true,
            deletedShareCount: 2,
        });
        expect(calls).to.deep.equal([
            'listOwnedShareIds:uid-123',
            'deleteStoragePrefix:shared_chat_media/share-1/',
            'deleteShareDoc:share-1',
            'deleteStoragePrefix:shared_chat_media/share-2/',
            'deleteShareDoc:share-2',
            'deleteStoragePrefix:users/uid-123/',
            'recursiveDeleteUserDoc:uid-123',
            'deleteShareRateLimitDoc:uid-123',
            'deleteTelemetryRateLimitDoc:uid-123',
            'deleteCallableRateLimitDoc:uid-123',
            'deleteAuthUser:uid-123',
        ]);
    });

    it('treats auth/user-not-found as idempotent success on retries', async () => {
        const deps: DeleteUserAccountDeps = {
            listOwnedShareIds: async () => [],
            deleteStoragePrefix: async () => undefined,
            deleteShareDoc: async () => undefined,
            recursiveDeleteUserDoc: async () => undefined,
            deleteShareRateLimitDoc: async () => undefined,
            deleteAuthUser: async () => {
                const err = new Error('User record not found') as Error & { code: string };
                err.code = 'auth/user-not-found';
                throw err;
            },
        };

        const result = await handleDeleteUserAccount('uid-gone', deps);
        expect(result).to.deep.equal({
            deleted: true,
            deletedShareCount: 0,
        });
    });

    it('propagates unexpected auth deletion errors', async () => {
        const deps: DeleteUserAccountDeps = {
            listOwnedShareIds: async () => [],
            deleteStoragePrefix: async () => undefined,
            deleteShareDoc: async () => undefined,
            recursiveDeleteUserDoc: async () => undefined,
            deleteShareRateLimitDoc: async () => undefined,
            deleteAuthUser: async () => {
                throw new Error('internal auth failure');
            },
        };

        let caught: unknown;
        try {
            await handleDeleteUserAccount('uid-fail', deps);
        } catch (error) {
            caught = error;
        }

        expect((caught as Error).message).to.equal('internal auth failure');
    });
});
