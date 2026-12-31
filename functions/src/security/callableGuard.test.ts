import { expect } from 'chai';
import 'mocha';
import * as admin from 'firebase-admin';
import * as functions from 'firebase-functions/v1';
import {
    assertAppCheckIfEnforced,
    CallableRateLimitPolicy,
    createFirestoreCallableRateLimiter,
    InMemoryCallableRateLimiter,
    requireGuardedCaller,
    requireGuardedCallerV2,
    resetCallableRateLimiterFactory,
    setCallableRateLimiterFactory,
} from './callableGuard';

async function expectCode(call: () => Promise<unknown>, code: string): Promise<void> {
    try {
        await call();
        expect.fail('Should have thrown');
    } catch (error: unknown) {
        expect((error as { code?: string }).code).to.equal(code);
    }
}

describe('callableGuard (ENC-355)', () => {
    describe('assertAppCheckIfEnforced', () => {
        it('allows requests without context.app when ENFORCE_APP_CHECK is unset', () => {
            expect(() =>
                assertAppCheckIfEnforced({ auth: { uid: 'alice' } } as never, {}),
            ).to.not.throw();
        });

        it('rejects missing context.app when ENFORCE_APP_CHECK=true', async () => {
            await expectCode(
                async () =>
                    assertAppCheckIfEnforced(
                        { auth: { uid: 'alice' } } as never,
                        { ENFORCE_APP_CHECK: 'true' },
                    ),
                'failed-precondition',
            );
        });

        it('allows requests with context.app when ENFORCE_APP_CHECK=true', () => {
            expect(() =>
                assertAppCheckIfEnforced(
                    { auth: { uid: 'alice' }, app: { appId: 'app-1' } } as never,
                    { ENFORCE_APP_CHECK: 'true' },
                ),
            ).to.not.throw();
        });
    });

    describe('InMemoryCallableRateLimiter', () => {
        const policy: CallableRateLimitPolicy = {
            bucket: 'testBucket',
            windowMs: 60_000,
            maxRequests: 2,
        };

        it('enforces per-uid and per-bucket limits and resets after window expires', async () => {
            const limiter = new InMemoryCallableRateLimiter();
            const t0 = 1_700_000_000_000;

            await limiter.assertAndRecord('alice', policy, t0);
            await limiter.assertAndRecord('alice', policy, t0 + 1_000);
            await expectCode(
                () => limiter.assertAndRecord('alice', policy, t0 + 2_000),
                'resource-exhausted',
            );

            // Different bucket for the same user has an independent quota.
            await limiter.assertAndRecord('alice', { ...policy, bucket: 'other' }, t0 + 2_000);
            // Different user has an independent quota.
            await limiter.assertAndRecord('bob', policy, t0 + 2_000);

            // Window expires cleanly after 60s from earliest entries.
            await limiter.assertAndRecord('alice', policy, t0 + 61_001);
        });

        it('recordAttempts appends count timestamps and enforces quota atomically', async () => {
            const limiter = new InMemoryCallableRateLimiter();
            const t0 = 1_700_000_000_000;
            await limiter.recordAttempts!('alice', policy, 2, t0);
            await expectCode(
                () => limiter.recordAttempts!('alice', policy, 1, t0 + 1_000),
                'resource-exhausted',
            );
            await expectCode(
                () => limiter.assertAndRecord('alice', policy, t0 + 1_000),
                'resource-exhausted',
            );
        });
    });

    describe('createFirestoreCallableRateLimiter', () => {
        it('stores per-bucket timestamps transactionally and enforces quota', async () => {
            const docs = new Map<string, Record<string, unknown>>();
            const fakeFirestore = {
                collection: (col: string) => ({
                    doc: (id: string) => ({ path: `${col}/${id}` }),
                }),
                runTransaction: async (fn: (tx: unknown) => Promise<void>) => {
                    const tx = {
                        get: async (ref: { path: string }) => {
                            const existing = docs.get(ref.path);
                            return {
                                exists: existing !== undefined,
                                data: () => existing,
                            };
                        },
                        set: (
                            ref: { path: string },
                            payload: Record<string, unknown>,
                        ) => {
                            const prev = docs.get(ref.path) ?? {};
                            docs.set(ref.path, { ...prev, ...payload });
                        },
                    };
                    await fn(tx);
                },
            } as unknown as admin.firestore.Firestore;

            const limiter = createFirestoreCallableRateLimiter(fakeFirestore);
            const policy: CallableRateLimitPolicy = {
                bucket: 'backfillSyncFeed',
                windowMs: 60_000,
                maxRequests: 1,
            };
            await limiter.assertAndRecord('alice', policy, 1_700_000_000_000);
            await expectCode(
                () => limiter.assertAndRecord('alice', policy, 1_700_000_010_000),
                'resource-exhausted',
            );
            const stored = docs.get('callable_rate_limits/alice') as {
                buckets: Record<string, number[]>;
            };
            expect(stored.buckets.backfillSyncFeed).to.deep.equal([1_700_000_000_000]);
        });

        it('recordAttempts appends count timestamps in one transaction', async () => {
            const docs = new Map<string, Record<string, unknown>>();
            const fakeFirestore = {
                collection: (col: string) => ({
                    doc: (id: string) => ({ path: `${col}/${id}` }),
                }),
                runTransaction: async (fn: (tx: unknown) => Promise<void>) => {
                    const tx = {
                        get: async (ref: { path: string }) => {
                            const existing = docs.get(ref.path);
                            return {
                                exists: existing !== undefined,
                                data: () => existing,
                            };
                        },
                        set: (
                            ref: { path: string },
                            payload: Record<string, unknown>,
                        ) => {
                            const prev = docs.get(ref.path) ?? {};
                            docs.set(ref.path, { ...prev, ...payload });
                        },
                    };
                    await fn(tx);
                },
            } as unknown as admin.firestore.Firestore;
            const limiter = createFirestoreCallableRateLimiter(fakeFirestore);
            const policy: CallableRateLimitPolicy = {
                bucket: 'backfillSyncFeed',
                windowMs: 60_000,
                maxRequests: 5,
            };
            const t0 = 1_700_000_000_000;
            await limiter.recordAttempts!('alice', policy, 3, t0);
            const stored = docs.get('callable_rate_limits/alice') as {
                buckets: Record<string, number[]>;
            };
            expect(stored.buckets.backfillSyncFeed).to.deep.equal([t0, t0, t0]);
            await expectCode(
                () => limiter.recordAttempts!('alice', policy, 3, t0 + 1_000),
                'resource-exhausted',
            );
        });
    });

    describe('requireGuardedCaller', () => {
        afterEach(() => {
            resetCallableRateLimiterFactory();
        });

        it('enforces auth, beforeRateLimit hook, and rate limit in order', async () => {
            const limiter = new InMemoryCallableRateLimiter();
            setCallableRateLimiterFactory(() => limiter);
            const policy: CallableRateLimitPolicy = {
                bucket: 'guarded',
                windowMs: 60_000,
                maxRequests: 1,
            };

            await expectCode(
                () =>
                    requireGuardedCaller({} as never, {
                        unauthenticatedMessage: 'Auth required.',
                        rateLimitPolicy: policy,
                    }),
                'unauthenticated',
            );

            await expectCode(
                () =>
                    requireGuardedCaller({ auth: { uid: 'alice' } } as never, {
                        unauthenticatedMessage: 'Auth required.',
                        beforeRateLimit: async () => {
                            const functionsErr = Object.assign(new Error('denied'), {
                                code: 'permission-denied',
                            });
                            throw functionsErr;
                        },
                        rateLimitPolicy: policy,
                    }),
                'permission-denied',
            );

            const uid = await requireGuardedCaller({ auth: { uid: 'alice' } } as never, {
                unauthenticatedMessage: 'Auth required.',
                rateLimitPolicy: policy,
            });
            expect(uid).to.equal('alice');

            await expectCode(
                () =>
                    requireGuardedCaller({ auth: { uid: 'alice' } } as never, {
                        unauthenticatedMessage: 'Auth required.',
                        rateLimitPolicy: policy,
                    }),
                'resource-exhausted',
            );
        });
    });

    describe('requireGuardedCallerV2', () => {
        afterEach(() => {
            resetCallableRateLimiterFactory();
        });

        it('rejects unauthenticated requests with the caller message', async () => {
            let caught: unknown;
            try {
                await requireGuardedCallerV2({}, {
                    unauthenticatedMessage: 'Auth required.',
                    env: {},
                });
            } catch (error) {
                caught = error;
            }
            expect((caught as { code?: string }).code).to.equal('unauthenticated');
            expect((caught as Error).message).to.equal('Auth required.');
            await expectCode(
                () =>
                    requireGuardedCallerV2({ auth: null }, {
                        unauthenticatedMessage: 'Auth required.',
                        env: {},
                    }),
                'unauthenticated',
            );
        });

        it('does not require App Check when enforcement is off', async () => {
            const uid = await requireGuardedCallerV2({ auth: { uid: 'alice' } }, {
                unauthenticatedMessage: 'Auth required.',
                env: {},
            });
            expect(uid).to.equal('alice');
        });

        it('requires App Check when ENFORCE_APP_CHECK=true and allows it when present', async () => {
            await expectCode(
                () =>
                    requireGuardedCallerV2({ auth: { uid: 'alice' } }, {
                        unauthenticatedMessage: 'Auth required.',
                        env: { ENFORCE_APP_CHECK: 'true' },
                    }),
                'failed-precondition',
            );
            const uid = await requireGuardedCallerV2(
                { auth: { uid: 'alice' }, app: { appId: 'app-1' } },
                {
                    unauthenticatedMessage: 'Auth required.',
                    env: { ENFORCE_APP_CHECK: 'true' },
                },
            );
            expect(uid).to.equal('alice');
        });

        it('delegates rate limiting and runs beforeRateLimit first', async () => {
            const limiter = new InMemoryCallableRateLimiter();
            setCallableRateLimiterFactory(() => limiter);
            const policy: CallableRateLimitPolicy = {
                bucket: 'guardedV2',
                windowMs: 60_000,
                maxRequests: 1,
            };
            let hookUid: string | undefined;
            const uid = await requireGuardedCallerV2({ auth: { uid: 'alice' } }, {
                unauthenticatedMessage: 'Auth required.',
                env: {},
                rateLimitPolicy: policy,
                beforeRateLimit: async (callerUid) => {
                    hookUid = callerUid;
                },
            });
            expect(uid).to.equal('alice');
            expect(hookUid).to.equal('alice');
            await expectCode(
                () =>
                    requireGuardedCallerV2({ auth: { uid: 'alice' } }, {
                        unauthenticatedMessage: 'Auth required.',
                        env: {},
                        rateLimitPolicy: policy,
                    }),
                'resource-exhausted',
            );
        });

        it('preserves v1 HttpsError details when rethrowing as v2', async () => {
            try {
                await requireGuardedCallerV2(
                    { auth: { uid: 'alice' } },
                    {
                        unauthenticatedMessage: 'Auth required.',
                        env: {},
                        beforeRateLimit: async () => {
                            throw new functions.https.HttpsError(
                                'permission-denied',
                                'Enclave subscription required.',
                                { code: 'entitlement_required' },
                            );
                        },
                    },
                );
                expect.fail('Should have thrown');
            } catch (error: unknown) {
                const err = error as { code?: string; message?: string; details?: unknown };
                expect(err.code).to.equal('permission-denied');
                expect(err.message).to.equal('Enclave subscription required.');
                expect(err.details).to.deep.equal({ code: 'entitlement_required' });
            }
        });
    });
});
