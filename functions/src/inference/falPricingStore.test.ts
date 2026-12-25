import { expect } from 'chai';
import 'mocha';
import type { Bucket } from '@google-cloud/storage';
import {
    createStoragePricingBlobStore,
    FalPricingBlob,
    versionedPricingBlobPath,
} from './falPricingStore';

function fakeBucket(handler: {
    download?: () => Promise<[Buffer]>;
    save?: () => Promise<void>;
    delete?: () => Promise<void>;
}): Bucket {
    return {
        file: () => ({
            download: handler.download ?? (async () => [Buffer.from('{}', 'utf8')]),
            save: handler.save ?? (async () => undefined),
            delete: handler.delete ?? (async () => undefined),
        }),
    } as unknown as Bucket;
}

const VALID_BLOB: FalPricingBlob = {
    builtAt: 1_700_000_000_000,
    modelCount: 2,
    entries: {
        'fal-ai/img-a': { kind: 'image', unitPriceMicroUsd: 40_000, billingUnit: 'image', currency: 'USD' },
        'fal-ai/vid-a': { kind: 'video', unitPriceMicroUsd: 1_200_000, billingUnit: 'video', currency: 'USD' },
    },
};

describe('falPricingStore (ENC-1101)', () => {
    it('formats immutable versioned blob paths using builtAt and lock token', () => {
        expect(versionedPricingBlobPath(1234, 'tok-1')).to.equal('server_cache/fal_pricing_1234_tok-1.json');
    });

    it('round-trips a written blob through Storage', async () => {
        const saved = new Map<string, Buffer>();
        const capturing = createStoragePricingBlobStore({
            file: (path: string) => ({
                download: async () => {
                    const found = saved.get(path);
                    if (!found) throw Object.assign(new Error('nf'), { code: 404 });
                    return [found];
                },
                save: async (buf: Buffer) => {
                    saved.set(path, buf);
                },
                delete: async () => undefined,
            }),
        } as unknown as Bucket);
        const bytes = await capturing.write('server_cache/fal_pricing_1_t.json', VALID_BLOB);
        expect(bytes).to.be.greaterThan(0);
        const read = await capturing.read('server_cache/fal_pricing_1_t.json');
        expect(read).to.deep.equal({ kind: 'ok', blob: VALID_BLOB });
    });

    it('returns missing on Storage 404 without an extra exists() call', async () => {
        const store = createStoragePricingBlobStore(
            fakeBucket({
                download: async () => {
                    throw Object.assign(new Error('not found'), { code: 404 });
                },
            }),
        );
        expect(await store.read('server_cache/missing.json')).to.deep.equal({ kind: 'missing' });
    });

    it('returns corrupt with cause on invalid JSON', async () => {
        const store = createStoragePricingBlobStore(
            fakeBucket({
                download: async () => [Buffer.from('{not-json', 'utf8')],
            }),
        );
        const result = await store.read('server_cache/corrupt.json');
        expect(result.kind).to.equal('corrupt');
        if (result.kind !== 'corrupt') return;
        expect(result.reason).to.equal('invalid_json');
        expect(result.cause).to.be.instanceOf(SyntaxError);
    });

    it('returns corrupt invalid_shape when builtAt or entries are invalid', async () => {
        for (const body of [
            { builtAt: 0, entries: {} },
            { builtAt: 5, entries: [] },
            { builtAt: 5 },
        ]) {
            const store = createStoragePricingBlobStore(
                fakeBucket({
                    download: async () => [Buffer.from(JSON.stringify(body), 'utf8')],
                }),
            );
            expect(await store.read('server_cache/bad.json')).to.deep.equal({
                kind: 'corrupt',
                reason: 'invalid_shape',
            });
        }
    });

    it('drops malformed entries on read and keeps valid ones', async () => {
        const body = {
            builtAt: 99,
            modelCount: 3,
            entries: {
                'fal-ai/good': { kind: 'image', unitPriceMicroUsd: 40_000, billingUnit: 'image', currency: 'USD' },
                'fal-ai/bad-kind': { kind: 'audio', unitPriceMicroUsd: 40_000, billingUnit: 'image', currency: 'USD' },
                'fal-ai/bad-price': { kind: 'image', unitPriceMicroUsd: -1, billingUnit: 'image', currency: 'USD' },
            },
        };
        const store = createStoragePricingBlobStore(
            fakeBucket({
                download: async () => [Buffer.from(JSON.stringify(body), 'utf8')],
            }),
        );
        const result = await store.read('server_cache/mixed.json');
        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(Object.keys(result.blob.entries)).to.deep.equal(['fal-ai/good']);
        // Stored modelCount (3) is ignored; the count tracks surviving entries.
        expect(result.blob.modelCount).to.equal(1);
    });

    it('normalizes billingUnit and currency case on read and drops non-USD entries', async () => {
        const body = {
            builtAt: 99,
            modelCount: 99,
            entries: {
                'fal-ai/mixed-case': { kind: 'image', unitPriceMicroUsd: 40_000, billingUnit: 'IMAGE', currency: 'usd' },
                'fal-ai/mixed-video': { kind: 'video', unitPriceMicroUsd: 900_000, billingUnit: 'Video', currency: 'Usd' },
                'fal-ai/eur': { kind: 'image', unitPriceMicroUsd: 44_000, billingUnit: 'image', currency: 'EUR' },
                'fal-ai/lower-eur': { kind: 'image', unitPriceMicroUsd: 44_000, billingUnit: 'image', currency: 'eur' },
            },
        };
        const store = createStoragePricingBlobStore(
            fakeBucket({
                download: async () => [Buffer.from(JSON.stringify(body), 'utf8')],
            }),
        );
        const result = await store.read('server_cache/case.json');
        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(result.blob.entries).to.deep.equal({
            'fal-ai/mixed-case': { kind: 'image', unitPriceMicroUsd: 40_000, billingUnit: 'image', currency: 'USD' },
            'fal-ai/mixed-video': { kind: 'video', unitPriceMicroUsd: 900_000, billingUnit: 'video', currency: 'USD' },
        });
        expect(result.blob.modelCount).to.equal(2);
    });
});
