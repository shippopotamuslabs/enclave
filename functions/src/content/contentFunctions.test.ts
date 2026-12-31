import { createHash } from 'node:crypto';
import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import 'mocha';
import { createEntitlementRequiredError } from '../entitlement/assertEntitled';
import { createFakeKmsEnvelopeClient } from '../inference/byokTestFakes';
import { ContentDocStore, StoredField } from './contentDocStore';
import { USER_CONTENT_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import { contentFunctionOptions, ContentFunctionsDeps, handleUserContentDecrypt, handleUserContentEncrypt, handleUserContentEnroll } from './contentFunctions';
import { UserDekStore } from './userDekStore';

/** ENC-1362: handler tests for user-content enroll/encrypt/decrypt. */

const PLAINTEXT = 'hello secret content xyz-1362';
const ENC_BODY = { collection: 'messages', entityId: 'entity-1', plaintext: PLAINTEXT };
const tick = async (): Promise<void> => undefined;

class FakeRequest extends EventEmitter {
    method?: string = 'POST';
    headers: { authorization?: string } = { authorization: 'Bearer tok-a' };
    body: unknown;
    constructor(o: { headers?: { authorization?: string }; body?: unknown } = {}) {
        super();
        if (o.headers) this.headers = o.headers;
        if (o.body !== undefined) this.body = o.body;
    }
}

class FakeResponse extends EventEmitter {
    statusCode = 0;
    headersSent = false;
    jsonBody: unknown;
    status(code: number): this { this.statusCode = code; return this; }
    json(body: unknown): void { this.jsonBody = body; this.headersSent = true; }
    writeHead(): void { this.headersSent = true; }
    write(): boolean { this.headersSent = true; return true; }
    end(): void { this.headersSent = true; }
    errorCode(): string { return (this.jsonBody as { error: { code: string } }).error.code; }
}

class InMemoryDekStore implements UserDekStore {
    private readonly map = new Map<string, string>();
    async getWrappedDek(uid: string): Promise<string | undefined> { return this.map.get(uid); }
    async putWrappedDekIfAbsent(uid: string, wrapped: string): Promise<string> {
        const existing = this.map.get(uid);
        if (existing !== undefined) return existing;
        this.map.set(uid, wrapped);
        return wrapped;
    }
    async deleteWrappedDek(uid: string): Promise<void> { this.map.delete(uid); }
}

class InMemoryDocStore implements ContentDocStore {
    readonly map = new Map<string, StoredField>();
    private key(uid: string, c: string, id: string, f: string): string { return `${uid}|${c}|${id}|${f}`; }
    async putField(uid: string, c: string, id: string, f: string, env: string, hash: string, _atMs: number) {
        this.map.set(this.key(uid, c, id, f), { envelope: env, contentHashSha3Hex: hash });
    }
    async getField(uid: string, c: string, id: string, f: string): Promise<StoredField | undefined> {
        return this.map.get(this.key(uid, c, id, f));
    }
}

type Handler = (req: FakeRequest, res: FakeResponse, deps: ContentFunctionsDeps) => Promise<void>;

function makeDeps() {
    const dekStore = new InMemoryDekStore();
    const docStore = new InMemoryDocStore();
    const deps: ContentFunctionsDeps = {
        verifyIdToken: async (token) => {
            if (token === 'tok-a') return { uid: 'user-a' };
            throw Object.assign(new Error('bad token'), { code: 'auth/invalid' });
        },
        assertEntitled: async () => undefined,
        rateLimiter: { assertAndRecord: tick },
        dekStore, docStore,
        kms: createFakeKmsEnvelopeClient(Buffer.alloc(32, 0xab)),
        nowMs: () => 1_700_000_000_000,
    };
    return { deps, dekStore, docStore };
}

async function call(
    handler: Handler, deps: ContentFunctionsDeps, body: unknown,
    headers?: { authorization?: string },
): Promise<FakeResponse> {
    const res = new FakeResponse();
    await handler(new FakeRequest({ body, ...(headers ? { headers } : {}) }), res, deps);
    return res;
}

const dec = (entityId: string) => ({ collection: 'messages', entityId });
const expectError = (res: FakeResponse, status: number, code: string) => {
    expect(res.statusCode).to.equal(status);
    expect(res.errorCode()).to.equal(code);
};

describe('userContent functions (ENC-1362)', () => {
    it('pins the dedicated user-content service account (ENC-1382)', () => {
        expect(USER_CONTENT_SERVICE_ACCOUNT).to.equal(
            'enclave-user-content@enclave-497101.iam.gserviceaccount.com',
        );
        expect(contentFunctionOptions.serviceAccount).to.equal(USER_CONTENT_SERVICE_ACCOUNT);
        expect(contentFunctionOptions.region).to.equal('us-central1');
        expect(contentFunctionOptions.invoker).to.equal('public');
    });
    it('enroll: 200 created:true, second enroll created:false', async () => {
        const { deps } = makeDeps();
        const first = await call(handleUserContentEnroll, deps, {});
        expect(first.statusCode).to.equal(200);
        expect(first.jsonBody).to.deep.equal({ enrolled: true, created: true });
        const second = await call(handleUserContentEnroll, deps, {});
        expect(second.jsonBody).to.deep.equal({ enrolled: true, created: false });
    });
    it('encrypt before enroll: 409 not_enrolled', async () => {
        const { deps } = makeDeps();
        expectError(await call(handleUserContentEncrypt, deps, ENC_BODY), 409, 'not_enrolled');
    });
    it('encrypt stores ciphertext only; hash matches sha3-256 recompute', async () => {
        const { deps, docStore } = makeDeps();
        await call(handleUserContentEnroll, deps, {});
        const res = await call(handleUserContentEncrypt, deps, ENC_BODY);
        expect(res.statusCode).to.equal(200);
        const stored = await docStore.getField('user-a', 'messages', 'entity-1', 'body');
        expect(stored?.envelope.startsWith('PCENC:v2:kms:')).to.equal(true);
        expect(stored?.envelope).to.not.include(PLAINTEXT);
        const expected = createHash('sha3-256').update(PLAINTEXT).digest('hex');
        const body = res.jsonBody as { contentHashSha3Hex: string; field: string };
        expect(body.contentHashSha3Hex).to.equal(expected);
        expect(body.field).to.equal('body');
        expect(stored?.contentHashSha3Hex).to.equal(expected);
    });
    it('decrypt round-trips the exact plaintext', async () => {
        const { deps } = makeDeps();
        await call(handleUserContentEnroll, deps, {});
        await call(handleUserContentEncrypt, deps, ENC_BODY);
        const res = await call(handleUserContentDecrypt, deps, dec('entity-1'));
        expect(res.statusCode).to.equal(200);
        expect(res.jsonBody).to.deep.equal({ plaintext: PLAINTEXT });
    });
    it('unauthenticated: missing and bad token both 401 on enroll', async () => {
        const { deps } = makeDeps();
        for (const headers of [{}, { authorization: 'Bearer tok-bad' }]) {
            expectError(await call(handleUserContentEnroll, deps, {}, headers), 401, 'unauthenticated');
        }
    });
    it('invalid collection and invalid entityId: 400 invalid_request', async () => {
        const { deps } = makeDeps();
        await call(handleUserContentEnroll, deps, {});
        for (const body of [{ ...ENC_BODY, collection: 'secrets' }, { ...ENC_BODY, entityId: 'bad/id' }]) {
            expectError(await call(handleUserContentEncrypt, deps, body), 400, 'invalid_request');
        }
    });
    it('decrypt of a missing doc: 404 content_not_found', async () => {
        const { deps } = makeDeps();
        await call(handleUserContentEnroll, deps, {});
        expectError(await call(handleUserContentDecrypt, deps, dec('nope-1')), 404, 'content_not_found');
    });
    it('crypto-shred: deleted DEK makes decrypt return 409 not_enrolled', async () => {
        const { deps, dekStore } = makeDeps();
        await call(handleUserContentEnroll, deps, {});
        await call(handleUserContentEncrypt, deps, ENC_BODY);
        await dekStore.deleteWrappedDek('user-a');
        expectError(await call(handleUserContentDecrypt, deps, dec('entity-1')), 409, 'not_enrolled');
    });
    it('AAD binding: envelope copied to another entity fails decrypt with 400', async () => {
        const { deps, docStore } = makeDeps();
        await call(handleUserContentEnroll, deps, {});
        await call(handleUserContentEncrypt, deps, ENC_BODY);
        const stored = await docStore.getField('user-a', 'messages', 'entity-1', 'body');
        await docStore.putField('user-a', 'messages', 'entity-2', 'body',
            stored!.envelope, stored!.contentHashSha3Hex ?? '', deps.nowMs());
        expectError(await call(handleUserContentDecrypt, deps, dec('entity-2')), 400, 'decrypt_failed');
    });
    it('reserved field names: 400 invalid_request', async () => {
        const { deps } = makeDeps();
        await call(handleUserContentEnroll, deps, {});
        for (const field of ['contentUpdatedAtMs', 'bodyContentHashSha3Hex']) {
            expectError(await call(handleUserContentEncrypt, deps, { ...ENC_BODY, field }), 400, 'invalid_request');
        }
    });
    it('non-entitled: enroll/encrypt/decrypt each return 403 entitlement_required (ENC-1384)', async () => {
        const { deps, dekStore } = makeDeps();
        deps.assertEntitled = async () => { throw createEntitlementRequiredError(); };
        expectError(await call(handleUserContentEnroll, deps, {}), 403, 'entitlement_required');
        expect(await dekStore.getWrappedDek('user-a')).to.equal(undefined);
        expectError(await call(handleUserContentEncrypt, deps, ENC_BODY), 403, 'entitlement_required');
        expectError(await call(handleUserContentDecrypt, deps, dec('entity-1')), 403, 'entitlement_required');
    });
    it('entitled: assertEntitled receives the verified uid (ENC-1384)', async () => {
        const { deps } = makeDeps();
        const seen: string[] = [];
        deps.assertEntitled = async (uid) => { seen.push(uid); };
        await call(handleUserContentEnroll, deps, {});
        expect(seen).to.deep.equal(['user-a']);
    });
    it('gate failure: rate limiter throw returns 500 internal', async () => {
        const { deps } = makeDeps();
        deps.rateLimiter = { assertAndRecord: async () => { throw new Error('boom'); } };
        expectError(await call(handleUserContentEnroll, deps, {}), 500, 'internal');
    });
    it('unwrap failure: decrypt returns 500 internal, not 400', async () => {
        const { deps } = makeDeps();
        const base = createFakeKmsEnvelopeClient(Buffer.alloc(32, 0xab));
        deps.kms = base;
        await call(handleUserContentEnroll, deps, {});
        await call(handleUserContentEncrypt, deps, ENC_BODY);
        deps.kms = {
            wrapDek: (dek) => base.wrapDek(dek),
            unwrapDek: async () => { throw new Error('kms down'); },
        };
        expectError(await call(handleUserContentDecrypt, deps, dec('entity-1')), 500, 'internal');
    });
});
