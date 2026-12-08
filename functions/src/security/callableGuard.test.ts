import { expect } from 'chai';
import 'mocha';
import * as admin from 'firebase-admin';
import {
    assertAppCheckIfEnforced,
    CallableRateLimitPolicy,
    createFirestoreCallableRateLimiter,
    InMemoryCallableRateLimiter,
    requireGuardedCaller,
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
});
