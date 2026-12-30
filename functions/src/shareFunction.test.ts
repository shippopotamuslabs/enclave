import { expect } from 'chai';
import 'mocha';
import { USER_CONTENT_SERVICE_ACCOUNT } from './coreFunctionsRuntime';
import {
    runShareHttpRequest,
    share,
    ShareFunctionDeps,
    shareOptions,
} from './shareFunction';

const VALID_SHARE_ID = '550e8400-e29b-41d4-a716-446655440000';

function makeDeps(
    doc: Record<string, unknown> | null,
): ShareFunctionDeps & { lookedUp: string[] } {
    const lookedUp: string[] = [];
    return {
        lookedUp,
        lookup: {
            getById: async (shareId) => {
                lookedUp.push(shareId);
                return doc;
            },
        },
        // Snapshot deps present (never reached for non-v2 docs), so the
        // lookup runs before the non-v2 resolution below.
        dekStore: {} as never,
        kms: {} as never,
        storage: {} as never,
    };
}

function readyDoc(): Record<string, unknown> {
    // Legacy shape (ENC-1380): no payloadEnvelope, so non-v2 resolution applies.
    return {
        id: VALID_SHARE_ID,
        status: 'ready',
        expiresAt: Date.now() + 60_000,
    };
}

describe('shareFunction wrapper (Gen 2, ENC-1036 slice 5)', () => {
    it('pins the user-content service account, region, and public invoker in the options', () => {
        expect(USER_CONTENT_SERVICE_ACCOUNT).to.equal(
            'enclave-user-content@enclave-497101.iam.gserviceaccount.com',
        );
        expect(shareOptions.serviceAccount).to.equal(USER_CONTENT_SERVICE_ACCOUNT);
        expect(shareOptions.region).to.equal('us-central1');
        expect(shareOptions.invoker).to.equal('public');
        expect(share).to.be.a('function');
    });

    it('rejects non-GET/HEAD methods with 405 and never looks up the share', async () => {
        for (const method of ['POST', 'PUT', 'DELETE', 'PATCH']) {
            const deps = makeDeps(readyDoc());
            const res = await runShareHttpRequest(
                { method, path: `/share/${VALID_SHARE_ID}`, query: {} },
                deps,
            );
            expect(res.status, method).to.equal(405);
            expect(res.headers).to.deep.equal({ Allow: 'GET, HEAD' });
            expect(res.body).to.equal('Method Not Allowed');
            expect(deps.lookedUp).to.have.length(0);
        }
    });

    // ENC-1380: non-v2 docs never render; page form is the not-found page.
    it('returns the 404 not-found page for non-v2 docs on GET and HEAD', async () => {
        for (const method of ['GET', 'HEAD']) {
            const deps = makeDeps(readyDoc());
            const res = await runShareHttpRequest(
                { method, path: `/share/${VALID_SHARE_ID}`, query: {} },
                deps,
            );
            expect(res.status, method).to.equal(404);
            expect(res.body).to.include('Shared chat not found');
            expect(deps.lookedUp).to.deep.equal([VALID_SHARE_ID]);
        }
    });

    it('partial snapshot deps: 404 forms without a lookup, even if lookup throws', async () => {
        let lookupCalls = 0;
        const deps: ShareFunctionDeps = {
            lookup: {
                getById: async () => {
                    lookupCalls += 1;
                    throw new Error('lookup must not run');
                },
            },
        };
        const page = await runShareHttpRequest(
            { method: 'GET', path: `/share/${VALID_SHARE_ID}`, query: {} },
            deps,
        );
        expect(page.status).to.equal(404);
        expect(page.body).to.include('Shared chat not found');
        const json = await runShareHttpRequest(
            { method: 'GET', path: `/share/${VALID_SHARE_ID}`, query: { format: 'json' } },
            deps,
        );
        expect(json.status).to.equal(404);
        expect(JSON.parse(json.body)).to.deep.equal({ error: 'not_found' });
        const media = await runShareHttpRequest(
            {
                method: 'GET',
                path: `/share/${VALID_SHARE_ID}/media/some-media`,
                query: {},
            },
            deps,
        );
        expect(media.status).to.equal(404);
        expect(media.body).to.equal('Not Found');
        expect(lookupCalls).to.equal(0);
    });

    it('returns 400 for an invalid share id without a lookup', async () => {
        const deps = makeDeps(readyDoc());
        const res = await runShareHttpRequest(
            { method: 'GET', path: '/share/not-a-uuid', query: {} },
            deps,
        );
        expect(res.status).to.equal(400);
        expect(res.body).to.equal('Invalid share ID');
        expect(deps.lookedUp).to.have.length(0);
    });
});
