import { expect } from 'chai';
import 'mocha';
import {
    APP_DOMAIN,
    createFirestoreSharedChatDocumentLookup,
    isValidShareId,
    MAX_SHARED_CHAT_MEDIA,
    SHARE_TTL_MS,
} from './sharedChatUpload';
import { VALID_SHARE_ID } from './sharedChatTestHelpers';

// ENC-1380: the legacy upload handlers are deleted; only the surviving
// constants, the share-id guard, and the document lookup remain.
describe('sharedChatUpload surviving helpers (ENC-1380)', () => {
    it('pins the app domain, 7-day TTL, and media cap', () => {
        expect(APP_DOMAIN).to.equal('enclave-app.com');
        expect(SHARE_TTL_MS).to.equal(7 * 24 * 60 * 60 * 1000);
        expect(MAX_SHARED_CHAT_MEDIA).to.equal(50);
    });

    it('accepts only UUIDv4 share ids', () => {
        expect(isValidShareId(VALID_SHARE_ID)).to.equal(true);
        const badIds: unknown[] = [
            'temp-id',
            '../users/victim',
            '550e8400-e29b-11d4-a716-446655440000',
            '550E8400-E29B-41D4-A716-446655440000',
            '550e8400-e29b-41d4-a716-446655440000";alert(1);//',
            12345,
            null,
            undefined,
        ];
        for (const badId of badIds) {
            expect(isValidShareId(badId), String(badId)).to.equal(false);
        }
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

    it('returns the stored shared_chats document for an existing share', async () => {
        const stored = {
            id: VALID_SHARE_ID,
            ownerId: 'owner-uid',
            status: 'ready',
            createdAt: 1_700_000_000_000,
            expiresAt: 1_700_000_060_000,
            shareUrl: `https://enclave-app.com/share/${VALID_SHARE_ID}`,
            payloadEnvelope: 'envelope',
            payloadHashSha3Hex: 'hash',
            media: [],
        };
        const lookup = createFirestoreSharedChatDocumentLookup(fakeFirestore(stored) as never);
        const doc = await lookup.getById(VALID_SHARE_ID);
        expect(doc).to.deep.equal(stored);
        expect(doc?.payloadEnvelope).to.equal('envelope');
    });

    it('returns null for a missing share', async () => {
        const lookup = createFirestoreSharedChatDocumentLookup(fakeFirestore(null) as never);
        expect(await lookup.getById(VALID_SHARE_ID)).to.equal(null);
    });
});
