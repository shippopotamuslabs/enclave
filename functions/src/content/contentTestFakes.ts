import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import { createFakeKmsEnvelopeClient } from '../inference/byokTestFakes';
import { CallableRateLimiter, CallableRateLimitPolicy } from '../security/callableGuard';
import { ContentDocStore, StoredField } from './contentDocStore';
import { ContentFunctionsDeps } from './contentFunctions';
import { UserDekStore } from './userDekStore';

/** Shared harness for contentFunctions.test.ts and contentBatchChunk.test.ts. */

const AUTH_HEADER = 'Bearer ' + 'tok-a';

export class FakeRequest extends EventEmitter {
    method?: string = 'POST';
    headers: { authorization?: string } = { authorization: AUTH_HEADER };
    body: unknown;
    constructor(o: { headers?: { authorization?: string }; body?: unknown } = {}) {
        super();
        if (o.headers) this.headers = o.headers;
        if (o.body !== undefined) this.body = o.body;
    }
}

export class FakeResponse extends EventEmitter {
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

export class InMemoryDekStore implements UserDekStore {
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

export class InMemoryDocStore implements ContentDocStore {
    readonly map = new Map<string, StoredField>();
    /** Entity ids whose putField throws a coded store error. */
    readonly failPutFor = new Set<string>();
    /** Entity ids whose getField throws a coded store error. */
    readonly failGetFor = new Set<string>();
    private key(uid: string, c: string, id: string, f: string): string { return `${uid}|${c}|${id}|${f}`; }
    async putField(uid: string, c: string, id: string, f: string, env: string, hash: string, _atMs: number) {
        if (this.failPutFor.has(id)) {
            throw Object.assign(new Error('store down'), { code: 'store/unavailable' });
        }
        this.map.set(this.key(uid, c, id, f), { envelope: env, contentHashSha3Hex: hash });
    }
    async getField(uid: string, c: string, id: string, f: string): Promise<StoredField | undefined> {
        if (this.failGetFor.has(id)) {
            throw Object.assign(new Error('store down'), { code: 'store/unavailable' });
        }
        return this.map.get(this.key(uid, c, id, f));
    }
}

export class CountingRateLimiter implements CallableRateLimiter {
    charges = 0;
    async assertAndRecord(): Promise<void> { this.charges += 1; }
    async recordAttempts(_uid: string, _policy: CallableRateLimitPolicy, count: number): Promise<void> {
        this.charges += count;
    }
}

export type ContentHandler = (
    req: FakeRequest, res: FakeResponse, deps: ContentFunctionsDeps,
) => Promise<void>;

export function makeDeps(options: { rateLimiter?: CallableRateLimiter } = {}) {
    const dekStore = new InMemoryDekStore();
    const docStore = new InMemoryDocStore();
    const rateLimiter = options.rateLimiter ?? new CountingRateLimiter();
    const base = createFakeKmsEnvelopeClient(Buffer.alloc(32, 0xab));
    const counter = { unwraps: 0 };
    const deps: ContentFunctionsDeps = {
        verifyIdToken: async (token) => {
            if (token === 'tok-a') return { uid: 'user-a' };
            throw Object.assign(new Error('bad token'), { code: 'auth/invalid' });
        },
        assertEntitled: async () => undefined,
        rateLimiter,
        dekStore, docStore,
        kms: {
            wrapDek: (dek) => base.wrapDek(dek),
            unwrapDek: async (wrapped) => { counter.unwraps += 1; return base.unwrapDek(wrapped); },
        },
        nowMs: () => 1_700_000_000_000,
    };
    return { deps, dekStore, docStore, counter, rateLimiter };
}

export async function call(
    handler: ContentHandler, deps: ContentFunctionsDeps, body: unknown,
    headers?: { authorization?: string },
): Promise<FakeResponse> {
    const res = new FakeResponse();
    await handler(new FakeRequest({ body, ...(headers ? { headers } : {}) }), res, deps);
    return res;
}

export const expectError = (res: FakeResponse, status: number, code: string) => {
    expect(res.statusCode).to.equal(status);
    expect(res.errorCode()).to.equal(code);
};
