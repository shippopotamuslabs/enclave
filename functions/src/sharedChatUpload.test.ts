import { expect } from 'chai';
import 'mocha';
import {
    createFirestoreSharedChatDocumentLookup,
    handleInitSharedChatUpload,
    handleUploadSharedChat,
    InMemorySharedChatRepository,
    MAX_ENCRYPTED_PAYLOAD_LENGTH,
    MAX_SHARES_PER_WINDOW,
    PENDING_SHARE_TTL_MS,
    SHARE_RATE_LIMIT_WINDOW_MS,
    SHARE_TTL_MS,
} from './sharedChatUpload';
import {
    expectHttpsError,
    VALID_IV,
    VALID_PAYLOAD,
    VALID_SALT,
    VALID_SHARE_ID,
    VALID_SHARE_ID_2,
} from './sharedChatTestHelpers';



describe('handleUploadSharedChat & handleInitSharedChatUpload', () => {
    it('initSharedChatUpload creates pending doc with server-generated UUIDv4 and short TTL', async () => {
        const repository = new InMemorySharedChatRepository();
        const now = 1_700_000_000_000;

        const initRes = await handleInitSharedChatUpload('owner-uid', repository, {
            generateShareId: () => VALID_SHARE_ID,
            nowMs: now,
        });

        expect(initRes.shareId).to.equal(VALID_SHARE_ID);
        expect(initRes.shareUrl).to.equal(`https://enclave-app.com/share/${VALID_SHARE_ID}`);
        const doc = repository.getById(VALID_SHARE_ID)!;
        expect(doc.status).to.equal('pending');
        expect(doc.ownerId).to.equal('owner-uid');
        expect(doc.expiresAt).to.equal(now + PENDING_SHARE_TTL_MS);
    });

    it('finalizes owner pending share with mediaPaths into ready state with 7-day TTL', async () => {
        const repository = new InMemorySharedChatRepository();
        const t0 = 1_700_000_000_000;
        await handleInitSharedChatUpload('owner-uid', repository, {
            generateShareId: () => VALID_SHARE_ID,
            nowMs: t0,
        });

        const t1 = t0 + 5_000;
        const result = await handleUploadSharedChat(
            {
                shareId: VALID_SHARE_ID,
                encryptedPayload: VALID_PAYLOAD,
                iv: VALID_IV,
                salt: VALID_SALT,
                mediaPaths: [`shared_chat_media/${VALID_SHARE_ID}/media-1.bin`],
            },
            'owner-uid',
            repository,
            { nowMs: t1 },
        );

        expect(result.shareId).to.equal(VALID_SHARE_ID);
        expect(result.shareUrl).to.equal(`https://enclave-app.com/share/${VALID_SHARE_ID}`);
        expect(repository.saved).to.have.length(1);

        const savedData = repository.getById(VALID_SHARE_ID)!;
        expect(savedData.status).to.equal('ready');
        expect(savedData.mediaPaths).to.deep.equal([
            `shared_chat_media/${VALID_SHARE_ID}/media-1.bin`,
        ]);
        expect(savedData.ownerId).to.equal('owner-uid');
        expect(savedData.encryptedPayload).to.equal(VALID_PAYLOAD);
        expect(savedData.iv).to.equal(VALID_IV);
        expect(savedData.salt).to.equal(VALID_SALT);
        expect(savedData.createdAt).to.equal(t0);
        expect(savedData.expiresAt).to.equal(t1 + SHARE_TTL_MS);
    });

    it('adversarial: non-owner cannot finalize victim pending share and doc stays byte-identical', async () => {
        const repository = new InMemorySharedChatRepository();
        await handleInitSharedChatUpload('victim-uid', repository, {
            generateShareId: () => VALID_SHARE_ID,
            nowMs: 1_700_000_000_000,
        });
        const beforeSnapshot = JSON.stringify(repository.getById(VALID_SHARE_ID));

        await expectHttpsError(
            () =>
                handleUploadSharedChat(
                    {
                        shareId: VALID_SHARE_ID,
                        encryptedPayload: VALID_PAYLOAD,
                        iv: VALID_IV,
                        mediaPaths: [`shared_chat_media/${VALID_SHARE_ID}/evil.bin`],
                    },
                    'attacker-uid',
                    repository,
                    { nowMs: 1_700_000_005_000 },
                ),
            'permission-denied',
        );

        expect(JSON.stringify(repository.getById(VALID_SHARE_ID))).to.equal(beforeSnapshot);
    });

    it('adversarial: non-owner and owner overwrite of already-ready share fails and leaves original byte-identical', async () => {
        const repository = new InMemorySharedChatRepository();
        await handleInitSharedChatUpload('victim-uid', repository, {
            generateShareId: () => VALID_SHARE_ID,
            nowMs: 1_700_000_000_000,
        });
        await handleUploadSharedChat(
            {
                shareId: VALID_SHARE_ID,
                encryptedPayload: VALID_PAYLOAD,
                iv: VALID_IV,
                salt: VALID_SALT,
                mediaPaths: [`shared_chat_media/${VALID_SHARE_ID}/victim-img`],
            },
            'victim-uid',
            repository,
            { nowMs: 1_700_000_001_000 },
        );
        const beforeSnapshot = JSON.stringify(repository.getById(VALID_SHARE_ID));

        const attackerPayload = Buffer.from('attacker-xss-payload').toString('base64');
        await expectHttpsError(
            () =>
                handleUploadSharedChat(
                    {
                        shareId: VALID_SHARE_ID,
                        encryptedPayload: attackerPayload,
                        iv: VALID_IV,
                        mediaPaths: [],
                    },
                    'attacker-uid',
                    repository,
                    { nowMs: 1_700_000_005_000 },
                ),
            'permission-denied',
        );

        await expectHttpsError(
            () =>
                handleUploadSharedChat(
                    {
                        shareId: VALID_SHARE_ID,
                        encryptedPayload: attackerPayload,
                        iv: VALID_IV,
                        mediaPaths: [],
                    },
                    'victim-uid',
                    repository,
                    { nowMs: 1_700_000_006_000 },
                ),
            'already-exists',
        );

        expect(JSON.stringify(repository.getById(VALID_SHARE_ID))).to.equal(beforeSnapshot);
    });

    it('adversarial: rejects upload with mediaPaths when no pending session exists', async () => {
        const repository = new InMemorySharedChatRepository();
        await expectHttpsError(
            () =>
                handleUploadSharedChat(
                    {
                        shareId: VALID_SHARE_ID,
                        encryptedPayload: VALID_PAYLOAD,
                        iv: VALID_IV,
                        mediaPaths: [`shared_chat_media/${VALID_SHARE_ID}/media1`],
                    },
                    'attacker-uid',
                    repository,
                    { nowMs: 1_700_000_000_000 },
                ),
            'failed-precondition',
        );
        expect(repository.saved).to.have.length(0);
    });

    it('rejects finalizing an expired pending upload session', async () => {
        const repository = new InMemorySharedChatRepository();
        const t0 = 1_700_000_000_000;
        await handleInitSharedChatUpload('owner-uid', repository, {
            generateShareId: () => VALID_SHARE_ID,
            nowMs: t0,
        });

        await expectHttpsError(
            () =>
                handleUploadSharedChat(
                    {
                        shareId: VALID_SHARE_ID,
                        encryptedPayload: VALID_PAYLOAD,
                        iv: VALID_IV,
                    },
                    'owner-uid',
                    repository,
                    { nowMs: t0 + PENDING_SHARE_TTL_MS + 1 },
                ),
            'deadline-exceeded',
        );
    });

    it('rejects invalid or non-UUIDv4 shareId values', async () => {
        const repository = new InMemorySharedChatRepository();
        const badIds = [
            'temp-id',
            '../users/victim',
            '550e8400-e29b-11d4-a716-446655440000',
            '550E8400-E29B-41D4-A716-446655440000',
            '550e8400-e29b-41d4-a716-446655440000";alert(1);//',
            12345,
        ];

        for (const badId of badIds) {
            await expectHttpsError(
                () =>
                    handleUploadSharedChat(
                        {
                            shareId: badId,
                            encryptedPayload: VALID_PAYLOAD,
                            iv: VALID_IV,
                        },
                        'uid',
                        repository,
                    ),
                'invalid-argument',
                'UUIDv4',
            );
        }
        expect(repository.saved).to.have.length(0);
    });

    it('rejects script-breaking or oversized encryptedPayload, iv, and salt', async () => {
        const repository = new InMemorySharedChatRepository();

        await expectHttpsError(
            () =>
                handleUploadSharedChat(
                    {
                        shareId: VALID_SHARE_ID,
                        encryptedPayload: '";alert(1);//',
                        iv: VALID_IV,
                    },
                    'uid',
                    repository,
                ),
            'invalid-argument',
            'encryptedPayload',
        );

        await expectHttpsError(
            () =>
                handleUploadSharedChat(
                    {
                        shareId: VALID_SHARE_ID,
                        encryptedPayload: 'A'.repeat(MAX_ENCRYPTED_PAYLOAD_LENGTH + 4),
                        iv: VALID_IV,
                    },
                    'uid',
                    repository,
                ),
            'invalid-argument',
            'encryptedPayload',
        );

        await expectHttpsError(
            () =>
                handleUploadSharedChat(
                    {
                        shareId: VALID_SHARE_ID,
                        encryptedPayload: VALID_PAYLOAD,
                        iv: '</script><script>alert(1)</script>',
                    },
                    'uid',
                    repository,
                ),
            'invalid-argument',
            'iv',
        );

        await expectHttpsError(
            () =>
                handleUploadSharedChat(
                    {
                        shareId: VALID_SHARE_ID,
                        encryptedPayload: VALID_PAYLOAD,
                        iv: VALID_IV,
                        salt: 'not-base64!',
                    },
                    'uid',
                    repository,
                ),
            'invalid-argument',
            'salt',
        );
    });

    it('rejects non-array, >50, wrong-shareId, or path-traversal mediaPaths', async () => {
        const repository = new InMemorySharedChatRepository();

        await expectHttpsError(
            () =>
                handleUploadSharedChat(
                    {
                        shareId: VALID_SHARE_ID,
                        encryptedPayload: VALID_PAYLOAD,
                        iv: VALID_IV,
                        mediaPaths: 'not-an-array',
                    },
                    'uid',
                    repository,
                ),
            'invalid-argument',
            'array',
        );

        await expectHttpsError(
            () =>
                handleUploadSharedChat(
                    {
                        shareId: VALID_SHARE_ID,
                        encryptedPayload: VALID_PAYLOAD,
                        iv: VALID_IV,
                        mediaPaths: new Array(51).fill(`shared_chat_media/${VALID_SHARE_ID}/media`),
                    },
                    'uid',
                    repository,
                ),
            'invalid-argument',
        );

        await expectHttpsError(
            () =>
                handleUploadSharedChat(
                    {
                        shareId: VALID_SHARE_ID,
                        encryptedPayload: VALID_PAYLOAD,
                        iv: VALID_IV,
                        mediaPaths: [`shared_chat_media/${VALID_SHARE_ID_2}/media1`],
                    },
                    'uid',
                    repository,
                ),
            'invalid-argument',
            'Invalid media path',
        );

        await expectHttpsError(
            () =>
                handleUploadSharedChat(
                    {
                        shareId: VALID_SHARE_ID,
                        encryptedPayload: VALID_PAYLOAD,
                        iv: VALID_IV,
                        mediaPaths: [`shared_chat_media/${VALID_SHARE_ID}/../../users/victim/secret`],
                    },
                    'uid',
                    repository,
                ),
            'invalid-argument',
            'Invalid media path',
        );

        await expectHttpsError(
            () =>
                handleUploadSharedChat(
                    {
                        shareId: VALID_SHARE_ID,
                        encryptedPayload: VALID_PAYLOAD,
                        iv: VALID_IV,
                        mediaPaths: [`shared_chat_media/${VALID_SHARE_ID}/sub/dir`],
                    },
                    'uid',
                    repository,
                ),
            'invalid-argument',
            'Invalid media path',
        );
    });

    it('enforces per-user hourly share rate limit across initSharedChatUpload', async () => {
        const repository = new InMemorySharedChatRepository();
        const baseNow = 1_700_000_000_000;

        for (let i = 0; i < MAX_SHARES_PER_WINDOW; i += 1) {
            const hex = i.toString(16).padStart(12, '0');
            const id = `550e8400-e29b-41d4-a716-${hex}`;
            await handleInitSharedChatUpload('rate-limited-user', repository, {
                generateShareId: () => id,
                nowMs: baseNow + i * 1000,
            });
        }

        await expectHttpsError(
            () =>
                handleInitSharedChatUpload('rate-limited-user', repository, {
                    generateShareId: () => VALID_SHARE_ID_2,
                    nowMs: baseNow + MAX_SHARES_PER_WINDOW * 1000,
                }),
            'resource-exhausted',
        );

        await handleInitSharedChatUpload('rate-limited-user', repository, {
            generateShareId: () => VALID_SHARE_ID_2,
            nowMs: baseNow + SHARE_RATE_LIMIT_WINDOW_MS + 1,
        });
        expect(repository.getById(VALID_SHARE_ID_2)?.status).to.equal('pending');
    });
});

describe('createFirestoreSharedChatDocumentLookup', () => {
    function fakeFirestore(doc: Record<string, unknown> | null) {
        return {
            collection: (collection: string) => ({
                doc: (id: string) => ({
                    collection,
                    id,
                    get: async () => ({
                        exists: doc !== null,
                        data: () => doc,
                    }),
                }),
            }),
        };
    }

    it('returns the typed shared_chats document for an existing share', async () => {
        const stored = {
            id: VALID_SHARE_ID,
            ownerId: 'owner-uid',
            status: 'ready',
            createdAt: 1_700_000_000_000,
            expiresAt: 1_700_000_060_000,
            shareUrl: `https://enclave-app.com/share/${VALID_SHARE_ID}`,
            encryptedPayload: VALID_PAYLOAD,
            iv: VALID_IV,
            salt: VALID_SALT,
            mediaPaths: [],
        };
        const lookup = createFirestoreSharedChatDocumentLookup(fakeFirestore(stored) as never);
        const doc = await lookup.getById(VALID_SHARE_ID);
        expect(doc).to.deep.equal(stored);
        expect(doc?.encryptedPayload).to.equal(VALID_PAYLOAD);
    });

    it('returns null for a missing share', async () => {
        const lookup = createFirestoreSharedChatDocumentLookup(fakeFirestore(null) as never);
        expect(await lookup.getById(VALID_SHARE_ID)).to.equal(null);
    });
});
