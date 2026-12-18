import { expect } from 'chai';
import 'mocha';
import {
    handleUsageLedgerApiRequest,
    UsageLedgerApiDeps,
    UsageLedgerApiRequest,
} from './usageLedgerApi';
import { createInMemoryUsageLedgerRepository, UsageLedgerRepository } from './usageLedger';

const CALLER_EMAIL = 'enclave-usage-ledger@enclave-497101.iam.gserviceaccount.com';
const NOW = Date.UTC(2026, 11, 15);
const PERIOD_KEY = 'm_2026-12';

function makeDeps(
    overrides: Partial<UsageLedgerApiDeps> = {},
): UsageLedgerApiDeps & { repo: UsageLedgerRepository } {
    const repo = createInMemoryUsageLedgerRepository();
    return {
        verifyIdentityToken: async () => ({ email: CALLER_EMAIL, emailVerified: true }),
        callerEmail: () => CALLER_EMAIL,
        apiAudience: () => 'https://usageLedgerApi-abc.on.run.app',
        getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
        nowMs: () => NOW,
        newReservationId: () => 'minted-1',
        ...overrides,
        repo: overrides.repo ?? repo,
    };
}

function request(
    body: unknown,
    overrides: Partial<UsageLedgerApiRequest> = {},
): UsageLedgerApiRequest {
    return {
        method: 'POST',
        authorization: 'Bearer fake-id-token',
        body,
        ...overrides,
    };
}

describe('usageLedgerApi auth', () => {
    const body = { action: 'getUsage', uid: 'alice' };

    it('401 without a bearer token or with a non-Bearer scheme', async () => {
        for (const authorization of [undefined, 'fake-id-token']) {
            const res = await handleUsageLedgerApiRequest(
                request(body, { authorization }),
                makeDeps(),
            );
            expect(res.status).to.equal(401);
            expect(res.body).to.deep.include({ ok: false, code: 'unauthenticated' });
        }
    });

    it('401 when the verifier throws, email is wrong, or email is unverified', async () => {
        for (const verifyIdentityToken of [
            async () => {
                throw new Error('bad ticket');
            },
            async () => ({ email: 'other@example.com', emailVerified: true }),
            async () => ({ email: CALLER_EMAIL, emailVerified: false }),
            async () => ({ email: CALLER_EMAIL }),
        ]) {
            const res = await handleUsageLedgerApiRequest(
                request(body),
                makeDeps({ verifyIdentityToken }),
            );
            expect(res.status).to.equal(401);
            expect(res.body).to.deep.include({ ok: false, code: 'unauthenticated' });
        }
    });

    it('401 fail-closed when caller or audience config is unset/empty', async () => {
        for (const overrides of [
            { callerEmail: () => undefined },
            { callerEmail: () => '' },
            { apiAudience: () => undefined },
            { apiAudience: () => '' },
        ]) {
            const res = await handleUsageLedgerApiRequest(request(body), makeDeps(overrides));
            expect(res.status).to.equal(401);
        }
    });

    it('a valid fake payload passes', async () => {
        const res = await handleUsageLedgerApiRequest(request(body), makeDeps());
        expect(res.status).to.equal(200);
    });

    it('405 for non-POST', async () => {
        const res = await handleUsageLedgerApiRequest(
            request(body, { method: 'GET' }),
            makeDeps(),
        );
        expect(res.status).to.equal(405);
        expect(res.body).to.deep.include({ ok: false, code: 'method_not_allowed' });
    });
});

describe('usageLedgerApi validation', () => {
    it('400 for missing/invalid uid, action, and body', async () => {
        const deps = makeDeps();
        for (const body of [
            { action: 'getUsage' },
            { action: 'getUsage', uid: '' },
            { action: 'getUsage', uid: 42 },
            { action: 'explode', uid: 'alice' },
            { uid: 'alice' },
            'not json',
            42,
            undefined,
        ]) {
            const res = await handleUsageLedgerApiRequest(request(body), deps);
            expect(res.status, JSON.stringify(body)).to.equal(400);
            expect(res.body).to.deep.include({ ok: false, code: 'invalid_request' });
        }
    });

    it('400 for invalid reserve fields', async () => {
        const deps = makeDeps();
        for (const body of [
            { action: 'reserve', uid: 'alice', kind: 'compute' },
            { action: 'reserve', uid: 'alice', kind: 'compute', estimatedMicroUsd: 0 },
            { action: 'reserve', uid: 'alice', kind: 'compute', estimatedMicroUsd: -1 },
            { action: 'reserve', uid: 'alice', kind: 'compute', estimatedMicroUsd: 1.5 },
            { action: 'reserve', uid: 'alice', kind: 'bogus', estimatedMicroUsd: 10 },
            { action: 'reserve', uid: 'alice', estimatedMicroUsd: 10 },
            {
                action: 'reserve',
                uid: 'alice',
                kind: 'compute',
                estimatedMicroUsd: 10,
                reservationId: '',
            },
            {
                action: 'reserve',
                uid: 'alice',
                kind: 'compute',
                estimatedMicroUsd: 10,
                note: 5,
            },
            {
                action: 'reserve',
                uid: 'alice',
                kind: 'compute',
                estimatedMicroUsd: 10,
                holdTtlMs: 25 * 60 * 60 * 1000,
            },
        ]) {
            const res = await handleUsageLedgerApiRequest(request(body), deps);
            expect(res.status, JSON.stringify(body)).to.equal(400);
        }
    });

    it('400 for invalid settle/release fields', async () => {
        const deps = makeDeps();
        for (const body of [
            { action: 'settle', uid: 'alice', outcome: 'completed' },
            { action: 'settle', uid: 'alice', reservationId: 'r1', outcome: 'done' },
            {
                action: 'settle',
                uid: 'alice',
                reservationId: 'r1',
                outcome: 'completed',
                actualMicroUsd: -1,
            },
            {
                action: 'settle',
                uid: 'alice',
                reservationId: 'r1',
                outcome: 'completed',
                actualMicroUsd: 1.5,
            },
            { action: 'release', uid: 'alice' },
            { action: 'release', uid: 'alice', reservationId: '' },
        ]) {
            const res = await handleUsageLedgerApiRequest(request(body), deps);
            expect(res.status, JSON.stringify(body)).to.equal(400);
        }
    });
});

describe('usageLedgerApi path segments and reservation reuse', () => {
    it('slash in uid on reserve is 400 and never reaches the repo', async () => {
        let repoCalls = 0;
        const real = createInMemoryUsageLedgerRepository();
        const counting: UsageLedgerRepository = {
            ...real,
            reserve: async (input) => {
                repoCalls += 1;
                return real.reserve(input);
            },
            getSummary: async (uid, periodKey) => {
                repoCalls += 1;
                return real.getSummary(uid, periodKey);
            },
        };
        const res = await handleUsageLedgerApiRequest(
            request({
                action: 'reserve',
                uid: 'a/b',
                kind: 'compute',
                estimatedMicroUsd: 10,
            }),
            makeDeps({ repo: counting }),
        );
        expect(res.status).to.equal(400);
        expect(res.body).to.deep.include({ ok: false, code: 'invalid_request' });
        expect(repoCalls).to.equal(0);
    });

    it('slash in periodKey on getUsage is 400', async () => {
        const res = await handleUsageLedgerApiRequest(
            request({ action: 'getUsage', uid: 'alice', periodKey: 'm/2026-12' }),
            makeDeps(),
        );
        expect(res.status).to.equal(400);
    });

    it('reserve after settle with the same id is 400 reservation_id_reused', async () => {
        const deps = makeDeps();
        const reserveBody = {
            action: 'reserve',
            uid: 'alice',
            kind: 'compute',
            estimatedMicroUsd: 100,
            reservationId: 'reuse-1',
        };
        const first = await handleUsageLedgerApiRequest(request(reserveBody), deps);
        expect(first.status).to.equal(200);
        await handleUsageLedgerApiRequest(
            request({
                action: 'settle',
                uid: 'alice',
                reservationId: 'reuse-1',
                outcome: 'completed',
            }),
            deps,
        );
        const res = await handleUsageLedgerApiRequest(request(reserveBody), deps);
        expect(res.status).to.equal(400);
        expect(res.body).to.deep.include({ ok: false, code: 'reservation_id_reused' });
    });
});

describe('usageLedgerApi actions', () => {
    it('reserve/settle/getUsage happy path against the InMemory repo returns periodKey', async () => {
        const deps = makeDeps();
        const reserve = await handleUsageLedgerApiRequest(
            request({
                action: 'reserve',
                uid: 'alice',
                kind: 'compute',
                estimatedMicroUsd: 5_000,
                reservationId: 'compute-1',
                note: 'session-1',
            }),
            deps,
        );
        expect(reserve.status).to.equal(200);
        expect(reserve.body).to.deep.include({
            ok: true,
            uid: 'alice',
            reservationId: 'compute-1',
            periodKey: PERIOD_KEY,
            kind: 'compute',
            reservedMicroUsd: 5_000,
            remainingMicroUsd: 50_000_000 - 5_000,
        });
        expect(reserve.body.expiresAtMillis).to.equal(NOW + 20 * 60 * 1000);

        const settle = await handleUsageLedgerApiRequest(
            request({
                action: 'settle',
                uid: 'alice',
                reservationId: 'compute-1',
                periodKey: PERIOD_KEY,
                actualMicroUsd: 3_250,
                outcome: 'completed',
            }),
            deps,
        );
        expect(settle.status).to.equal(200);
        expect(settle.body).to.deep.include({
            ok: true,
            status: 'settled',
            periodKey: PERIOD_KEY,
        });
        const entry = settle.body.entry as Record<string, unknown>;
        expect(entry).to.deep.include({
            kind: 'compute',
            note: 'session-1',
            costMicroUsd: 3_250,
            reservedMicroUsd: 5_000,
            status: 'completed',
            reservationId: 'compute-1',
        });

        const usage = await handleUsageLedgerApiRequest(
            request({ action: 'getUsage', uid: 'alice' }),
            deps,
        );
        expect(usage.status).to.equal(200);
        expect(usage.body).to.deep.include({
            ok: true,
            periodKey: PERIOD_KEY,
            allowanceMicroUsd: 50_000_000,
            remainingMicroUsd: 50_000_000 - 3_250,
        });
        const summary = usage.body.summary as Record<string, unknown>;
        expect(summary.settledComputeMicroUsd).to.equal(3_250);
        expect(summary.reservedComputeMicroUsd).to.equal(0);
    });

    it('settle without periodKey resolves the current period', async () => {
        const deps = makeDeps();
        await handleUsageLedgerApiRequest(
            request({
                action: 'reserve',
                uid: 'alice',
                kind: 'compute',
                estimatedMicroUsd: 100,
                reservationId: 'r-current',
            }),
            deps,
        );
        const settle = await handleUsageLedgerApiRequest(
            request({
                action: 'settle',
                uid: 'alice',
                reservationId: 'r-current',
                outcome: 'aborted',
            }),
            deps,
        );
        expect(settle.status).to.equal(200);
        expect(settle.body).to.deep.include({ status: 'settled', periodKey: PERIOD_KEY });
        const entry = settle.body.entry as Record<string, unknown>;
        expect(entry.costMicroUsd).to.equal(100);
        expect(entry.status).to.equal('aborted');
    });

    it('release frees the hold; releasing again reports no-hold', async () => {
        const deps = makeDeps();
        await handleUsageLedgerApiRequest(
            request({
                action: 'reserve',
                uid: 'alice',
                kind: 'compute',
                estimatedMicroUsd: 700,
                reservationId: 'r-release',
            }),
            deps,
        );
        const release = await handleUsageLedgerApiRequest(
            request({ action: 'release', uid: 'alice', reservationId: 'r-release' }),
            deps,
        );
        expect(release.status).to.equal(200);
        expect(release.body).to.deep.include({ ok: true, status: 'released' });
        const again = await handleUsageLedgerApiRequest(
            request({ action: 'release', uid: 'alice', reservationId: 'r-release' }),
            deps,
        );
        expect(again.body).to.deep.include({ ok: true, status: 'no-hold' });
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.reservedComputeMicroUsd).to.equal(0);
        expect(summary?.settledComputeMicroUsd).to.equal(0);
    });

    it('reserve over allowance is 402 allowance_exhausted', async () => {
        const deps = makeDeps();
        const res = await handleUsageLedgerApiRequest(
            request({
                action: 'reserve',
                uid: 'alice',
                kind: 'compute',
                estimatedMicroUsd: 50_000_001,
                reservationId: 'too-big',
            }),
            deps,
        );
        expect(res.status).to.equal(402);
        expect(res.body).to.deep.include({
            ok: false,
            code: 'allowance_exhausted',
            message: 'Monthly inference allowance exhausted.',
        });
        expect(await deps.repo.getSummary('alice', PERIOD_KEY)).to.equal(undefined);
    });

    it('double settle via the endpoint is already-settled and unchanged', async () => {
        const deps = makeDeps();
        await handleUsageLedgerApiRequest(
            request({
                action: 'reserve',
                uid: 'alice',
                kind: 'compute',
                estimatedMicroUsd: 100,
                reservationId: 'r-double',
            }),
            deps,
        );
        const body = {
            action: 'settle',
            uid: 'alice',
            reservationId: 'r-double',
            outcome: 'completed',
            actualMicroUsd: 40,
        };
        const first = await handleUsageLedgerApiRequest(request(body), deps);
        expect(first.body).to.deep.include({ status: 'settled' });
        const second = await handleUsageLedgerApiRequest(request(body), deps);
        expect(second.body).to.deep.include({ status: 'already-settled' });
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd).to.equal(40);
    });

    it('getUsage with no summary yet reports null summary and full allowance remaining', async () => {
        const res = await handleUsageLedgerApiRequest(
            request({ action: 'getUsage', uid: 'alice' }),
            makeDeps(),
        );
        expect(res.status).to.equal(200);
        expect(res.body).to.deep.include({
            ok: true,
            periodKey: PERIOD_KEY,
            allowanceMicroUsd: 50_000_000,
            summary: null,
            remainingMicroUsd: 50_000_000,
        });
    });

    it('reserve with unresolved allowance is 500 internal', async () => {
        const deps = makeDeps({
            getEntitlementDocs: async () => ({ stripe: { active: true } }),
        });
        const res = await handleUsageLedgerApiRequest(
            request({
                action: 'reserve',
                uid: 'alice',
                kind: 'compute',
                estimatedMicroUsd: 10,
            }),
            deps,
        );
        expect(res.status).to.equal(500);
        expect(res.body).to.deep.include({ ok: false, code: 'internal' });
    });

    it('accepts a JSON string body', async () => {
        const res = await handleUsageLedgerApiRequest(
            request(JSON.stringify({ action: 'getUsage', uid: 'alice' })),
            makeDeps(),
        );
        expect(res.status).to.equal(200);
    });
});
