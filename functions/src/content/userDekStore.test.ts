import { expect } from 'chai';
import * as admin from 'firebase-admin';
import 'mocha';
import { createFakeKmsEnvelopeClient } from '../inference/byokTestFakes';
import {
    AadParts,
    decryptUserContent,
    encryptUserContent,
    withUserDek,
} from './contentEnvelope';
import {
    CONTENT_DEK_COLLECTION,
    CONTENT_DEK_DOC_ID,
    createFirestoreUserDekStore,
    enrollUserDek,
    USER_DEK_CREATED_FIELD,
    USER_DEK_FIELD,
    UserDekStore,
} from './userDekStore';

/** User DEK store tests (ENC-1366): enroll lifecycle, concurrency, Firestore adapter. */

// Fixed 32-byte test master key for the fake KMS client.
const TEST_MASTER_KEY = Buffer.alloc(32, 0xab);
const AAD: AadParts = {
    uid: 'user-a',
    collection: 'messages',
    field: 'body',
    entityId: 'entity-1',
};

class InMemoryUserDekStore implements UserDekStore {
    protected readonly wrappedByUid = new Map<string, string>();
    protected readonly createdByUid = new Map<string, number>();

    async getWrappedDek(uid: string): Promise<string | undefined> {
        return this.wrappedByUid.get(uid);
    }

    async putWrappedDekIfAbsent(
        uid: string,
        wrappedDekB64: string,
        createdAtMs: number,
    ): Promise<string> {
        // No await between the check and the set, so this is atomic.
        const existing = this.wrappedByUid.get(uid);
        if (existing !== undefined && existing.length > 0) {
            return existing;
        }
        this.wrappedByUid.set(uid, wrappedDekB64);
        this.createdByUid.set(uid, createdAtMs);
        return wrappedDekB64;
    }

    async deleteWrappedDek(uid: string): Promise<void> {
        this.wrappedByUid.delete(uid);
        this.createdByUid.delete(uid);
    }

    createdAtMs(uid: string): number | undefined {
        return this.createdByUid.get(uid);
    }
}

class YieldingGetUserDekStore extends InMemoryUserDekStore {
    override async getWrappedDek(uid: string): Promise<string | undefined> {
        await new Promise<void>((resolve) => setImmediate(resolve));
        return super.getWrappedDek(uid);
    }
}

describe('userDekStore enroll lifecycle', () => {
    it('enroll is idempotent, shred removes the DEK, re-enroll mints a new one', async () => {
        const kms = createFakeKmsEnvelopeClient(TEST_MASTER_KEY);
        const store = new InMemoryUserDekStore();
        const nowMs = () => 1_700_000_000_000;

        const first = await enrollUserDek(store, kms, 'user-a', nowMs);
        expect(first.created).to.equal(true);
        expect(first.wrappedDekB64.length).to.be.greaterThan(0);
        expect(await store.getWrappedDek('user-a')).to.equal(first.wrappedDekB64);
        expect(store.createdAtMs('user-a')).to.equal(1_700_000_000_000);

        const second = await enrollUserDek(store, kms, 'user-a', nowMs);
        expect(second.created).to.equal(false);
        expect(second.wrappedDekB64).to.equal(first.wrappedDekB64);

        await store.deleteWrappedDek('user-a');
        expect(await store.getWrappedDek('user-a')).to.equal(undefined);

        const third = await enrollUserDek(store, kms, 'user-a', nowMs);
        expect(third.created).to.equal(true);
        expect(third.wrappedDekB64).to.not.equal(first.wrappedDekB64);
        expect(await store.getWrappedDek('user-a')).to.equal(third.wrappedDekB64);
    });

    it('enrolled DEK decrypts content sealed under it via withUserDek', async () => {
        const kms = createFakeKmsEnvelopeClient(TEST_MASTER_KEY);
        const store = new InMemoryUserDekStore();
        const enrolled = await enrollUserDek(store, kms, 'user-a', () => 42);

        const envelope = await withUserDek(kms, enrolled.wrappedDekB64, (dek) =>
            encryptUserContent(dek, AAD, 'sealed under enrolled dek').envelope,
        );
        const opened = await withUserDek(kms, enrolled.wrappedDekB64, (dek) =>
            decryptUserContent(dek, AAD, envelope).toString('utf8'),
        );
        expect(opened).to.equal('sealed under enrolled dek');
    });
});

describe('userDekStore enroll concurrency', () => {
    it('two concurrent enrolls converge on one created DEK', async () => {
        const kms = createFakeKmsEnvelopeClient(TEST_MASTER_KEY);
        const store = new YieldingGetUserDekStore();
        const nowMs = () => 1_700_000_000_000;

        const [first, second] = await Promise.all([
            enrollUserDek(store, kms, 'user-a', nowMs),
            enrollUserDek(store, kms, 'user-a', nowMs),
        ]);

        expect(first.wrappedDekB64).to.equal(second.wrappedDekB64);
        expect([first.created, second.created].filter(Boolean)).to.have.lengthOf(1);
        expect(await store.getWrappedDek('user-a')).to.equal(first.wrappedDekB64);
    });
});

type FakeDocData = Record<string, unknown>;

interface FakeSnapshot {
    exists: boolean;
    data(): FakeDocData | undefined;
}

const userPath = (uid: string) => `users/${uid}`;
const dekPath = (uid: string) =>
    `users/${uid}/${CONTENT_DEK_COLLECTION}/${CONTENT_DEK_DOC_ID}`;

class FakeDocumentReference {
    constructor(
        private readonly harness: FakeFirestoreHarness,
        readonly path: string,
    ) {}

    async get(): Promise<FakeSnapshot> {
        const data = this.harness.docs.get(this.path);
        return {
            exists: data !== undefined,
            data: () => (data ? { ...data } : undefined),
        };
    }

    async set(data: FakeDocData, options?: { merge?: boolean }): Promise<void> {
        this.harness.applySet(this.path, data, options);
    }

    async update(payload: FakeDocData): Promise<void> {
        this.harness.applyUpdate(this.path, payload);
    }

    async delete(): Promise<void> {
        this.harness.deletes.push(this.path);
        this.harness.docs.delete(this.path);
    }
}

class FakeTransaction {
    constructor(private readonly harness: FakeFirestoreHarness) {}

    async get(ref: FakeDocumentReference): Promise<FakeSnapshot> {
        return ref.get();
    }

    set(
        ref: FakeDocumentReference,
        data: FakeDocData,
        options?: { merge?: boolean },
    ): void {
        this.harness.applySet(ref.path, data, options);
    }

    create(ref: FakeDocumentReference, data: FakeDocData): void {
        if (this.harness.docs.has(ref.path)) {
            throw Object.assign(new Error('already exists'), {
                code: 'already-exists',
            });
        }
        this.harness.creates.push({ path: ref.path, data: { ...data } });
        this.harness.docs.set(ref.path, { ...data });
    }
}

class FakeFirestoreHarness {
    readonly docs = new Map<string, FakeDocData>();
    readonly sets: Array<{
        path: string;
        data: FakeDocData;
        options?: { merge?: boolean };
    }> = [];
    readonly creates: Array<{ path: string; data: FakeDocData }> = [];
    readonly updates: Array<{ path: string; payload: FakeDocData }> = [];
    readonly deletes: string[] = [];
    updateError: unknown = null;

    doc(path: string): FakeDocumentReference {
        return new FakeDocumentReference(this, path);
    }

    collection(name: string): { doc(id: string): FakeDocumentReference } {
        return {
            doc: (id: string) => new FakeDocumentReference(this, `${name}/${id}`),
        };
    }

    async runTransaction<T>(
        fn: (tx: FakeTransaction) => Promise<T>,
    ): Promise<T> {
        return fn(new FakeTransaction(this));
    }

    applySet(
        path: string,
        data: FakeDocData,
        options?: { merge?: boolean },
    ): void {
        this.sets.push({ path, data: { ...data }, options });
        const existing = this.docs.get(path);
        this.docs.set(
            path,
            options?.merge && existing ? { ...existing, ...data } : { ...data },
        );
    }

    applyUpdate(path: string, payload: FakeDocData): void {
        this.updates.push({ path, payload: { ...payload } });
        if (this.updateError !== null) {
            throw this.updateError;
        }
        const doc = this.docs.get(path);
        if (!doc) {
            throw Object.assign(new Error('missing doc'), { code: 'not-found' });
        }
        for (const key of Object.keys(payload)) {
            delete doc[key];
        }
    }

    asFirestore(): admin.firestore.Firestore {
        return this as unknown as admin.firestore.Firestore;
    }
}

function makeStore(): { harness: FakeFirestoreHarness; store: UserDekStore } {
    const harness = new FakeFirestoreHarness();
    const store = createFirestoreUserDekStore(harness.asFirestore());
    return { harness, store };
}

describe('createFirestoreUserDekStore getWrappedDek', () => {
    it('missing docs -> undefined', async () => {
        const { store } = makeStore();
        expect(await store.getWrappedDek('user-a')).to.equal(undefined);
    });

    it('legacy empty-string field -> undefined', async () => {
        const { harness, store } = makeStore();
        harness.docs.set(userPath('user-a'), { [USER_DEK_FIELD]: '' });
        expect(await store.getWrappedDek('user-a')).to.equal(undefined);
    });

    it('legacy numeric field -> undefined', async () => {
        const { harness, store } = makeStore();
        harness.docs.set(userPath('user-a'), { [USER_DEK_FIELD]: 123 });
        expect(await store.getWrappedDek('user-a')).to.equal(undefined);
    });

    it('legacy valid field -> that string (fallback read)', async () => {
        const { harness, store } = makeStore();
        harness.docs.set(userPath('user-a'), { [USER_DEK_FIELD]: 'legacy-value' });
        expect(await store.getWrappedDek('user-a')).to.equal('legacy-value');
    });

    it('server-only doc valid field -> that string', async () => {
        const { harness, store } = makeStore();
        harness.docs.set(dekPath('user-a'), { [USER_DEK_FIELD]: 'current-value' });
        expect(await store.getWrappedDek('user-a')).to.equal('current-value');
    });

    it('server-only doc wins over legacy field', async () => {
        const { harness, store } = makeStore();
        harness.docs.set(userPath('user-a'), { [USER_DEK_FIELD]: 'legacy-value' });
        harness.docs.set(dekPath('user-a'), { [USER_DEK_FIELD]: 'current-value' });
        expect(await store.getWrappedDek('user-a')).to.equal('current-value');
    });

    it('server-only doc empty field falls back to legacy', async () => {
        const { harness, store } = makeStore();
        harness.docs.set(dekPath('user-a'), { [USER_DEK_FIELD]: '' });
        harness.docs.set(userPath('user-a'), { [USER_DEK_FIELD]: 'legacy-value' });
        expect(await store.getWrappedDek('user-a')).to.equal('legacy-value');
    });
});

describe('createFirestoreUserDekStore putWrappedDekIfAbsent', () => {
    it('absent everywhere -> creates server-only doc only and returns candidate', async () => {
        const { harness, store } = makeStore();
        const winner = await store.putWrappedDekIfAbsent('user-a', 'candidate', 42);
        expect(winner).to.equal('candidate');
        expect(harness.docs.get(dekPath('user-a'))).to.deep.equal({
            [USER_DEK_FIELD]: 'candidate',
            [USER_DEK_CREATED_FIELD]: 42,
        });
        expect(harness.docs.has(userPath('user-a'))).to.equal(false);
        expect(harness.creates).to.have.lengthOf(1);
        expect(harness.creates[0].path).to.equal(dekPath('user-a'));
        expect(harness.sets).to.have.lengthOf(0);
    });

    it('present in server-only doc -> returns existing and writes nothing', async () => {
        const { harness, store } = makeStore();
        const seeded = {
            [USER_DEK_FIELD]: 'existing',
            [USER_DEK_CREATED_FIELD]: 111,
        };
        harness.docs.set(dekPath('user-a'), { ...seeded });
        const winner = await store.putWrappedDekIfAbsent('user-a', 'candidate', 42);
        expect(winner).to.equal('existing');
        expect(harness.docs.get(dekPath('user-a'))).to.deep.equal(seeded);
        expect(harness.creates).to.have.lengthOf(0);
    });

    it('present only as legacy field -> returns legacy and writes nothing', async () => {
        const { harness, store } = makeStore();
        const seeded = {
            [USER_DEK_FIELD]: 'legacy',
            [USER_DEK_CREATED_FIELD]: 111,
            other: 'keep',
        };
        harness.docs.set(userPath('user-a'), { ...seeded });
        const winner = await store.putWrappedDekIfAbsent('user-a', 'candidate', 42);
        expect(winner).to.equal('legacy');
        expect(harness.docs.get(userPath('user-a'))).to.deep.equal(seeded);
        expect(harness.docs.has(dekPath('user-a'))).to.equal(false);
        expect(harness.creates).to.have.lengthOf(0);
    });
});

describe('createFirestoreUserDekStore deleteWrappedDek', () => {
    it('deletes server-only doc and removes both legacy fields', async () => {
        const { harness, store } = makeStore();
        harness.docs.set(dekPath('user-a'), {
            [USER_DEK_FIELD]: 'current',
            [USER_DEK_CREATED_FIELD]: 42,
        });
        harness.docs.set(userPath('user-a'), {
            [USER_DEK_FIELD]: 'legacy',
            [USER_DEK_CREATED_FIELD]: 42,
            other: 'keep',
        });
        await store.deleteWrappedDek('user-a');
        expect(harness.deletes).to.deep.equal([dekPath('user-a')]);
        expect(harness.docs.has(dekPath('user-a'))).to.equal(false);
        expect(harness.updates).to.have.lengthOf(1);
        expect(harness.updates[0].path).to.equal(userPath('user-a'));
        expect(Object.keys(harness.updates[0].payload)).to.have.members([
            USER_DEK_FIELD,
            USER_DEK_CREATED_FIELD,
        ]);
        expect(harness.docs.get(userPath('user-a'))).to.deep.equal({ other: 'keep' });
        expect(await store.getWrappedDek('user-a')).to.equal(undefined);
    });

    it('missing user doc with update throwing not-found -> resolves', async () => {
        const { harness, store } = makeStore();
        harness.updateError = { code: 'not-found' };
        await store.deleteWrappedDek('user-a');
    });

    it('update throwing grpc code 5 -> resolves', async () => {
        const { harness, store } = makeStore();
        harness.updateError = { code: 5 };
        await store.deleteWrappedDek('user-a');
    });

    it('update throwing unavailable -> propagates', async () => {
        const { harness, store } = makeStore();
        harness.updateError = { code: 'unavailable' };
        let caught: unknown;
        try {
            await store.deleteWrappedDek('user-a');
        } catch (error) {
            caught = error;
        }
        expect((caught as { code?: unknown }).code).to.equal('unavailable');
    });
});
