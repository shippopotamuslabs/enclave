import { expect } from 'chai';
import 'mocha';
import type { Bucket } from '@google-cloud/storage';
import {
    createRemoteConfigFreshnessFloorReader,
    createStorageCatalogBlobStore,
    extractFreshnessFloorFromTemplate,
    parseFreshnessFloorMinutes,
    versionedCatalogBlobPath,
} from './openRouterCatalogStore';

const NOW = 1_700_000_000_000;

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

describe('openRouterCatalogStore (ENC-1082)', () => {
    it('clamps freshness floor minutes into 15..30 and defaults invalid values to 30', () => {
        expect(parseFreshnessFloorMinutes('5')).to.equal(15);
        expect(parseFreshnessFloorMinutes('20')).to.equal(20);
        expect(parseFreshnessFloorMinutes('90')).to.equal(30);
        expect(parseFreshnessFloorMinutes('nope')).to.equal(30);
    });

    it('reads freshness floor from Remote Config template', () => {
        expect(
            extractFreshnessFloorFromTemplate({
                parameters: {
                    provided_catalog_freshness_floor_minutes: { defaultValue: { value: '25' } },
                },
            }),
        ).to.equal(25);
    });

    it('caches freshness floor reader results and falls back to 30 minutes on failure', async () => {
        let now = NOW;
        let fetches = 0;
        let shouldThrow = false;
        const readFloor = createRemoteConfigFreshnessFloorReader(
            async () => {
                fetches += 1;
                if (shouldThrow) throw new Error('rc down');
                return { parameters: { provided_catalog_freshness_floor_minutes: { defaultValue: { value: '20' } } } };
            },
            () => now,
        );

        expect(await readFloor()).to.equal(20 * 60 * 1000);
        expect(await readFloor()).to.equal(20 * 60 * 1000);
        expect(fetches).to.equal(1);

        now += 6 * 60 * 1000;
        shouldThrow = true;
        expect(await readFloor()).to.equal(30 * 60 * 1000);
        expect(fetches).to.equal(2);
    });

    it('returns missing on Storage 404 without an extra exists() call', async () => {
        const store = createStorageCatalogBlobStore(
            fakeBucket({
                download: async () => {
                    throw Object.assign(new Error('not found'), { code: 404 });
                },
            }),
        );
        expect(await store.read('server_cache/missing.json')).to.deep.equal({ kind: 'missing' });
    });

    it('returns corrupt with cause on invalid JSON', async () => {
        const store = createStorageCatalogBlobStore(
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

    it('returns corrupt invalid_shape when builtAt or models are invalid', async () => {
        const store = createStorageCatalogBlobStore(
            fakeBucket({
                download: async () => [Buffer.from(JSON.stringify({ builtAt: 0, models: [] }), 'utf8')],
            }),
        );
        expect(await store.read('server_cache/bad.json')).to.deep.equal({
            kind: 'corrupt',
            reason: 'invalid_shape',
        });
    });

    it('formats immutable versioned blob paths using builtAt and lock token', () => {
        expect(versionedCatalogBlobPath(1234, 'tok-1')).to.equal('server_cache/openrouter_catalog_1234_tok-1.json');
    });

    it('preserves valid deduplicated trendingModelIds strings when reading a blob (ENC-1331)', async () => {
        const store = createStorageCatalogBlobStore(
            fakeBucket({
                download: async () => [
                    Buffer.from(
                        JSON.stringify({
                            builtAt: NOW,
                            modelCount: 1,
                            models: [{ id: 'a/b', name: 'A/B', endpoints: [] }],
                            trendingModelIds: [' a/b ', '', 42, 'a/b', 'c/d'],
                        }),
                        'utf8',
                    ),
                ],
            }),
        );
        const result = await store.read('server_cache/with-trending.json');
        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(result.blob.trendingModelIds).to.deep.equal(['a/b', 'c/d']);
    });
});
