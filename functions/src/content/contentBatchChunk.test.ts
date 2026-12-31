import { createHash } from 'node:crypto';
import { expect } from 'chai';
import 'mocha';
import { call, expectError, FakeResponse, makeDeps } from './contentTestFakes';
import {
    ContentFunctionsDeps, handleUserContentDecryptBatch, handleUserContentDecryptChunk,
    handleUserContentEncryptBatch, handleUserContentEncryptChunk, handleUserContentEnroll,
} from './contentFunctions';

/** ENC-1385: batch + chunk user-content handlers (slice 4d of ENC-1365). */

const sha3 = (data: Buffer | string): string => createHash('sha3-256').update(data).digest('hex');

async function enroll(deps: ContentFunctionsDeps): Promise<void> {
    await call(handleUserContentEnroll, deps, {});
}

const encItem = (entityId: string, plaintext: string, field?: string) => ({
    collection: 'messages', entityId, plaintext, ...(field ? { field } : {}),
});
const decItem = (entityId: string, field?: string) => ({
    collection: 'messages', entityId, ...(field ? { field } : {}),
});
const resultsOf = (res: FakeResponse) => (res.jsonBody as { results: Record<string, unknown>[] }).results;

describe('userContent batch + chunk functions (ENC-1385)', () => {
    it('batch encrypt: 2 items stored, hashes match sha3-256 recompute', async () => {
        const { deps, docStore } = makeDeps();
        await enroll(deps);
        const res = await call(handleUserContentEncryptBatch, deps, {
            items: [encItem('e-1', 'first secret'), encItem('e-2', 'second secret', 'subject')],
        });
        expect(res.statusCode).to.equal(200);
        const results = resultsOf(res);
        expect(results).to.deep.equal([
            {
                collection: 'messages', entityId: 'e-1', field: 'body', ok: true,
                contentHashSha3Hex: sha3('first secret'),
            },
            {
                collection: 'messages', entityId: 'e-2', field: 'subject', ok: true,
                contentHashSha3Hex: sha3('second secret'),
            },
        ]);
        const stored = await docStore.getField('user-a', 'messages', 'e-1', 'body');
        expect(stored?.envelope.startsWith('PCENC:v2:kms:')).to.equal(true);
        expect(stored?.envelope).to.not.include('first secret');
        expect(stored?.contentHashSha3Hex).to.equal(sha3('first secret'));
    });

    it('mixed batch: bad collection, bad field, oversize fail per-item; order preserved', async () => {
        const { deps } = makeDeps();
        await enroll(deps);
        const res = await call(handleUserContentEncryptBatch, deps, {
            items: [
                { collection: 'secrets', entityId: 'e-1', plaintext: 'x' },
                encItem('e-2', 'valid one'),
                { ...encItem('e-3', 'x'), field: 'bodyContentHashSha3Hex' },
                encItem('e-4', 'y'.repeat(524289)),
            ],
        });
        expect(res.statusCode).to.equal(200);
        const results = resultsOf(res);
        expect(results.map((r) => r.entityId)).to.deep.equal(['e-1', 'e-2', 'e-3', 'e-4']);
        expect(results.map((r) => r.ok)).to.deep.equal([false, true, false, false]);
        expect(results[0].error).to.equal('invalid_collection');
        expect(results[2].error).to.equal('invalid_field');
        expect(results[3].error).to.equal('plaintext_too_large');
        expect(results[1].contentHashSha3Hex).to.equal(sha3('valid one'));
    });

    it('batch caps: 0 items, 101 items, and total chars over 1_000_000 reject whole-request', async () => {
        const { deps } = makeDeps();
        await enroll(deps);
        expectError(
            await call(handleUserContentEncryptBatch, deps, { items: [] }), 400, 'invalid_request');
        const tooMany = Array.from({ length: 101 }, (_, i) => encItem(`e-${i}`, 'x'));
        expectError(
            await call(handleUserContentEncryptBatch, deps, { items: tooMany }), 400, 'invalid_request');
        const tooMuchText = Array.from({ length: 16 }, (_, i) => encItem(`e-${i}`, 'z'.repeat(65536)));
        expectError(
            await call(handleUserContentEncryptBatch, deps, { items: tooMuchText }), 400, 'invalid_request');
        expectError(
            await call(handleUserContentDecryptBatch, deps, { items: [] }), 400, 'invalid_request');
    });

    it('batch decrypt round-trips exactly; unwrap happens once per batch', async () => {
        const { deps, counter } = makeDeps();
        await enroll(deps);
        counter.unwraps = 0;
        await call(handleUserContentEncryptBatch, deps, {
            items: [encItem('e-1', 'alpha'), encItem('e-2', 'beta', 'subject')],
        });
        expect(counter.unwraps).to.equal(1);
        counter.unwraps = 0;
        const res = await call(handleUserContentDecryptBatch, deps, {
            items: [decItem('e-1'), decItem('e-2', 'subject')],
        });
        expect(counter.unwraps).to.equal(1);
        expect(resultsOf(res)).to.deep.equal([
            { collection: 'messages', entityId: 'e-1', field: 'body', ok: true, plaintext: 'alpha' },
            {
                collection: 'messages', entityId: 'e-2', field: 'subject', ok: true, plaintext: 'beta',
            },
        ]);
    });

    it('batch decrypt: missing item is not_found while sibling succeeds', async () => {
        const { deps } = makeDeps();
        await enroll(deps);
        await call(handleUserContentEncryptBatch, deps, { items: [encItem('e-1', 'present')] });
        const res = await call(handleUserContentDecryptBatch, deps, {
            items: [decItem('nope-1'), decItem('e-1')],
        });
        const results = resultsOf(res);
        expect(results[0]).to.deep.include({ entityId: 'nope-1', ok: false, error: 'not_found' });
        expect(results[1]).to.deep.include({ ok: true, plaintext: 'present' });
    });

    it('batch decrypt: tampered envelope yields decrypt_failed for that item only', async () => {
        const { deps, docStore } = makeDeps();
        await enroll(deps);
        await call(handleUserContentEncryptBatch, deps, {
            items: [encItem('e-1', 'tamper target'), encItem('e-2', 'clean')],
        });
        const stored = await docStore.getField('user-a', 'messages', 'e-1', 'body');
        const env = stored!.envelope;
        const at = env.length - 6;
        const tampered = env.slice(0, at) + (env[at] === 'A' ? 'B' : 'A') + env.slice(at + 1);
        await docStore.putField('user-a', 'messages', 'e-1', 'body', tampered, stored!.contentHashSha3Hex ?? '', 0);
        const res = await call(handleUserContentDecryptBatch, deps, {
            items: [decItem('e-1'), decItem('e-2')],
        });
        const results = resultsOf(res);
        expect(results[0]).to.deep.include({ ok: false, error: 'decrypt_failed' });
        expect(results[1]).to.deep.include({ ok: true, plaintext: 'clean' });
    });

    it('chunk round-trip: 3 chunks decrypt and concat to the original bytes', async () => {
        const { deps } = makeDeps();
        await enroll(deps);
        const original = Buffer.concat([
            Buffer.from('chunked-secret-', 'utf8'), Buffer.from([0, 1, 254, 255]), Buffer.from('-tail', 'utf8'),
        ]);
        const parts = [original.subarray(0, 10), original.subarray(10, 18), original.subarray(18)];
        const recovered: Buffer[] = [];
        for (let index = 0; index < parts.length; index += 1) {
            const enc = await call(handleUserContentEncryptChunk, deps, {
                collection: 'blobs', entityId: 'blob-1', index, dataB64: parts[index].toString('base64'),
            });
            expect(enc.statusCode).to.equal(200);
            const encBody = enc.jsonBody as { envelope: string; chunkHashSha3Hex: string };
            expect(encBody.chunkHashSha3Hex).to.equal(sha3(parts[index]));
            const decRes = await call(handleUserContentDecryptChunk, deps, {
                collection: 'blobs', entityId: 'blob-1', index, envelope: encBody.envelope,
            });
            expect(decRes.statusCode).to.equal(200);
            recovered.push(Buffer.from((decRes.jsonBody as { dataB64: string }).dataB64, 'base64'));
        }
        expect(Buffer.concat(recovered).equals(original)).to.equal(true);
    });

    it('chunk decrypt at the wrong index fails with 400 decrypt_failed', async () => {
        const { deps } = makeDeps();
        await enroll(deps);
        const enc = await call(handleUserContentEncryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 0, dataB64: Buffer.from('zero').toString('base64'),
        });
        const { envelope } = enc.jsonBody as { envelope: string };
        expectError(await call(handleUserContentDecryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 1, envelope,
        }), 400, 'decrypt_failed');
    });

    it('chunk validation: oversize, invalid base64, and non-blobs collection reject 400', async () => {
        const { deps } = makeDeps();
        await enroll(deps);
        const oversize = Buffer.alloc(262145, 0x61).toString('base64');
        expectError(await call(handleUserContentEncryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 0, dataB64: oversize,
        }), 400, 'invalid_request');
        expectError(await call(handleUserContentEncryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 0, dataB64: 'not base64!!',
        }), 400, 'invalid_request');
        expectError(await call(handleUserContentEncryptChunk, deps, {
            collection: 'messages', entityId: 'blob-1', index: 0,
            dataB64: Buffer.from('x').toString('base64'),
        }), 400, 'invalid_request');
        expectError(await call(handleUserContentEncryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: -1,
            dataB64: Buffer.from('x').toString('base64'),
        }), 400, 'invalid_request');
    });

    it('gates: unauthenticated 401 and not_enrolled 409 on batch and chunk handlers', async () => {
        const { deps } = makeDeps();
        const noAuth = { authorization: 'Bearer ' + 'tok-bad' };
        expectError(await call(handleUserContentEncryptBatch, deps,
            { items: [encItem('e-1', 'x')] }, noAuth), 401, 'unauthenticated');
        expectError(await call(handleUserContentDecryptBatch, deps,
            { items: [decItem('e-1')] }, noAuth), 401, 'unauthenticated');
        expectError(await call(handleUserContentEncryptChunk, deps, {
            collection: 'blobs', entityId: 'b-1', index: 0,
            dataB64: Buffer.from('x').toString('base64'),
        }, noAuth), 401, 'unauthenticated');
        expectError(await call(handleUserContentDecryptChunk, deps, {
            collection: 'blobs', entityId: 'b-1', index: 0, envelope: 'PCENC:v2:kms:AAAA',
        }, noAuth), 401, 'unauthenticated');
        expectError(await call(handleUserContentEncryptBatch, deps,
            { items: [encItem('e-1', 'x')] }), 409, 'not_enrolled');
        expectError(await call(handleUserContentDecryptBatch, deps,
            { items: [decItem('e-1')] }), 409, 'not_enrolled');
        expectError(await call(handleUserContentEncryptChunk, deps, {
            collection: 'blobs', entityId: 'b-1', index: 0,
            dataB64: Buffer.from('x').toString('base64'),
        }), 409, 'not_enrolled');
        expectError(await call(handleUserContentDecryptChunk, deps, {
            collection: 'blobs', entityId: 'b-1', index: 0, envelope: 'PCENC:v2:kms:AAAA',
        }), 409, 'not_enrolled');
    });

    it('batch rate charging: 3-item batch records 3 charges, 1-item records 1', async () => {
        const { deps, rateLimiter } = makeDeps();
        await enroll(deps);
        const counting = rateLimiter as unknown as { charges: number };
        counting.charges = 0;
        await call(handleUserContentEncryptBatch, deps, {
            items: [encItem('e-1', 'a'), encItem('e-2', 'b'), encItem('e-3', 'c')],
        });
        expect(counting.charges).to.equal(3);
        counting.charges = 0;
        await call(handleUserContentEncryptBatch, deps, { items: [encItem('e-4', 'd')] });
        expect(counting.charges).to.equal(1);
        counting.charges = 0;
        await call(handleUserContentDecryptBatch, deps, {
            items: [decItem('e-1'), decItem('e-2'), decItem('e-3')],
        });
        expect(counting.charges).to.equal(3);
    });

    it('batch encrypt: putField failure yields store_failed, sibling still ok', async () => {
        const { deps, docStore } = makeDeps();
        await enroll(deps);
        docStore.failPutFor.add('e-1');
        const res = await call(handleUserContentEncryptBatch, deps, {
            items: [encItem('e-1', 'first'), encItem('e-2', 'second')],
        });
        const results = resultsOf(res);
        expect(results[0]).to.deep.include({ ok: false, error: 'store_failed' });
        expect(results[1].ok).to.equal(true);
    });

    it('batch encrypt: duplicate target rejected without overwriting first', async () => {
        const { deps, docStore } = makeDeps();
        await enroll(deps);
        const res = await call(handleUserContentEncryptBatch, deps, {
            items: [encItem('e-1', 'one'), encItem('e-1', 'two')],
        });
        const results = resultsOf(res);
        expect(results[0].ok).to.equal(true);
        expect(results[1]).to.deep.include({ ok: false, error: 'duplicate_target' });
        const stored = await docStore.getField('user-a', 'messages', 'e-1', 'body');
        expect(stored?.contentHashSha3Hex).to.equal(sha3('one'));
    });

    it('batch decrypt: cumulative plaintext over 1000000 fails batch_too_large', async () => {
        const { deps } = makeDeps();
        await enroll(deps);
        const big = 'z'.repeat(65536);
        for (let i = 0; i < 16; i += 1) {
            await call(handleUserContentEncryptBatch, deps, { items: [encItem(`e-${i}`, big)] });
        }
        const res = await call(handleUserContentDecryptBatch, deps, {
            items: Array.from({ length: 16 }, (_, i) => decItem(`e-${i}`)),
        });
        const results = resultsOf(res);
        expect(results.slice(0, 15).every((r) => r.ok === true)).to.equal(true);
        expect(results[15]).to.deep.include({ ok: false, error: 'batch_too_large' });
        expect(results[15].plaintext).to.equal(undefined);
    });

    it('batch echo bounds and invalid_item/invalid_entity_id/invalid_plaintext codes', async () => {
        const { deps } = makeDeps();
        await enroll(deps);
        const res = await call(handleUserContentEncryptBatch, deps, {
            items: [
                42,
                { collection: 'secrets', entityId: 'bad/id', plaintext: 'x', field: 'Bad Field!' },
                { collection: 'messages', entityId: 'bad/id', plaintext: 'x' },
                encItem('e-9', ''),
                { collection: 'messages', entityId: 'e-10', plaintext: 123 },
            ],
        });
        const results = resultsOf(res);
        expect(results[0]).to.deep.include({ ok: false, error: 'invalid_item' });
        expect(results[0].collection).to.equal('');
        expect(results[0].entityId).to.equal('');
        expect(results[1]).to.deep.include({ ok: false, error: 'invalid_collection' });
        expect(results[1].collection).to.equal('');
        expect(results[1].entityId).to.equal('');
        expect(results[1].field).to.equal('');
        expect(results[2]).to.deep.include({ ok: false, error: 'invalid_entity_id' });
        expect(results[2].collection).to.equal('messages');
        expect(results[2].entityId).to.equal('');
        expect(results[3]).to.deep.include({ entityId: 'e-9', ok: false, error: 'invalid_plaintext' });
        expect(results[4]).to.deep.include({ entityId: 'e-10', ok: false, error: 'invalid_plaintext' });
    });

    it('batch decrypt: invalid target item fails per-item', async () => {
        const { deps } = makeDeps();
        await enroll(deps);
        const res = await call(handleUserContentDecryptBatch, deps, {
            items: [{ collection: 'messages', entityId: 'bad/id' }],
        });
        expect(resultsOf(res)[0]).to.deep.include({ ok: false, error: 'invalid_entity_id' });
    });

    it('batch decrypt: getField failure yields store_failed, sibling still ok', async () => {
        const { deps, docStore } = makeDeps();
        await enroll(deps);
        await call(handleUserContentEncryptBatch, deps, {
            items: [encItem('e-1', 'first'), encItem('e-2', 'second')],
        });
        docStore.failGetFor.add('e-1');
        const res = await call(handleUserContentDecryptBatch, deps, {
            items: [decItem('e-1'), decItem('e-2')],
        });
        const results = resultsOf(res);
        expect(results[0]).to.deep.include({ ok: false, error: 'store_failed' });
        expect(results[1]).to.deep.include({ ok: true, plaintext: 'second' });
    });

    it('batch boundaries: 100 items ok and 524288-char item ok', async () => {
        const { deps } = makeDeps();
        await enroll(deps);
        const items = Array.from({ length: 100 }, (_, i) => encItem(`e-${i}`, 'x'));
        const res = await call(handleUserContentEncryptBatch, deps, { items });
        const results = resultsOf(res);
        expect(results.length).to.equal(100);
        expect(results.every((r) => r.ok === true)).to.equal(true);
        const big = await call(handleUserContentEncryptBatch, deps, {
            items: [encItem('big-1', 'y'.repeat(524288))],
        });
        expect(resultsOf(big)[0].ok).to.equal(true);
    });

    it('batch round-trip for a non-messages whitelisted collection', async () => {
        const { deps } = makeDeps();
        await enroll(deps);
        const enc = await call(handleUserContentEncryptBatch, deps, {
            items: [{ collection: 'chats', entityId: 'chat-1', field: 'name', plaintext: 'My Chat' }],
        });
        expect(resultsOf(enc)).to.deep.include({
            collection: 'chats', entityId: 'chat-1', field: 'name', ok: true,
            contentHashSha3Hex: sha3('My Chat'),
        });
        const dec = await call(handleUserContentDecryptBatch, deps, {
            items: [{ collection: 'chats', entityId: 'chat-1', field: 'name' }],
        });
        expect(resultsOf(dec)).to.deep.equal([
            { collection: 'chats', entityId: 'chat-1', field: 'name', ok: true, plaintext: 'My Chat' },
        ]);
    });

    it('chunk encoded-length pre-checks reject before unwrap', async () => {
        const { deps, counter } = makeDeps();
        await enroll(deps);
        counter.unwraps = 0;
        expectError(await call(handleUserContentEncryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 0, dataB64: 'A'.repeat(349529),
        }), 400, 'invalid_request');
        expect(counter.unwraps).to.equal(0);
        expectError(await call(handleUserContentDecryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 0, envelope: 'A'.repeat(349578),
        }), 400, 'invalid_request');
        expect(counter.unwraps).to.equal(0);
    });

    it('chunk boundary: exactly 262144 bytes encrypts; index 100000 round-trips', async () => {
        const { deps } = makeDeps();
        await enroll(deps);
        const exact = Buffer.alloc(262144, 0x61).toString('base64');
        expect(exact.length).to.equal(349528);
        const encExact = await call(handleUserContentEncryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 0, dataB64: exact,
        });
        expect(encExact.statusCode).to.equal(200);
        const enc = await call(handleUserContentEncryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 100000,
            dataB64: Buffer.from('edge').toString('base64'),
        });
        expect(enc.statusCode).to.equal(200);
        const { envelope } = enc.jsonBody as { envelope: string };
        const decRes = await call(handleUserContentDecryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 100000, envelope,
        });
        expect(decRes.statusCode).to.equal(200);
        expect((decRes.jsonBody as { dataB64: string }).dataB64)
            .to.equal(Buffer.from('edge').toString('base64'));
    });

    it('chunk stored-mode: decrypt by index only round-trips the retained chunk', async () => {
        const { deps, docStore } = makeDeps();
        await enroll(deps);
        const enc = await call(handleUserContentEncryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 0,
            dataB64: Buffer.from('stored-zero').toString('base64'),
        });
        expect(enc.statusCode).to.equal(200);
        const { envelope, chunkHashSha3Hex } = enc.jsonBody as { envelope: string; chunkHashSha3Hex: string };
        expect(chunkHashSha3Hex).to.equal(sha3('stored-zero'));
        // Encrypt retained the envelope server-side beside its hash.
        const stored = await docStore.getField('user-a', 'blobs', 'blob-1', 'chunk:0');
        expect(stored?.envelope).to.equal(envelope);
        expect(stored?.contentHashSha3Hex).to.equal(chunkHashSha3Hex);
        // No envelope supplied: stored mode decrypts by index.
        const decRes = await call(handleUserContentDecryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 0,
        });
        expect(decRes.statusCode).to.equal(200);
        expect(Buffer.from((decRes.jsonBody as { dataB64: string }).dataB64, 'base64').toString('utf8'))
            .to.equal('stored-zero');
        // Empty envelope also selects stored mode.
        const decEmpty = await call(handleUserContentDecryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 0, envelope: '',
        });
        expect(decEmpty.statusCode).to.equal(200);
    });

    it('chunk stored-mode: missing stored chunk is 404 chunk_not_found', async () => {
        const { deps } = makeDeps();
        await enroll(deps);
        expectError(await call(handleUserContentDecryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 3,
        }), 404, 'chunk_not_found');
        expectError(await call(handleUserContentDecryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 3, envelope: '',
        }), 404, 'chunk_not_found');
    });

    it('chunk stored-mode: envelope retained at the wrong index fails GCM as decrypt_failed', async () => {
        const { deps, docStore } = makeDeps();
        await enroll(deps);
        const enc = await call(handleUserContentEncryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 0,
            dataB64: Buffer.from('zero only').toString('base64'),
        });
        const { envelope, chunkHashSha3Hex } = enc.jsonBody as { envelope: string; chunkHashSha3Hex: string };
        // Plant the index-0 envelope under chunk:1; the AAD binds the index,
        // so stored-mode decrypt at index 1 must fail authentication.
        await docStore.putField('user-a', 'blobs', 'blob-1', 'chunk:1', envelope, chunkHashSha3Hex, 0);
        expectError(await call(handleUserContentDecryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 1,
        }), 400, 'decrypt_failed');
    });

    it('chunk decrypt validation: collection, entityId, and index reject 400', async () => {
        const { deps } = makeDeps();
        await enroll(deps);
        const env = 'PCENC:v2:kms:AAAA';
        expectError(await call(handleUserContentDecryptChunk, deps, {
            collection: 'messages', entityId: 'blob-1', index: 0, envelope: env,
        }), 400, 'invalid_request');
        expectError(await call(handleUserContentDecryptChunk, deps, {
            collection: 'blobs', entityId: 'bad/id', index: 0, envelope: env,
        }), 400, 'invalid_request');
        // Empty envelope now selects stored mode: nothing retained at
        // blob-1/chunk:0 in this fresh store, so 404 chunk_not_found.
        expectError(await call(handleUserContentDecryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 0, envelope: '',
        }), 404, 'chunk_not_found');
        expectError(await call(handleUserContentDecryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 1.5, envelope: env,
        }), 400, 'invalid_request');
        expectError(await call(handleUserContentDecryptChunk, deps, {
            collection: 'blobs', entityId: 'blob-1', index: 100001, envelope: env,
        }), 400, 'invalid_request');
    });
});
