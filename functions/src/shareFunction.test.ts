import { expect } from 'chai';
import 'mocha';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from './coreFunctionsRuntime';
import { share } from './index';
import {
    runShareHttpRequest,
    ShareFunctionDeps,
    shareOptions,
} from './shareFunction';

const VALID_SHARE_ID = '550e8400-e29b-41d4-a716-446655440000';
const BUCKET_NAME = 'enclave-497101.firebasestorage.app';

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
        resolveBucketName: () => BUCKET_NAME,
    };
}

function readyDoc(): Record<string, unknown> {
    return {
        id: VALID_SHARE_ID,
        expiresAt: Date.now() + 60_000,
        encryptedPayload: 'AAAA',
        iv: 'AAAAAAAAAAAAAAAA',
    };
}

describe('shareFunction wrapper (Gen 2, ENC-1036 slice 5)', () => {
    it('pins the core service account, region, and public invoker in the options', () => {
        expect(CORE_FUNCTIONS_SERVICE_ACCOUNT).to.equal(
            'enclave-functions-core@enclave-497101.iam.gserviceaccount.com',
        );
        expect(shareOptions.serviceAccount).to.equal(CORE_FUNCTIONS_SERVICE_ACCOUNT);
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

    it('preserves handler behavior: invalid share id returns 400', async () => {
        const deps = makeDeps(readyDoc());
        const res = await runShareHttpRequest(
            { method: 'GET', path: '/share/not-a-uuid', query: {} },
            deps,
        );
        expect(res.status).to.equal(400);
        expect(res.body).to.equal('Invalid share ID');
        expect(deps.lookedUp).to.have.length(0);
    });

    it('preserves handler behavior: pending share returns 404 with strict CSP headers', async () => {
        const deps = makeDeps({
            ...readyDoc(),
            status: 'pending',
            encryptedPayload: '',
            iv: '',
        });
        const res = await runShareHttpRequest(
            { method: 'GET', path: `/share/${VALID_SHARE_ID}`, query: {} },
            deps,
        );
        expect(res.status).to.equal(404);
        expect(res.headers['Content-Security-Policy']).to.include("default-src 'none'");
        expect(res.headers['Content-Security-Policy']).to.include("script-src 'nonce-");
        expect(res.headers['Referrer-Policy']).to.equal('no-referrer');
        expect(res.body).to.include('Shared chat not found');
        expect(deps.lookedUp).to.deep.equal([VALID_SHARE_ID]);
    });

    it('preserves handler behavior: expired share returns 404', async () => {
        const deps = makeDeps({ ...readyDoc(), expiresAt: 1000 });
        const res = await runShareHttpRequest(
            { method: 'GET', path: `/share/${VALID_SHARE_ID}`, query: {} },
            deps,
        );
        expect(res.status).to.equal(404);
        expect(res.body).to.include('Shared chat not found');
    });

    it('preserves handler behavior: ready share returns 200 page for GET and HEAD', async () => {
        for (const method of ['GET', 'HEAD']) {
            const deps = makeDeps(readyDoc());
            const res = await runShareHttpRequest(
                { method, path: `/share/${VALID_SHARE_ID}`, query: {} },
                deps,
            );
            expect(res.status, method).to.equal(200);
            expect(res.headers['Content-Security-Policy']).to.include("default-src 'none'");
            expect(res.headers['X-Content-Type-Options']).to.equal('nosniff');
            expect(res.body).to.include('Shared Chat - Enclave');
            expect(res.body).to.include(VALID_SHARE_ID);
            expect(res.body).to.include(BUCKET_NAME);
            expect(deps.lookedUp).to.deep.equal([VALID_SHARE_ID]);
        }
    });
});
