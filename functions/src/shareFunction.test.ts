import { expect } from 'chai';
import 'mocha';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from './coreFunctionsRuntime';
import {
    runShareHttpRequest,
    share,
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

    // Handler semantics (400/404/CSP/200 page) are covered by sharePage.test.ts;
    // this smoke test only proves GET/HEAD delegate to the handler with the deps.
    it('delegates GET and HEAD to the share handler', async () => {
        for (const method of ['GET', 'HEAD']) {
            const deps = makeDeps(readyDoc());
            const res = await runShareHttpRequest(
                { method, path: `/share/${VALID_SHARE_ID}`, query: {} },
                deps,
            );
            expect(res.status, method).to.equal(200);
            expect(deps.lookedUp).to.deep.equal([VALID_SHARE_ID]);
        }
    });
});
