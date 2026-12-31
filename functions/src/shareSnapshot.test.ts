import { expect } from 'chai';
import { randomUUID } from 'node:crypto';
import 'mocha';
import { decryptUserContent, withUserDek } from './content/contentEnvelope';
import { enrollUserDek, UserDekStore } from './content/userDekStore';
import { createFakeKmsEnvelopeClient } from './inference/byokTestFakes';
import { runShareHttpRequest, ShareFunctionDeps } from './shareFunction';
import {
    expectHttpsError,
    makeCallableRequest,
    VALID_SHARE_ID_2,
} from './sharedChatTestHelpers';
import { SHARE_TTL_MS } from './sharedChatUpload';
import {
    handleCreateShareSnapshot,
    handleRevokeShareSnapshot,
    InMemoryShareSnapshotRepository,
    MAX_SNAPSHOT_MEDIA_BYTES,
    MAX_SNAPSHOT_PAYLOAD_CHARS,
    MAX_SNAPSHOT_TOTAL_MEDIA_BYTES,
    loadShareSnapshotJson,
    runCreateShareSnapshot,
    runRevokeShareSnapshot,
    ShareSnapshotDeps,
    ShareSnapshotRepository,
    ShareSnapshotStorage,
} from './shareSnapshot';

/** ENC-1378: share snapshot create/revoke + v2 read paths. */

const NOW = 1_700_000_000_000;
const SHARE_ID = '550e8400-e29b-41d4-a716-446655440000';
const MEDIA_ID = '6ba7b810-9dad-41d1-80b4-00c04fd430c8';
const UID = 'owner-1';
const MEDIA_BYTES = Buffer.from('PNG-BYTES-1378');
const PAYLOAD_JSON = JSON.stringify({
    messages: [{
        role: 'user',
        content: 'secret snapshot text xyz-1378',
        attachedImageMediaIds: [MEDIA_ID],
    }],
    media: [{ id: MEDIA_ID, mime: 'image/png' }],
});
const MEDIA_INPUT = [{ mime: 'image/png', bytesB64: MEDIA_BYTES.toString('base64') }];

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

class FakeStorage implements ShareSnapshotStorage {
    readonly objects = new Map<string, { bytes: Buffer; contentType: string }>();
    async save(path: string, bytes: Buffer, contentType: string): Promise<void> {
        this.objects.set(path, { bytes: Buffer.from(bytes), contentType });
    }
    async download(path: string): Promise<Buffer> {
        const found = this.objects.get(path);
        if (!found) throw new Error(`missing object ${path}`);
        return Buffer.from(found.bytes);
    }
    async delete(path: string): Promise<void> {
        this.objects.delete(path);
    }
}

function makeDeps(overrides: Partial<ShareSnapshotDeps> = {}) {
    const repository = new InMemoryShareSnapshotRepository();
    const dekStore = new InMemoryDekStore();
    const storage = new FakeStorage();
    const ids = [SHARE_ID, MEDIA_ID];
    const deps: ShareSnapshotDeps = {
        repository,
        dekStore,
        storage,
        kms: createFakeKmsEnvelopeClient(Buffer.alloc(32, 0xab)),
        assertEntitled: async () => undefined,
        generateId: () => ids.shift() ?? randomUUID(),
        nowMs: () => NOW,
        ...overrides,
    };
    return { deps, repository, dekStore, storage };
}

type Ctx = ReturnType<typeof makeDeps>;

async function enrolled(ctx: Ctx): Promise<void> {
    await enrollUserDek(ctx.deps.dekStore, ctx.deps.kms, UID, () => NOW);
}

async function createOne(ctx: Ctx) {
    await enrolled(ctx);
    const res = await handleCreateShareSnapshot(
        UID,
        { payloadJson: PAYLOAD_JSON, media: MEDIA_INPUT },
        ctx.deps,
    );
    const doc = await ctx.repository.getById(SHARE_ID);
    return { res, doc: doc! };
}

function shareDeps(ctx: Ctx, doc: Record<string, unknown> | null): ShareFunctionDeps {
    return {
        lookup: { getById: async () => doc },
        resolveBucketName: () => 'test-bucket',
        dekStore: ctx.deps.dekStore,
        kms: ctx.deps.kms,
        storage: ctx.storage,
        nowMs: () => NOW,
    };
}

const asRecord = (doc: unknown): Record<string, unknown> =>
    doc as Record<string, unknown>;

describe('shareSnapshot (ENC-1378)', () => {
    it('create: doc holds v2 envelope only, media object is an envelope', async () => {
        const ctx = makeDeps();
        const { res, doc } = await createOne(ctx);
        expect(res).to.deep.equal({
            shareId: SHARE_ID,
            shareUrl: `https://enclave-app.com/share/${SHARE_ID}`,
        });
        expect(doc.payloadEnvelope.startsWith('PCENC:v2:kms:')).to.equal(true);
        expect(doc.payloadEnvelope).to.not.include('secret snapshot text xyz-1378');
        expect(doc).to.not.have.property('encryptedPayload');
        expect(doc).to.not.have.property('iv');
        expect(doc).to.not.have.property('salt');
        expect(doc.status).to.equal('ready');
        expect(doc.revoked).to.equal(false);
        expect(doc.ownerId).to.equal(UID);
        expect(doc.createdAt).to.equal(NOW);
        expect(doc.expiresAt).to.equal(NOW + SHARE_TTL_MS);
        expect(doc.payloadHashSha3Hex).to.match(/^[0-9a-f]{64}$/);
        expect(doc.media).to.deep.equal([{
            id: MEDIA_ID,
            storagePath: `shared_chat_media/${SHARE_ID}/${MEDIA_ID}`,
            mime: 'image/png',
        }]);
        const stored = ctx.storage.objects.get(`shared_chat_media/${SHARE_ID}/${MEDIA_ID}`)!;
        expect(stored.contentType).to.equal('application/octet-stream');
        expect(stored.bytes.toString('utf8').startsWith('PCENC:v2:kms:')).to.equal(true);
        expect(stored.bytes.equals(MEDIA_BYTES)).to.equal(false);
    });

    it('create: client media ids in payload are rewritten to server ids (fix1)', async () => {
        const ctx = makeDeps();
        await enrolled(ctx);
        const clientMediaId = '11111111-2222-4333-8444-555555555555';
        const payloadWithClientId = JSON.stringify({
            messages: [{
                role: 'user',
                content: 'rewrite ids please',
                attachedImageMediaIds: [clientMediaId],
                generatedMediaIds: [clientMediaId],
            }],
            media: [{ id: clientMediaId, mime: 'image/png' }],
        });
        const res = await handleCreateShareSnapshot(
            UID,
            { payloadJson: payloadWithClientId, media: MEDIA_INPUT },
            ctx.deps,
        );
        expect(res.shareId).to.equal(SHARE_ID);
        const doc = await ctx.repository.getById(SHARE_ID);
        expect(doc!.media[0].id).to.equal(MEDIA_ID);
        const wrapped = await ctx.deps.dekStore.getWrappedDek(UID);
        const plaintext = await withUserDek(ctx.deps.kms, wrapped!, (dek) =>
            decryptUserContent(
                dek,
                { uid: UID, collection: 'shared_chats', field: 'payload', entityId: SHARE_ID },
                doc!.payloadEnvelope,
            ).toString('utf8'),
        );
        const stored = JSON.parse(plaintext) as {
            messages: Array<{ attachedImageMediaIds: string[]; generatedMediaIds: string[] }>;
            media: Array<{ id: string }>;
        };
        expect(stored.media[0].id).to.equal(MEDIA_ID);
        expect(stored.messages[0].attachedImageMediaIds).to.deep.equal([MEDIA_ID]);
        expect(stored.messages[0].generatedMediaIds).to.deep.equal([MEDIA_ID]);
        expect(plaintext).to.not.include(clientMediaId);
    });

    it('create without enrollment: failed-precondition', async () => {
        const ctx = makeDeps();
        await expectHttpsError(
            () => handleCreateShareSnapshot(UID, { payloadJson: PAYLOAD_JSON }, ctx.deps),
            'failed-precondition',
            'not enrolled',
        );
    });

    it('create: invalid payload and media shapes throw invalid-argument', async () => {
        const ctx = makeDeps();
        await enrolled(ctx);
        const badPayloads: unknown[] = [
            null,
            [],
            {},
            { payloadJson: '' },
            { payloadJson: 42 },
            { payloadJson: 'x'.repeat(MAX_SNAPSHOT_PAYLOAD_CHARS + 1) },
        ];
        for (const bad of badPayloads) {
            await expectHttpsError(
                () => handleCreateShareSnapshot(UID, bad, ctx.deps),
                'invalid-argument',
            );
        }
        await expectHttpsError(
            () => runCreateShareSnapshot(makeCallableRequest(UID, { payloadJson: '' }), ctx.deps),
            'invalid-argument',
        );
        const oversizeMedia = Buffer.alloc(MAX_SNAPSHOT_MEDIA_BYTES + 1, 0x61).toString('base64');
        const chunk = Buffer.alloc(3 * 1024 * 1024, 0x62).toString('base64');
        const badMediaRequests: unknown[] = [
            { payloadJson: PAYLOAD_JSON, media: 'nope' },
            { payloadJson: PAYLOAD_JSON, media: [null] },
            { payloadJson: PAYLOAD_JSON, media: [{ bytesB64: 'AAAA' }] },
            { payloadJson: PAYLOAD_JSON, media: [{ mime: 'not a mime', bytesB64: 'AAAA' }] },
            { payloadJson: PAYLOAD_JSON, media: [{ mime: 'image/png', bytesB64: '' }] },
            { payloadJson: PAYLOAD_JSON, media: [{ mime: 'image/png', bytesB64: '!!!' }] },
            { payloadJson: PAYLOAD_JSON, media: [{ mime: 'image/png', bytesB64: 'AAA' }] },
            { payloadJson: PAYLOAD_JSON, media: [{ mime: 'image/png', bytesB64: 42 }] },
            { payloadJson: PAYLOAD_JSON, media: [{ mime: 'image/png', bytesB64: oversizeMedia }] },
            {
                payloadJson: PAYLOAD_JSON,
                media: [
                    { mime: 'image/png', bytesB64: chunk },
                    { mime: 'image/png', bytesB64: chunk },
                    { mime: 'image/png', bytesB64: chunk },
                ],
            },
            {
                payloadJson: PAYLOAD_JSON,
                media: Array.from({ length: 51 }, () => ({ mime: 'image/png', bytesB64: 'AAAA' })),
            },
        ];
        expect(MAX_SNAPSHOT_TOTAL_MEDIA_BYTES).to.equal(8 * 1024 * 1024);
        for (const bad of badMediaRequests) {
            await expectHttpsError(
                () => handleCreateShareSnapshot(UID, bad, ctx.deps),
                'invalid-argument',
            );
        }
    });

    it('revoke: owner succeeds via callable wrapper and second revoke is idempotent', async () => {
        const ctx = makeDeps();
        await createOne(ctx);
        const res = await runRevokeShareSnapshot(
            makeCallableRequest(UID, { shareId: SHARE_ID }),
            ctx.deps,
        );
        expect(res).to.deep.equal({ shareId: SHARE_ID, revoked: true });
        const revoked = await ctx.repository.getById(SHARE_ID);
        expect(revoked!.revoked).to.equal(true);
        expect(revoked!.revokedAt).to.equal(NOW);
        const again = await handleRevokeShareSnapshot(UID, { shareId: SHARE_ID }, ctx.deps);
        expect(again).to.deep.equal({ shareId: SHARE_ID, revoked: true });
        const stillRevoked = await ctx.repository.getById(SHARE_ID);
        expect(stillRevoked!.revoked).to.equal(true);
        expect(stillRevoked!.revokedAt).to.equal(NOW);
    });

    it('revoke: non-owner gets permission-denied, missing gets not-found, bad id invalid-argument', async () => {
        const ctx = makeDeps();
        await createOne(ctx);
        await expectHttpsError(
            () => handleRevokeShareSnapshot('other-uid', { shareId: SHARE_ID }, ctx.deps),
            'permission-denied',
        );
        await expectHttpsError(
            () => handleRevokeShareSnapshot(UID, { shareId: VALID_SHARE_ID_2 }, ctx.deps),
            'not-found',
        );
        await expectHttpsError(
            () => handleRevokeShareSnapshot(UID, { shareId: 'not-a-uuid' }, ctx.deps),
            'invalid-argument',
        );
        await expectHttpsError(
            () => handleRevokeShareSnapshot(UID, {}, ctx.deps),
            'invalid-argument',
        );
        const doc = await ctx.repository.getById(SHARE_ID);
        expect(doc!.revoked).to.equal(false);
    });

    it('json read: round-trips payload and media bytes exactly', async () => {
        const ctx = makeDeps();
        const { doc } = await createOne(ctx);
        const res = await runShareHttpRequest(
            { method: 'GET', path: `/share/${SHARE_ID}`, query: { format: 'json' } },
            shareDeps(ctx, asRecord(doc)),
        );
        expect(res.status).to.equal(200);
        expect(res.headers['Content-Type']).to.equal('application/json');
        const parsed = JSON.parse(res.body) as {
            payloadJson: string;
            media: Array<{ id: string; mime: string; bytesB64: string }>;
            createdAt: number;
            expiresAt: number;
        };
        expect(parsed.payloadJson).to.equal(PAYLOAD_JSON);
        expect(parsed.createdAt).to.equal(NOW);
        expect(parsed.expiresAt).to.equal(NOW + SHARE_TTL_MS);
        expect(parsed.media).to.have.length(1);
        expect(parsed.media[0].id).to.equal(MEDIA_ID);
        expect(parsed.media[0].mime).to.equal('image/png');
        expect(Buffer.from(parsed.media[0].bytesB64, 'base64').equals(MEDIA_BYTES)).to.equal(true);
    });

    it('json read: revoked, expired, and missing docs return 404 not_found', async () => {
        const ctx = makeDeps();
        const { doc } = await createOne(ctx);
        const jsonReq = { method: 'GET', path: `/share/${SHARE_ID}`, query: { format: 'json' } };
        await handleRevokeShareSnapshot(UID, { shareId: SHARE_ID }, ctx.deps);
        const revokedDoc = await ctx.repository.getById(SHARE_ID);
        const revokedRes = await runShareHttpRequest(jsonReq, shareDeps(ctx, asRecord(revokedDoc)));
        expect(revokedRes.status).to.equal(404);
        expect(JSON.parse(revokedRes.body)).to.deep.equal({ error: 'not_found' });

        const expiredDoc = { ...doc, expiresAt: NOW - 1 };
        const expiredRes = await runShareHttpRequest(
            jsonReq,
            shareDeps(ctx, asRecord(expiredDoc)),
        );
        expect(expiredRes.status).to.equal(404);
        expect(JSON.parse(expiredRes.body)).to.deep.equal({ error: 'not_found' });

        const missingRes = await runShareHttpRequest(jsonReq, shareDeps(ctx, null));
        expect(missingRes.status).to.equal(404);
        expect(JSON.parse(missingRes.body)).to.deep.equal({ error: 'not_found' });
    });

    it('media route: returns exact bytes with mime content-type; revoked returns plain 404', async () => {
        const ctx = makeDeps();
        const { doc } = await createOne(ctx);
        const mediaReq = { method: 'GET', path: `/share/${SHARE_ID}/media/${MEDIA_ID}`, query: {} };
        const res = await runShareHttpRequest(mediaReq, shareDeps(ctx, asRecord(doc)));
        expect(res.status).to.equal(200);
        expect(res.headers['Content-Type']).to.equal('image/png');
        expect(res.bodyBytes?.equals(MEDIA_BYTES)).to.equal(true);

        await handleRevokeShareSnapshot(UID, { shareId: SHARE_ID }, ctx.deps);
        const revokedDoc = await ctx.repository.getById(SHARE_ID);
        const revokedRes = await runShareHttpRequest(
            mediaReq,
            shareDeps(ctx, asRecord(revokedDoc)),
        );
        expect(revokedRes.status).to.equal(404);
        expect(revokedRes.headers['Content-Type']).to.equal('text/plain; charset=utf-8');
        expect(revokedRes.body).to.equal('Not Found');
    });

    it('page render: v2 doc serves server-decrypted payload in the bootstrap', async () => {
        const ctx = makeDeps();
        const { doc } = await createOne(ctx);
        const res = await runShareHttpRequest(
            { method: 'GET', path: `/share/${SHARE_ID}`, query: {} },
            shareDeps(ctx, asRecord(doc)),
        );
        expect(res.status).to.equal(200);
        expect(res.body).to.include('"sharedChat"');
        expect(res.body).to.include('secret snapshot text xyz-1378');
        expect(res.body).to.include(`/share/${SHARE_ID}/media/${MEDIA_ID}`);
    });

    it('page render: legacy doc still renders through the old encrypted path', async () => {
        const ctx = makeDeps();
        await enrolled(ctx);
        const legacyDoc: Record<string, unknown> = {
            id: SHARE_ID,
            status: 'ready',
            expiresAt: Date.now() + 60_000,
            encryptedPayload: 'bGVnYWN5LXBheWxvYWQ=',
            iv: 'AAAAAAAAAAAAAAAA',
        };
        const res = await runShareHttpRequest(
            { method: 'GET', path: `/share/${SHARE_ID}`, query: {} },
            shareDeps(ctx, legacyDoc),
        );
        expect(res.status).to.equal(200);
        expect(res.body).to.include('"encryptedPayload":"bGVnYWN5LXBheWxvYWQ="');
        expect(res.body).to.not.include('secret snapshot text xyz-1378');
    });

    it('json and media routes on a legacy doc return 404s', async () => {
        const ctx = makeDeps();
        await enrolled(ctx);
        const legacyDoc: Record<string, unknown> = {
            id: SHARE_ID,
            status: 'ready',
            expiresAt: Date.now() + 60_000,
            encryptedPayload: 'bGVnYWN5LXBheWxvYWQ=',
            iv: 'AAAAAAAAAAAAAAAA',
        };
        const jsonRes = await runShareHttpRequest(
            { method: 'GET', path: `/share/${SHARE_ID}`, query: { format: 'json' } },
            shareDeps(ctx, legacyDoc),
        );
        expect(jsonRes.status).to.equal(404);
        expect(JSON.parse(jsonRes.body)).to.deep.equal({ error: 'not_found' });
        const mediaRes = await runShareHttpRequest(
            { method: 'GET', path: `/share/${SHARE_ID}/media/${MEDIA_ID}`, query: {} },
            shareDeps(ctx, legacyDoc),
        );
        expect(mediaRes.status).to.equal(404);
        expect(mediaRes.body).to.equal('Not Found');
    });

    it('wrong-AAD: decrypting the payload envelope under a mismatched entityId throws', async () => {
        const ctx = makeDeps();
        const { doc } = await createOne(ctx);
        const wrapped = await ctx.deps.dekStore.getWrappedDek(UID);
        expect(wrapped).to.be.a('string');
        const plaintext = await withUserDek(ctx.deps.kms, wrapped!, (dek) =>
            decryptUserContent(
                dek,
                { uid: UID, collection: 'shared_chats', field: 'payload', entityId: SHARE_ID },
                doc.payloadEnvelope,
            ).toString('utf8'),
        );
        expect(plaintext).to.equal(PAYLOAD_JSON);
        let threw = false;
        try {
            await withUserDek(ctx.deps.kms, wrapped!, (dek) =>
                decryptUserContent(
                    dek,
                    {
                        uid: UID,
                        collection: 'shared_chats',
                        field: 'payload',
                        entityId: VALID_SHARE_ID_2,
                    },
                    doc.payloadEnvelope,
                ),
            );
        } catch {
            threw = true;
        }
        expect(threw).to.equal(true);
    });

    it('create: hostile mime types are rejected (fix2)', async () => {
        const ctx = makeDeps();
        await enrolled(ctx);
        for (const mime of ['text/html', 'image/svg+xml']) {
            await expectHttpsError(
                () =>
                    handleCreateShareSnapshot(
                        UID,
                        { payloadJson: PAYLOAD_JSON, media: [{ mime, bytesB64: 'AAAA' }] },
                        ctx.deps,
                    ),
                'invalid-argument',
            );
        }
        expect(ctx.storage.objects.size).to.equal(0);
    });

    it('create: non-JSON payloadJson is rejected (fix8)', async () => {
        const ctx = makeDeps();
        await enrolled(ctx);
        await expectHttpsError(
            () => handleCreateShareSnapshot(UID, { payloadJson: 'not json' }, ctx.deps),
            'invalid-argument',
        );
    });

    it('json load unwraps the DEK exactly once for payload plus 3 media items (fix3)', async () => {
        const base = createFakeKmsEnvelopeClient(Buffer.alloc(32, 0xab));
        let unwraps = 0;
        const countingKms: ShareSnapshotDeps['kms'] = {
            wrapDek: (dek) => base.wrapDek(dek),
            unwrapDek: async (wrapped) => {
                unwraps += 1;
                return base.unwrapDek(wrapped);
            },
        };
        const ctx = makeDeps({ kms: countingKms });
        await enrolled(ctx);
        const media3 = [1, 2, 3].map(() => ({
            mime: 'image/png',
            bytesB64: MEDIA_BYTES.toString('base64'),
        }));
        const res = await handleCreateShareSnapshot(
            UID,
            { payloadJson: PAYLOAD_JSON, media: media3 },
            ctx.deps,
        );
        const doc = await ctx.repository.getById(res.shareId);
        unwraps = 0;
        const loaded = await loadShareSnapshotJson(res.shareId, asRecord(doc), {
            dekStore: ctx.deps.dekStore,
            kms: ctx.deps.kms,
            storage: ctx.storage,
            nowMs: () => NOW,
        });
        expect(loaded?.media).to.have.length(3);
        expect(unwraps).to.equal(1);
    });

    it('create failure after media save deletes saved objects and rethrows (fix4)', async () => {
        const ctx = makeDeps();
        await enrolled(ctx);
        const failingRepo: ShareSnapshotRepository = {
            reserveCreateSlot: (uid, nowMs) => ctx.repository.reserveCreateSlot(uid, nowMs),
            createReadyAtomic: async () => {
                throw new Error('boom-createReadyAtomic');
            },
            getById: (id) => ctx.repository.getById(id),
            revokeAtomic: (id, uid, nowMs) => ctx.repository.revokeAtomic(id, uid, nowMs),
        };
        let caught: unknown;
        try {
            await handleCreateShareSnapshot(
                UID,
                { payloadJson: PAYLOAD_JSON, media: MEDIA_INPUT },
                { ...ctx.deps, repository: failingRepo },
            );
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(Error);
        expect((caught as Error).message).to.equal('boom-createReadyAtomic');
        expect(ctx.storage.objects.size).to.equal(0);
        expect(await ctx.repository.getById(SHARE_ID)).to.equal(null);
    });

    it('revoke succeeds when assertEntitled throws; guarded create then writes nothing (fix5)', async () => {
        const ctx = makeDeps();
        await enrolled(ctx);
        const throwingEntitlement = async (): Promise<void> => {
            throw new Error('entitlement down');
        };
        await handleCreateShareSnapshot(
            UID,
            { payloadJson: PAYLOAD_JSON, media: MEDIA_INPUT },
            ctx.deps,
        );
        const res = await runRevokeShareSnapshot(
            makeCallableRequest(UID, { shareId: SHARE_ID }),
            { ...ctx.deps, assertEntitled: throwingEntitlement },
        );
        expect(res).to.deep.equal({ shareId: SHARE_ID, revoked: true });

        const ctx2 = makeDeps({ assertEntitled: throwingEntitlement });
        await enrolled(ctx2);
        let caught: unknown;
        try {
            await runCreateShareSnapshot(
                makeCallableRequest(UID, { payloadJson: PAYLOAD_JSON, media: MEDIA_INPUT }),
                ctx2.deps,
            );
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(Error);
        expect((caught as Error).message).to.equal('entitlement down');
        expect(ctx2.repository.docs.size).to.equal(0);
        expect(ctx2.storage.objects.size).to.equal(0);
    });

    it('page route: revoked legacy and v2 docs return the 404 not-found page (fix1)', async () => {
        const ctx = makeDeps();
        await createOne(ctx);
        await handleRevokeShareSnapshot(UID, { shareId: SHARE_ID }, ctx.deps);
        const revokedV2 = await ctx.repository.getById(SHARE_ID);
        const resV2 = await runShareHttpRequest(
            { method: 'GET', path: `/share/${SHARE_ID}`, query: {} },
            shareDeps(ctx, asRecord(revokedV2)),
        );
        expect(resV2.status).to.equal(404);
        expect(resV2.body).to.include('Shared chat not found');

        const legacyRevoked: Record<string, unknown> = {
            id: SHARE_ID,
            status: 'ready',
            revoked: true,
            expiresAt: NOW + 60_000,
            encryptedPayload: 'bGVnYWN5LXBheWxvYWQ=',
            iv: 'AAAAAAAAAAAAAAAA',
        };
        const resLegacy = await runShareHttpRequest(
            { method: 'GET', path: `/share/${SHARE_ID}`, query: {} },
            shareDeps(ctx, legacyRevoked),
        );
        expect(resLegacy.status).to.equal(404);
        expect(resLegacy.body).to.include('Shared chat not found');
    });

    it('media route: tampered storagePath returns 404 (fix7)', async () => {
        const ctx = makeDeps();
        const { doc } = await createOne(ctx);
        const tampered = {
            ...doc,
            media: [{
                ...doc.media[0],
                storagePath: `shared_chat_media/${VALID_SHARE_ID_2}/${MEDIA_ID}`,
            }],
        };
        const res = await runShareHttpRequest(
            { method: 'GET', path: `/share/${SHARE_ID}/media/${MEDIA_ID}`, query: {} },
            shareDeps(ctx, asRecord(tampered)),
        );
        expect(res.status).to.equal(404);
        expect(res.body).to.equal('Not Found');
    });

    it('media route: expired doc returns 404 (fix11c)', async () => {
        const ctx = makeDeps();
        const { doc } = await createOne(ctx);
        const expired = { ...doc, expiresAt: NOW - 1 };
        const res = await runShareHttpRequest(
            { method: 'GET', path: `/share/${SHARE_ID}/media/${MEDIA_ID}`, query: {} },
            shareDeps(ctx, asRecord(expired)),
        );
        expect(res.status).to.equal(404);
        expect(res.body).to.equal('Not Found');
    });

    it('json read: dekStore failure returns 404, not an exception (fix8)', async () => {
        const ctx = makeDeps();
        const { doc } = await createOne(ctx);
        const throwingStore: UserDekStore = {
            getWrappedDek: async () => {
                throw new Error('dek store down');
            },
            putWrappedDekIfAbsent: (uid, wrapped, createdAtMs) =>
                ctx.deps.dekStore.putWrappedDekIfAbsent(uid, wrapped, createdAtMs),
            deleteWrappedDek: (uid) => ctx.deps.dekStore.deleteWrappedDek(uid),
        };
        const res = await runShareHttpRequest(
            { method: 'GET', path: `/share/${SHARE_ID}`, query: { format: 'json' } },
            { ...shareDeps(ctx, asRecord(doc)), dekStore: throwingStore },
        );
        expect(res.status).to.equal(404);
        expect(JSON.parse(res.body)).to.deep.equal({ error: 'not_found' });
    });

    it('json read: tampered payload hash returns 404 (fix9)', async () => {
        const ctx = makeDeps();
        const { doc } = await createOne(ctx);
        const tampered = { ...doc, payloadHashSha3Hex: '0'.repeat(64) };
        const res = await runShareHttpRequest(
            { method: 'GET', path: `/share/${SHARE_ID}`, query: { format: 'json' } },
            shareDeps(ctx, asRecord(tampered)),
        );
        expect(res.status).to.equal(404);
        expect(JSON.parse(res.body)).to.deep.equal({ error: 'not_found' });
    });

    it('unauthenticated create and revoke are rejected and write nothing (fix11a)', async () => {
        const ctx = makeDeps();
        await enrolled(ctx);
        await expectHttpsError(
            () =>
                runCreateShareSnapshot(
                    makeCallableRequest(null, { payloadJson: PAYLOAD_JSON, media: MEDIA_INPUT }),
                    ctx.deps,
                ),
            'unauthenticated',
        );
        expect(ctx.repository.docs.size).to.equal(0);
        expect(ctx.storage.objects.size).to.equal(0);

        await handleCreateShareSnapshot(
            UID,
            { payloadJson: PAYLOAD_JSON, media: MEDIA_INPUT },
            ctx.deps,
        );
        await expectHttpsError(
            () => runRevokeShareSnapshot(makeCallableRequest(null, { shareId: SHARE_ID }), ctx.deps),
            'unauthenticated',
        );
        const doc = await ctx.repository.getById(SHARE_ID);
        expect(doc!.revoked).to.equal(false);
    });

    it('envelope swap across shares fails closed on page, JSON, and media (fix11d)', async () => {
        const ctx = makeDeps();
        const shareA = await createOne(ctx);
        const resB = await handleCreateShareSnapshot(
            UID,
            { payloadJson: PAYLOAD_JSON, media: MEDIA_INPUT },
            ctx.deps,
        );
        const shareB = resB.shareId;
        const docB = (await ctx.repository.getById(shareB))!;
        const mediaIdB = docB.media[0].id;
        const pathB = docB.media[0].storagePath;
        const swapped = { ...asRecord(docB), payloadEnvelope: shareA.doc.payloadEnvelope };

        const pageRes = await runShareHttpRequest(
            { method: 'GET', path: `/share/${shareB}`, query: {} },
            shareDeps(ctx, swapped),
        );
        expect(pageRes.status).to.equal(404);
        expect(pageRes.body).to.include('Shared chat not found');

        const jsonRes = await runShareHttpRequest(
            { method: 'GET', path: `/share/${shareB}`, query: { format: 'json' } },
            shareDeps(ctx, swapped),
        );
        expect(jsonRes.status).to.equal(404);
        expect(JSON.parse(jsonRes.body)).to.deep.equal({ error: 'not_found' });

        const envelopeA = ctx.storage.objects.get(
            `shared_chat_media/${SHARE_ID}/${MEDIA_ID}`,
        )!;
        ctx.storage.objects.set(pathB, {
            bytes: Buffer.from(envelopeA.bytes),
            contentType: 'application/octet-stream',
        });
        const mediaRes = await runShareHttpRequest(
            { method: 'GET', path: `/share/${shareB}/media/${mediaIdB}`, query: {} },
            shareDeps(ctx, asRecord(docB)),
        );
        expect(mediaRes.status).to.equal(404);
        expect(mediaRes.body).to.equal('Not Found');
    });
});
