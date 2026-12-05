import { expect } from 'chai';
import 'mocha';
import {
    handleUploadSharedChat,
    InMemorySharedChatRepository,
    MAX_ENCRYPTED_PAYLOAD_LENGTH,
    MAX_SHARES_PER_WINDOW,
    SHARE_RATE_LIMIT_WINDOW_MS,
} from './sharedChatUpload';

const VALID_SHARE_ID = '550e8400-e29b-41d4-a716-446655440000';
const VALID_SHARE_ID_2 = '6ba7b810-9dad-41d1-80b4-00c04fd430c8';
const VALID_PAYLOAD = Buffer.from('encrypted-chat-payload').toString('base64');
const VALID_IV = Buffer.alloc(12, 7).toString('base64');
const VALID_SALT = Buffer.alloc(16, 3).toString('base64');

async function expectHttpsError(
    fn: () => Promise<unknown>,
    expectedCode: string,
    messageSubstring?: string,
): Promise<void> {
    try {
        await fn();
        expect.fail(`Expected HttpsError(${expectedCode}) to be thrown`);
    } catch (e: unknown) {
        const error = e as { code?: string; message?: string };
        expect(error.code).to.equal(expectedCode);
        if (messageSubstring) {
            expect(error.message).to.include(messageSubstring);
        }
    }
}

describe('handleUploadSharedChat', () => {
    it('saves validated encryptedPayload, iv, salt, and mediaPaths atomically', async () => {
        const repository = new InMemorySharedChatRepository();
        const data = {
            shareId: VALID_SHARE_ID,
            encryptedPayload: VALID_PAYLOAD,
            iv: VALID_IV,
            salt: VALID_SALT,
            mediaPaths: [`shared_chat_media/${VALID_SHARE_ID}/media-1.bin`],
        };

        const result = await handleUploadSharedChat(data, 'owner-uid', repository, {
            nowMs: 1_700_000_000_000,
        });

        expect(result.shareId).to.equal(VALID_SHARE_ID);
        expect(result.shareUrl).to.equal(`https://enclave-app.com/share/${VALID_SHARE_ID}`);
        expect(repository.saved).to.have.length(1);

        const savedData = repository.getById(VALID_SHARE_ID)!;
        expect(savedData.mediaPaths).to.deep.equal([
            `shared_chat_media/${VALID_SHARE_ID}/media-1.bin`,
        ]);
        expect(savedData.ownerId).to.equal('owner-uid');
        expect(savedData.encryptedPayload).to.equal(VALID_PAYLOAD);
        expect(savedData.iv).to.equal(VALID_IV);
        expect(savedData.salt).to.equal(VALID_SALT);
        expect(savedData.createdAt).to.equal(1_700_000_000_000);
        expect(savedData.expiresAt).to.equal(1_700_000_000_000 + 7 * 24 * 60 * 60 * 1000);
    });

    it('adversarial: non-owner overwrite of existing shareId fails and leaves original byte-identical', async () => {
        const repository = new InMemorySharedChatRepository();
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
            { nowMs: 1_700_000_000_000 },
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
            'already-exists',
        );

        const afterSnapshot = JSON.stringify(repository.getById(VALID_SHARE_ID));
        expect(afterSnapshot).to.equal(beforeSnapshot);
    });

    it('rejects invalid or non-UUIDv4 shareId values', async () => {
        const repository = new InMemorySharedChatRepository();
        const badIds = [
            'temp-id',
            '../users/victim',
            '550e8400-e29b-11d4-a716-446655440000', // UUIDv1, not v4
            '550E8400-E29B-41D4-A716-446655440000', // uppercase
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

    it('enforces per-user hourly share rate limit', async () => {
        const repository = new InMemorySharedChatRepository();
        const baseNow = 1_700_000_000_000;

        for (let i = 0; i < MAX_SHARES_PER_WINDOW; i += 1) {
            const hex = i.toString(16).padStart(12, '0');
            const id = `550e8400-e29b-41d4-a716-${hex}`;
            await handleUploadSharedChat(
                {
                    shareId: id,
                    encryptedPayload: VALID_PAYLOAD,
                    iv: VALID_IV,
                },
                'rate-limited-user',
                repository,
                { nowMs: baseNow + i * 1000 },
            );
        }

        await expectHttpsError(
            () =>
                handleUploadSharedChat(
                    {
                        shareId: VALID_SHARE_ID_2,
                        encryptedPayload: VALID_PAYLOAD,
                        iv: VALID_IV,
                    },
                    'rate-limited-user',
                    repository,
                    { nowMs: baseNow + MAX_SHARES_PER_WINDOW * 1000 },
                ),
            'resource-exhausted',
        );

        // Once the window expires, the user can share again
        await handleUploadSharedChat(
            {
                shareId: VALID_SHARE_ID_2,
                encryptedPayload: VALID_PAYLOAD,
                iv: VALID_IV,
            },
            'rate-limited-user',
            repository,
            { nowMs: baseNow + SHARE_RATE_LIMIT_WINDOW_MS + 1 },
        );
        expect(repository.getById(VALID_SHARE_ID_2)).to.not.equal(undefined);
    });
});
