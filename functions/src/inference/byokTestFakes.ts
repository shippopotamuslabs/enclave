import { createCipheriv, createDecipheriv, randomBytes } from 'node:crypto';
import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import { GCM_NONCE_BYTES, GCM_TAG_BYTES, KmsEnvelopeClient } from './byokKms';
import { BYOK_CAC_BACKUP_PROVIDER_ID, ByokVaultProviderId } from './byokProviderMatrix';
import { ByokVaultDeps } from './byokVaultHandlers';
import {
    ByokVaultCredentialRecord,
    ByokVaultStore,
    createFirestoreByokVaultStore,
} from './byokVaultStore';

/** Test-only BYOK fakes: in-memory store + fake KMS envelope + vault handler harness. */

export class InMemoryByokVaultStore implements ByokVaultStore {
    private readonly byTenant = new Map<string, Map<string, ByokVaultCredentialRecord>>();

    private tenant(uid: string): Map<string, ByokVaultCredentialRecord> {
        let found = this.byTenant.get(uid);
        if (!found) {
            found = new Map();
            this.byTenant.set(uid, found);
        }
        return found;
    }

    async put(uid: string, record: ByokVaultCredentialRecord): Promise<void> {
        this.tenant(uid).set(record.id, { ...record });
    }

    async get(uid: string, id: string): Promise<ByokVaultCredentialRecord | undefined> {
        const found = this.byTenant.get(uid)?.get(id);
        return found ? { ...found } : undefined;
    }

    async listByProvider(
        uid: string,
        provider: ByokVaultProviderId,
    ): Promise<ByokVaultCredentialRecord[]> {
        return [...(this.byTenant.get(uid)?.values() ?? [])]
            .filter((record) => record.provider === provider)
            .map((record) => ({ ...record }));
    }

    async getNewestCacBackup(
        uid: string,
    ): Promise<ByokVaultCredentialRecord | undefined> {
        // Ties keep the first maximum; any maximum satisfies the port contract.
        let newest: ByokVaultCredentialRecord | undefined;
        for (const record of this.byTenant.get(uid)?.values() ?? []) {
            if (record.provider !== BYOK_CAC_BACKUP_PROVIDER_ID) {
                continue;
            }
            if (!newest || record.createdAtMs > newest.createdAtMs) {
                newest = record;
            }
        }
        return newest ? { ...newest } : undefined;
    }

    async delete(uid: string, id: string): Promise<boolean> {
        return this.byTenant.get(uid)?.delete(id) ?? false;
    }

    async deleteCacBackups(
        uid: string,
        exceptCredentialId?: string,
    ): Promise<number> {
        const tenant = this.byTenant.get(uid);
        if (!tenant) {
            return 0;
        }
        let deletedCount = 0;
        for (const [id, record] of [...tenant]) {
            if (
                record.provider === BYOK_CAC_BACKUP_PROVIDER_ID &&
                id !== exceptCredentialId
            ) {
                tenant.delete(id);
                deletedCount += 1;
            }
        }
        return deletedCount;
    }
}

/** Forwards every store method to `inner` unless overridden. */
export function delegatingByokVaultStore(
    inner: ByokVaultStore,
    overrides: Partial<ByokVaultStore> = {},
): ByokVaultStore {
    return {
        put: overrides.put ?? ((uid, record) => inner.put(uid, record)),
        get: overrides.get ?? ((uid, id) => inner.get(uid, id)),
        listByProvider:
            overrides.listByProvider ?? ((uid, provider) => inner.listByProvider(uid, provider)),
        getNewestCacBackup:
            overrides.getNewestCacBackup ?? ((uid) => inner.getNewestCacBackup(uid)),
        delete: overrides.delete ?? ((uid, id) => inner.delete(uid, id)),
        deleteCacBackups:
            overrides.deleteCacBackups ??
            ((uid, exceptCredentialId) => inner.deleteCacBackups(uid, exceptCredentialId)),
    };
}

/** Test fake: AES-256-GCM wrap under a caller-held master key. */
export function createFakeKmsEnvelopeClient(masterKey: Buffer): KmsEnvelopeClient {
    if (masterKey.length !== 32) {
        throw new Error('BYOK vault fake KMS: master key must be 32 bytes.');
    }
    const wrap = (plaintext: Buffer): Buffer => {
        const nonce = randomBytes(GCM_NONCE_BYTES);
        const cipher = createCipheriv('aes-256-gcm', masterKey, nonce);
        const ciphertext = Buffer.concat([cipher.update(plaintext), cipher.final()]);
        return Buffer.concat([nonce, cipher.getAuthTag(), ciphertext]);
    };
    const unwrap = (wrapped: Buffer): Buffer => {
        const nonce = wrapped.subarray(0, GCM_NONCE_BYTES);
        const tag = wrapped.subarray(GCM_NONCE_BYTES, GCM_NONCE_BYTES + GCM_TAG_BYTES);
        const ciphertext = wrapped.subarray(GCM_NONCE_BYTES + GCM_TAG_BYTES);
        const decipher = createDecipheriv('aes-256-gcm', masterKey, nonce);
        decipher.setAuthTag(tag);
        return Buffer.concat([decipher.update(ciphertext), decipher.final()]);
    };
    return {
        async wrapDek(dek) {
            return wrap(dek);
        },
        async unwrapDek(wrappedDek) {
            return unwrap(wrappedDek);
        },
    };
}

export const FAKE_BYOK_API_KEY = 'sk-' + 'test-byok-key-do-not-log';
export const FAKE_CAC_PASSWORD = 'cac-mcp-test-password-do-not-log';
export const FAKE_VALID_TOKEN = 'valid-' + 'token';
export const FAKE_VALID_AUTH_HEADER = 'Bearer ' + FAKE_VALID_TOKEN;

export class FakeVaultRequest extends EventEmitter {
    method?: string = 'POST';
    headers: { authorization?: string } = { authorization: FAKE_VALID_AUTH_HEADER };
    body: unknown;

    constructor(
        overrides: {
            method?: string;
            headers?: { authorization?: string };
            body?: unknown;
        } = {},
    ) {
        super();
        Object.assign(this, overrides);
        if (overrides.headers) {
            this.headers = overrides.headers;
        }
        if (overrides.body !== undefined) {
            this.body = overrides.body;
        }
    }
}

export class FakeVaultResponse extends EventEmitter {
    statusCode = 0;
    headersSent = false;
    jsonBody: unknown;
    ended = false;

    status(code: number): this {
        this.statusCode = code;
        return this;
    }

    json(body: unknown): void {
        this.jsonBody = body;
        this.headersSent = true;
    }

    writeHead(): void {
        this.headersSent = true;
    }

    write(): boolean {
        this.headersSent = true;
        return true;
    }

    end(): void {
        this.ended = true;
        this.headersSent = true;
    }

    errorBody(): { error: { code: string; message: string } } {
        return this.jsonBody as { error: { code: string; message: string } };
    }

    expectNoApiKey(): void {
        expect(JSON.stringify(this.jsonBody ?? '')).to.not.include(FAKE_BYOK_API_KEY);
    }
}

export function makeFakeByokVaultDeps(overrides: Partial<ByokVaultDeps> = {}): {
    deps: ByokVaultDeps;
    store: InMemoryByokVaultStore;
} {
    const store = new InMemoryByokVaultStore();
    let sequence = 0;
    const deps: ByokVaultDeps = {
        verifyIdToken: async (idToken) => {
            if (idToken === FAKE_VALID_TOKEN) {
                return { uid: 'user-a' };
            }
            if (idToken === 'token-b') {
                return { uid: 'user-b' };
            }
            throw Object.assign(new Error('bad token'), { code: 'auth/invalid' });
        },
        assertEntitled: async (uid) => {
            if (uid !== 'user-a' && uid !== 'user-b') {
                throw Object.assign(new Error('no entitlement'), {
                    code: 'permission-denied',
                });
            }
        },
        rateLimiter: new InMemoryCallableRateLimiter(),
        store,
        kms: createFakeKmsEnvelopeClient(randomBytes(32)),
        nowMs: () => 1_700_000_000_000,
        newId: () => `cred-${++sequence}`,
        ...overrides,
    };
    return { deps, store };
}

export function countingByokVaultStore(inner: InMemoryByokVaultStore): {
    store: ByokVaultStore;
    calls: { put: number; get: number; delete: number };
} {
    const calls = { put: 0, get: 0, delete: 0 };
    const store = delegatingByokVaultStore(inner, {
        put: async (uid, record) => {
            calls.put += 1;
            return inner.put(uid, record);
        },
        get: async (uid, id) => {
            calls.get += 1;
            return inner.get(uid, id);
        },
        delete: async (uid, id) => {
            calls.delete += 1;
            return inner.delete(uid, id);
        },
    });
    return { store, calls };
}

export function fakeVaultRequest(
    body: unknown,
    headers?: { authorization?: string },
): FakeVaultRequest {
    return new FakeVaultRequest({
        body,
        ...(headers ? { headers } : {}),
    });
}

export function makeFakeVaultFirestore() {
    const touched: {
        collection: number;
        doc: number;
        setData?: Record<string, unknown>;
        snapData?: Record<string, unknown>;
    } = { collection: 0, doc: 0 };
    const docRef = {
        set: async (data?: Record<string, unknown>): Promise<void> => {
            touched.setData = data;
        },
        get: async (): Promise<{ exists: boolean; data: () => Record<string, unknown> | undefined }> => ({
            exists: touched.snapData !== undefined,
            data: () => touched.snapData,
        }),
        delete: async (): Promise<void> => undefined,
    };
    const credentialCollection = {
        doc: (_id: string) => {
            touched.doc += 1;
            return docRef;
        },
    };
    const userDoc = {
        collection: (_name: string) => credentialCollection,
    };
    const usersCollection = {
        doc: (_id: string) => {
            touched.doc += 1;
            return userDoc;
        },
    };
    const firestore = {
        collection: (_name: string) => {
            touched.collection += 1;
            return usersCollection;
        },
    };
    return {
        firestore: firestore as unknown as Parameters<
            typeof createFirestoreByokVaultStore
        >[0],
        touched,
    };
}
