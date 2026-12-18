import { expect } from 'chai';
import 'mocha';
import type { CallableRequest } from 'firebase-functions/v2/https';
import {
    CORE_FUNCTIONS_SERVICE_ACCOUNT,
    runInitSharedChatUpload,
    runUploadSharedChat,
    sharedChatCallOptions,
    SharedChatCallableDeps,
} from './sharedChatCallables';
import {
    InMemorySharedChatRepository,
    UploadSharedChatRequest,
} from './sharedChatUpload';

const VALID_SHARE_ID = '550e8400-e29b-41d4-a716-446655440000';
const VALID_PAYLOAD = Buffer.from('encrypted-chat-payload').toString('base64');
const VALID_IV = Buffer.alloc(12, 7).toString('base64');
const VALID_SALT = Buffer.alloc(16, 3).toString('base64');

function makeDeps(
    overrides: Partial<SharedChatCallableDeps> = {},
): SharedChatCallableDeps & { repository: InMemorySharedChatRepository } {
    const repository = new InMemorySharedChatRepository();
    return {
        repository,
        assertEntitled: async () => {},
        generateShareId: () => VALID_SHARE_ID,
        ...overrides,
    } as SharedChatCallableDeps & { repository: InMemorySharedChatRepository };
}

function makeRequest(
    uid: string | null,
    data: unknown = {},
): CallableRequest<UploadSharedChatRequest> {
    return {
        data,
        auth: uid === null ? undefined : { uid, token: {} },
        rawRequest: {},
    } as unknown as CallableRequest<UploadSharedChatRequest>;
}

async function expectHttpsError(
    fn: () => Promise<unknown>,
    expectedCode: string,
): Promise<void> {
    try {
        await fn();
        expect.fail(`Expected HttpsError(${expectedCode}) to be thrown`);
    } catch (e: unknown) {
        expect((e as { code?: string }).code).to.equal(expectedCode);
    }
}

describe('sharedChatCallables (Gen 2, ENC-1036 slice 1)', () => {
    it('pins the core service account and region in the callable options', () => {
        expect(CORE_FUNCTIONS_SERVICE_ACCOUNT).to.equal(
            'enclave-functions-core@enclave-497101.iam.gserviceaccount.com',
        );
        expect(sharedChatCallOptions.serviceAccount).to.equal(
            CORE_FUNCTIONS_SERVICE_ACCOUNT,
        );
        expect(sharedChatCallOptions.region).to.equal('us-central1');
    });

    it('init rejects an unauthenticated v2 request', async () => {
        const deps = makeDeps();
        await expectHttpsError(
            () => runInitSharedChatUpload(makeRequest(null), deps),
            'unauthenticated',
        );
        expect(deps.repository.saved).to.have.length(0);
    });

    it('init creates a pending share for the v2 caller uid after the entitlement check', async () => {
        const entitledFor: string[] = [];
        const deps = makeDeps({
            assertEntitled: async (uid) => {
                entitledFor.push(uid);
            },
        });
        const res = await runInitSharedChatUpload(makeRequest('owner-uid'), deps);
        expect(res.shareId).to.equal(VALID_SHARE_ID);
        expect(entitledFor).to.deep.equal(['owner-uid']);
        const doc = deps.repository.getById(VALID_SHARE_ID)!;
        expect(doc.ownerId).to.equal('owner-uid');
        expect(doc.status).to.equal('pending');
    });

    it('init propagates an entitlement failure and writes nothing', async () => {
        const deps = makeDeps({
            assertEntitled: async () => {
                const err = new Error('not entitled') as Error & { code?: string };
                err.code = 'permission-denied';
                throw err;
            },
        });
        await expectHttpsError(
            () => runInitSharedChatUpload(makeRequest('owner-uid'), deps),
            'permission-denied',
        );
        expect(deps.repository.saved).to.have.length(0);
    });

    it('upload rejects an unauthenticated v2 request', async () => {
        const deps = makeDeps();
        await expectHttpsError(
            () =>
                runUploadSharedChat(
                    makeRequest(null, {
                        encryptedPayload: VALID_PAYLOAD,
                        iv: VALID_IV,
                        salt: VALID_SALT,
                        mediaPaths: [],
                    }),
                    deps,
                ),
            'unauthenticated',
        );
    });

    it('upload finalizes a share from req.data for the v2 caller uid', async () => {
        const deps = makeDeps();
        const res = await runUploadSharedChat(
            makeRequest('owner-uid', {
                encryptedPayload: VALID_PAYLOAD,
                iv: VALID_IV,
                salt: VALID_SALT,
                mediaPaths: [],
            }),
            deps,
        );
        expect(res.shareId).to.equal(VALID_SHARE_ID);
        const doc = deps.repository.getById(VALID_SHARE_ID)!;
        expect(doc.ownerId).to.equal('owner-uid');
        expect(doc.status).to.equal('ready');
    });
});
