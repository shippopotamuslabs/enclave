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

class FakeDocumentReference {
    constructor(
        private readonly harness: FakeFirestoreHarness,
        readonly uid: string,
    ) {}

    async get(): Promise<FakeSnapshot> {
        const data = this.harness.docs.get(this.uid);
        return {
            exists: data !== undefined,
            data: () => (data ? { ...data } : undefined),
        };
    }

    async set(data: FakeDocData, options?: { merge?: boolean }): Promise<void> {
        this.harness.applySet(this.uid, data, options);
    }

    async update(payload: FakeDocData): Promise<void> {
        this.harness.applyUpdate(this.uid, payload);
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
        this.harness.applySet(ref.uid, data, options);
    }
}

class FakeFirestoreHarness {
    readonly docs = new Map<string, FakeDocData>();
    readonly sets: Array<{
        uid: string;
        data: FakeDocData;
        options?: { merge?: boolean };
    }> = [];
    readonly updates: Array<{ uid: string; payload: FakeDocData }> = [];
    updateError: unknown = null;

    collection(_name: string): { doc(uid: string): FakeDocumentReference } {
        return { doc: (uid: string) => new FakeDocumentReference(this, uid) };
    }

    async runTransaction<T>(
        fn: (tx: FakeTransaction) => Promise<T>,
    ): Promise<T> {
        return fn(new FakeTransaction(this));
    }

    applySet(
        uid: string,
        data: FakeDocData,
        options?: { merge?: boolean },
    ): void {
        this.sets.push({ uid, data: { ...data }, options });
        const existing = this.docs.get(uid);
        this.docs.set(
            uid,
            options?.merge && existing ? { ...existing, ...data } : { ...data },
        );
    }

    applyUpdate(uid: string, payload: FakeDocData): void {
        this.updates.push({ uid, payload: { ...payload } });
        if (this.updateError !== null) {
            throw this.updateError;
        }
        const doc = this.docs.get(uid);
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
    it('missing doc -> undefined', async () => {
        const { store } = makeStore();
        expect(await store.getWrappedDek('user-a')).to.equal(undefined);
    });

    it('empty-string field -> undefined', async () => {
        const { harness, store } = makeStore();
        harness.docs.set('user-a', { [USER_DEK_FIELD]: '' });
        expect(await store.getWrappedDek('user-a')).to.equal(undefined);
    });

    it('numeric field -> undefined', async () => {
        const { harness, store } = makeStore();
        harness.docs.set('user-a', { [USER_DEK_FIELD]: 123 });
        expect(await store.getWrappedDek('user-a')).to.equal(undefined);
    });

    it('valid field -> that string', async () => {
        const { harness, store } = makeStore();
        harness.docs.set('user-a', { [USER_DEK_FIELD]: 'wrapped-value' });
        expect(await store.getWrappedDek('user-a')).to.equal('wrapped-value');
    });
});

describe('createFirestoreUserDekStore putWrappedDekIfAbsent', () => {
    it('absent -> writes both fields with merge and returns candidate', async () => {
        const { harness, store } = makeStore();
        const winner = await store.putWrappedDekIfAbsent('user-a', 'candidate', 42);
        expect(winner).to.equal('candidate');
        expect(harness.docs.get('user-a')).to.deep.equal({
            [USER_DEK_FIELD]: 'candidate',
            [USER_DEK_CREATED_FIELD]: 42,
        });
        expect(harness.sets).to.have.lengthOf(1);
        expect(harness.sets[0].options).to.deep.equal({ merge: true });
        expect(harness.sets[0].data).to.deep.equal({
            [USER_DEK_FIELD]: 'candidate',
            [USER_DEK_CREATED_FIELD]: 42,
        });
    });

    it('present -> returns existing and leaves doc unchanged', async () => {
        const { harness, store } = makeStore();
        const seeded = {
            [USER_DEK_FIELD]: 'existing',
            [USER_DEK_CREATED_FIELD]: 111,
            other: 'keep',
        };
        harness.docs.set('user-a', { ...seeded });
        const winner = await store.putWrappedDekIfAbsent('user-a', 'candidate', 42);
        expect(winner).to.equal('existing');
        expect(harness.docs.get('user-a')).to.deep.equal(seeded);
        expect(harness.sets).to.have.lengthOf(0);
    });
});

describe('createFirestoreUserDekStore deleteWrappedDek', () => {
    it('present doc -> update removes both fields', async () => {
        const { harness, store } = makeStore();
        harness.docs.set('user-a', {
            [USER_DEK_FIELD]: 'wrapped',
            [USER_DEK_CREATED_FIELD]: 42,
            other: 'keep',
        });
        await store.deleteWrappedDek('user-a');
        expect(harness.updates).to.have.lengthOf(1);
        expect(harness.updates[0].uid).to.equal('user-a');
        expect(Object.keys(harness.updates[0].payload)).to.have.members([
            USER_DEK_FIELD,
            USER_DEK_CREATED_FIELD,
        ]);
        expect(harness.docs.get('user-a')).to.deep.equal({ other: 'keep' });
        expect(await store.getWrappedDek('user-a')).to.equal(undefined);
    });

    it('missing doc with update throwing not-found -> resolves', async () => {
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
