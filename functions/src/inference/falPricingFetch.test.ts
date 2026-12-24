import { expect } from 'chai';
import 'mocha';
import {
    FAL_PRICING_BATCH_SIZE,
    FalPricingUpstreamCause,
    fetchPricingBatchWithRetry,
    normalizeFalPricingPayload,
    parseUnitPriceMicroUsd,
    PRICING_DEFAULT_MAX_RETRIES,
} from './falPricingFetch';

// Live Fal payload captured 2026-12-25 from rebuildFalPricing logs (ENC-1101).
const LIVE_PRICES_PAYLOAD = {
    prices: [
        { endpoint_id: 'openai/gpt-image-2.5/sunburst/text-to-image', unit_price: 1, unit: 'units', currency: 'USD' },
        { endpoint_id: 'fal-ai/esrgan', unit_price: 0.000575, unit: 'compute seconds', currency: 'USD' },
        { endpoint_id: 'bytedance/seedream/v5/pro/edit', unit_price: 0.0675, unit: 'units', currency: 'USD' },
        { endpoint_id: 'fal-ai/kling-video/v3/standard/image-to-video', unit_price: 0.14, unit: 'seconds', currency: 'USD' },
        { endpoint_id: 'fal-ai/flux-pro/v1.1', unit_price: 0.04, unit: 'megapixels', currency: 'USD' },
    ],
};

describe('fal pricing parsing (ENC-1101)', () => {
    it('converts unit_price to integer micro-USD with rounding', () => {
        expect(parseUnitPriceMicroUsd(0.04)).to.equal(40_000);
        expect(parseUnitPriceMicroUsd(0.07)).to.equal(70_000);
        expect(parseUnitPriceMicroUsd(1.2)).to.equal(1_200_000);
        expect(parseUnitPriceMicroUsd(0.0400004)).to.equal(40_000);
        expect(parseUnitPriceMicroUsd('0.055')).to.equal(55_000);
        expect(parseUnitPriceMicroUsd(' 0.04 ')).to.equal(40_000);
    });

    it('fails closed on unparseable or non-positive unit_price values', () => {
        for (const value of [0, -0.04, NaN, Infinity, 'abc', '', '0x10', null, undefined, true, {}]) {
            expect(parseUnitPriceMicroUsd(value), String(value)).to.equal(undefined);
        }
    });

    it('fails closed when the micro-USD conversion overflows or loses precision', () => {
        expect(parseUnitPriceMicroUsd(1e303)).to.equal(undefined);
        expect(parseUnitPriceMicroUsd('1e303')).to.equal(undefined);
        expect(parseUnitPriceMicroUsd(1e20)).to.equal(undefined);
    });

    it('normalizes pricing array payloads and skips unparseable rows', () => {
        const parsed = normalizeFalPricingPayload({
            pricing: [
                { endpoint_id: 'fal-ai/img-a', unit_price: 0.04, unit: 'image', currency: 'usd' },
                { endpoint_id: 'fal-ai/vid-a', unit_price: '1.20', unit: 'VIDEO', currency: 'USD' },
                { endpoint_id: 'fal-ai/bad', unit_price: 'free', unit: 'image', currency: 'USD' },
            ],
        });
        expect(parsed?.get('fal-ai/img-a')).to.deep.equal({
            endpointId: 'fal-ai/img-a',
            unitPriceMicroUsd: 40_000,
            billingUnit: 'image',
            currency: 'USD',
        });
        expect(parsed?.get('fal-ai/vid-a')?.unitPriceMicroUsd).to.equal(1_200_000);
        expect(parsed?.has('fal-ai/bad')).to.equal(false);
    });

    it('normalizes the live fal prices array payload (ENC-1101)', () => {
        const parsed = normalizeFalPricingPayload(LIVE_PRICES_PAYLOAD);
        expect(parsed?.size).to.equal(5);
        expect(parsed?.get('openai/gpt-image-2.5/sunburst/text-to-image')).to.deep.equal({
            endpointId: 'openai/gpt-image-2.5/sunburst/text-to-image',
            unitPriceMicroUsd: 1_000_000,
            billingUnit: 'units',
            currency: 'USD',
        });
        expect(parsed?.get('fal-ai/esrgan')).to.deep.equal({
            endpointId: 'fal-ai/esrgan',
            unitPriceMicroUsd: 575,
            billingUnit: 'compute seconds',
            currency: 'USD',
        });
        expect(parsed?.get('bytedance/seedream/v5/pro/edit')).to.deep.equal({
            endpointId: 'bytedance/seedream/v5/pro/edit',
            unitPriceMicroUsd: 67_500,
            billingUnit: 'units',
            currency: 'USD',
        });
        expect(parsed?.get('fal-ai/kling-video/v3/standard/image-to-video')).to.deep.equal({
            endpointId: 'fal-ai/kling-video/v3/standard/image-to-video',
            unitPriceMicroUsd: 140_000,
            billingUnit: 'seconds',
            currency: 'USD',
        });
        expect(parsed?.get('fal-ai/flux-pro/v1.1')).to.deep.equal({
            endpointId: 'fal-ai/flux-pro/v1.1',
            unitPriceMicroUsd: 40_000,
            billingUnit: 'megapixels',
            currency: 'USD',
        });
    });

    it('normalizes bare-array and endpoint-map payload shapes', () => {
        const bare = normalizeFalPricingPayload([
            { endpoint_id: 'a/b', unit_price: 0.03, unit: 'image', currency: 'USD' },
        ]);
        expect(bare?.get('a/b')?.unitPriceMicroUsd).to.equal(30_000);
        const mapped = normalizeFalPricingPayload({
            'a/b': { unit_price: 0.03, unit: 'image', currency: 'USD' },
        });
        expect(mapped?.get('a/b')?.unitPriceMicroUsd).to.equal(30_000);
    });

    it('returns undefined for unrecognizable payload shapes', () => {
        expect(normalizeFalPricingPayload('nope')).to.equal(undefined);
        expect(normalizeFalPricingPayload(42)).to.equal(undefined);
        expect(normalizeFalPricingPayload({ pricing: 'nope' })).to.equal(undefined);
    });
});

const API_KEY = 'server-fal-key';
const noSleep = async (): Promise<void> => undefined;

function pricingPayload(ids: string[]): string {
    return JSON.stringify({
        pricing: ids.map((id) => ({
            endpoint_id: id,
            unit_price: 0.04,
            unit: 'image',
            currency: 'USD',
        })),
    });
}

describe('fetchPricingBatchWithRetry (ENC-1101)', () => {
    it('ok batch sends at most 50 endpoint_id params with the fal auth header', async () => {
        const ids = Array.from({ length: FAL_PRICING_BATCH_SIZE }, (_, i) => `vendor/model-${i}`);
        const seen: Array<{ url: string; init: RequestInit }> = [];
        const outcome = await fetchPricingBatchWithRetry(
            ids,
            {
                upstreamFetch: (async (url: string | URL | Request, init?: RequestInit) => {
                    seen.push({ url: String(url), init: init ?? {} });
                    return new Response(pricingPayload(ids), { status: 200 });
                }) as typeof fetch,
            },
            API_KEY,
            2,
            noSleep,
        );
        expect(outcome.kind).to.equal('ok');
        if (outcome.kind !== 'ok') return;
        expect(outcome.entries.size).to.equal(FAL_PRICING_BATCH_SIZE);
        expect(seen).to.have.lengthOf(1);
        const params = new URL(seen[0].url).searchParams.getAll('endpoint_id');
        expect(params).to.have.lengthOf(FAL_PRICING_BATCH_SIZE);
        expect(params.length).to.be.at.most(FAL_PRICING_BATCH_SIZE);
        expect((seen[0].init.headers as Record<string, string>).Authorization).to.equal(`Key ${API_KEY}`);
        expect(seen[0].init.redirect).to.equal('manual');
        expect(seen[0].init.signal).to.be.an.instanceOf(AbortSignal);
    });

    it('ok batch parses the live fal prices array payload (ENC-1101)', async () => {
        const ids = LIVE_PRICES_PAYLOAD.prices.map((row) => row.endpoint_id);
        const outcome = await fetchPricingBatchWithRetry(
            ids,
            {
                upstreamFetch: (async () => {
                    return new Response(JSON.stringify(LIVE_PRICES_PAYLOAD), { status: 200 });
                }) as typeof fetch,
            },
            API_KEY,
            2,
            noSleep,
        );
        expect(outcome.kind).to.equal('ok');
        if (outcome.kind !== 'ok') return;
        expect(outcome.entries.size).to.equal(ids.length);
        for (const id of ids) {
            expect(outcome.entries.has(id), id).to.equal(true);
        }
        expect(outcome.entries.get('bytedance/seedream/v5/pro/edit')?.unitPriceMicroUsd).to.equal(67_500);
        expect(outcome.entries.get('fal-ai/esrgan')?.unitPriceMicroUsd).to.equal(575);
        expect(outcome.entries.get('fal-ai/esrgan')?.billingUnit).to.equal('compute seconds');
        expect(outcome.entries.get('fal-ai/flux-pro/v1.1')?.currency).to.equal('USD');
    });

    it('retries 429 then 5xx then succeeds', async () => {
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    if (calls === 1) {
                        return new Response('slow down', { status: 429, headers: { 'Retry-After': '1' } });
                    }
                    if (calls === 2) {
                        return new Response('boom', { status: 503 });
                    }
                    return new Response(pricingPayload(['fal-ai/img-a']), { status: 200 });
                }) as typeof fetch,
            },
            API_KEY,
            2,
            noSleep,
        );
        expect(outcome.kind).to.equal('ok');
        expect(calls).to.equal(3);
    });

    it('retries-exhausted returns the upstream error status', async () => {
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    return new Response('boom', { status: 503 });
                }) as typeof fetch,
            },
            API_KEY,
            1,
            noSleep,
        );
        expect(outcome.kind).to.equal('error');
        if (outcome.kind !== 'error') return;
        expect(outcome.status).to.equal(503);
        expect(calls).to.equal(2);
    });

    it('non-2xx other than 429/5xx returns immediately without retry', async () => {
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    return new Response('forbidden', { status: 403 });
                }) as typeof fetch,
            },
            API_KEY,
            2,
            noSleep,
        );
        expect(outcome.kind).to.equal('error');
        if (outcome.kind !== 'error') return;
        expect(outcome.status).to.equal(403);
        expect(calls).to.equal(1);
    });

    it('attaches a bounded upstream body snippet and endpoint count to the cause on an immediate 400', async () => {
        const detail = 'endpoint_id batch is not valid';
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a', 'fal-ai/img-b'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    return new Response(JSON.stringify({ detail }), { status: 400 });
                }) as typeof fetch,
            },
            API_KEY,
            2,
            noSleep,
        );
        expect(outcome.kind).to.equal('error');
        if (outcome.kind !== 'error') return;
        expect(outcome.status).to.equal(400);
        expect(calls).to.equal(1);
        const cause = outcome.cause as FalPricingUpstreamCause;
        expect(cause.status).to.equal(400);
        expect(cause.body).to.be.a('string').and.include(detail);
        expect(cause.endpointIdCount).to.equal(2);
    });

    it('attaches the final attempt body snippet after retries are exhausted', async () => {
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a', 'fal-ai/img-b'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    return new Response(`transient-${calls}`, { status: 503 });
                }) as typeof fetch,
            },
            API_KEY,
            1,
            noSleep,
        );
        expect(outcome.kind).to.equal('error');
        if (outcome.kind !== 'error') return;
        expect(outcome.status).to.equal(503);
        expect(calls).to.equal(2);
        const cause = outcome.cause as FalPricingUpstreamCause;
        expect(cause.status).to.equal(503);
        expect(cause.body).to.equal('transient-2');
        expect(cause.endpointIdCount).to.equal(2);
    });

    it('still returns a clean upstream error when the pricing error body cannot be read', async () => {
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a', 'fal-ai/img-b'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    return {
                        status: 400,
                        headers: new Headers(),
                        body: {
                            getReader: () => ({
                                read: async () => {
                                    throw new TypeError('stream exploded');
                                },
                                cancel: async () => undefined,
                                releaseLock: () => undefined,
                            }),
                        },
                    } as unknown as Response;
                }) as typeof fetch,
            },
            API_KEY,
            2,
            noSleep,
        );
        expect(outcome.kind).to.equal('error');
        if (outcome.kind !== 'error') return;
        expect(outcome.status).to.equal(400);
        expect(calls).to.equal(1);
        const cause = outcome.cause as FalPricingUpstreamCause;
        expect(cause.status).to.equal(400);
        expect(cause.body).to.equal(undefined);
        expect(cause.endpointIdCount).to.equal(2);
    });

    it('retries any json() rejection then succeeds', async () => {
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    if (calls === 1) {
                        return {
                            status: 200,
                            headers: new Headers(),
                            body: null,
                            json: async () => {
                                throw new TypeError('stream exploded');
                            },
                        } as unknown as Response;
                    }
                    return new Response(pricingPayload(['fal-ai/img-a']), { status: 200 });
                }) as typeof fetch,
            },
            API_KEY,
            2,
            noSleep,
        );
        expect(outcome.kind).to.equal('ok');
        expect(calls).to.equal(2);
    });

    it('retries fetch rejections including DOMException timeouts then succeeds', async () => {
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    if (calls === 1) {
                        throw new DOMException('timed out', 'TimeoutError');
                    }
                    return new Response(pricingPayload(['fal-ai/img-a']), { status: 200 });
                }) as typeof fetch,
            },
            API_KEY,
            2,
            noSleep,
        );
        expect(outcome.kind).to.equal('ok');
        expect(calls).to.equal(2);
    });

    it('unrecognizable payload shape maps to 502 without retry', async () => {
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    return new Response(JSON.stringify({ pricing: 'nope' }), { status: 200 });
                }) as typeof fetch,
            },
            API_KEY,
            2,
            noSleep,
        );
        expect(outcome.kind).to.equal('error');
        if (outcome.kind !== 'error') return;
        expect(outcome.status).to.equal(502);
        expect(calls).to.equal(1);
        const cause = outcome.cause as FalPricingUpstreamCause;
        expect(cause.status).to.equal(200);
        expect(cause.body).to.be.a('string').and.include('nope');
        expect(cause.endpointIdCount).to.equal(1);
    });

    it('attaches a bounded payload snippet to the cause on an unrecognized 200 payload shape', async () => {
        const detail = `unrecognized-shape-${'x'.repeat(1500)}`;
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a', 'fal-ai/img-b'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    return new Response(JSON.stringify({ detail }), { status: 200 });
                }) as typeof fetch,
            },
            API_KEY,
            2,
            noSleep,
        );
        expect(outcome.kind).to.equal('error');
        if (outcome.kind !== 'error') return;
        expect(outcome.status).to.equal(502);
        expect(calls).to.equal(1);
        const cause = outcome.cause as FalPricingUpstreamCause;
        expect(cause.status).to.equal(200);
        expect(cause.body).to.be.a('string');
        expect(cause.body!.length).to.be.at.most(1000);
        expect(cause.body).to.include('unrecognized-shape-');
        expect(cause.endpointIdCount).to.equal(2);
    });

    it('attaches the payload snippet to the cause when a recognizable 200 batch yields no priced entries', async () => {
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    // Recognizable array shape, but the row carries no
                    // price fields the parser understands.
                    return new Response(
                        JSON.stringify({
                            pricing: [{ endpoint_id: 'fal-ai/img-a', unit: 'image', currency: 'USD' }],
                        }),
                        { status: 200 },
                    );
                }) as typeof fetch,
            },
            API_KEY,
            2,
            noSleep,
        );
        expect(outcome.kind).to.equal('error');
        if (outcome.kind !== 'error') return;
        expect(outcome.status).to.equal(502);
        expect(calls).to.equal(1);
        const cause = outcome.cause as FalPricingUpstreamCause;
        expect(cause.status).to.equal(200);
        expect(cause.body).to.be.a('string').and.include('fal-ai/img-a');
        expect(cause.endpointIdCount).to.equal(1);
    });

    it('returns ok with empty entries when a 200 batch carries no rows', async () => {
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a', 'fal-ai/img-b'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    // Fal omits unpriced endpoints: an empty pricing
                    // array is a successful batch with no entries,
                    // not a batch failure.
                    return new Response(JSON.stringify({ pricing: [] }), { status: 200 });
                }) as typeof fetch,
            },
            API_KEY,
            2,
            noSleep,
        );
        expect(outcome.kind).to.equal('ok');
        if (outcome.kind !== 'ok') return;
        expect(outcome.entries.size).to.equal(0);
        expect(calls).to.equal(1);
    });

    it('sanitizes NaN, Infinity, and negative maxRetries to the finite default', async () => {
        for (const maxRetries of [NaN, Infinity, -3]) {
            let calls = 0;
            const outcome = await fetchPricingBatchWithRetry(
                ['fal-ai/img-a'],
                {
                    upstreamFetch: (async () => {
                        calls += 1;
                        return new Response('boom', { status: 503 });
                    }) as typeof fetch,
                },
                API_KEY,
                maxRetries,
                noSleep,
            );
            expect(outcome.kind, String(maxRetries)).to.equal('error');
            // Default is 4 retries: 1 initial attempt + 4 retries.
            expect(calls, String(maxRetries)).to.equal(5);
        }
    });

    it('caps large finite maxRetries at 5 and floors fractional values', async () => {
        let cappedCalls = 0;
        const capped = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a'],
            {
                upstreamFetch: (async () => {
                    cappedCalls += 1;
                    return new Response('boom', { status: 503 });
                }) as typeof fetch,
            },
            API_KEY,
            999,
            noSleep,
        );
        expect(capped.kind).to.equal('error');
        expect(cappedCalls).to.equal(6);

        let flooredCalls = 0;
        const floored = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a'],
            {
                upstreamFetch: (async () => {
                    flooredCalls += 1;
                    return new Response('boom', { status: 503 });
                }) as typeof fetch,
            },
            API_KEY,
            1.9,
            noSleep,
        );
        expect(floored.kind).to.equal('error');
        expect(flooredCalls).to.equal(2);
    });

    it('honors Retry-After: 30 on a 429 by sleeping 30000ms (ENC-1101)', async () => {
        const sleeps: number[] = [];
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    if (calls === 1) {
                        return new Response('slow down', { status: 429, headers: { 'Retry-After': '30' } });
                    }
                    return new Response(pricingPayload(['fal-ai/img-a']), { status: 200 });
                }) as typeof fetch,
            },
            API_KEY,
            PRICING_DEFAULT_MAX_RETRIES,
            async (ms: number) => {
                sleeps.push(ms);
            },
        );
        expect(outcome.kind).to.equal('ok');
        expect(calls).to.equal(2);
        expect(sleeps).to.deep.equal([30_000]);
    });

    it('retries past the old 2-retry limit under the default: 429 x3 then ok (ENC-1101)', async () => {
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    if (calls <= 3) {
                        return new Response('slow down', { status: 429, headers: { 'Retry-After': '1' } });
                    }
                    return new Response(pricingPayload(['fal-ai/img-a']), { status: 200 });
                }) as typeof fetch,
            },
            API_KEY,
            PRICING_DEFAULT_MAX_RETRIES,
            noSleep,
        );
        expect(outcome.kind).to.equal('ok');
        expect(calls).to.equal(4);
    });

    it('keeps base-250ms doubling for headerless retries (ENC-1101)', async () => {
        const sleeps: number[] = [];
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    if (calls <= 2) {
                        return new Response('boom', { status: 503 });
                    }
                    return new Response(pricingPayload(['fal-ai/img-a']), { status: 200 });
                }) as typeof fetch,
            },
            API_KEY,
            PRICING_DEFAULT_MAX_RETRIES,
            async (ms: number) => {
                sleeps.push(ms);
            },
        );
        expect(outcome.kind).to.equal('ok');
        expect(sleeps).to.deep.equal([250, 500]);
    });

    it('stops before a Retry-After sleep that would exceed the deadline (ENC-1101)', async () => {
        const fakeNow = 1_000_000;
        const sleeps: number[] = [];
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    return new Response('slow down', { status: 429, headers: { 'Retry-After': '60' } });
                }) as typeof fetch,
            },
            API_KEY,
            PRICING_DEFAULT_MAX_RETRIES,
            async (ms: number) => {
                sleeps.push(ms);
            },
            { deadlineMs: fakeNow + 30_000, nowMs: () => fakeNow },
        );
        expect(outcome.kind).to.equal('error');
        if (outcome.kind !== 'error') return;
        expect(outcome.status).to.equal(429);
        expect(calls).to.equal(1);
        expect(sleeps).to.deep.equal([]);
        const cause = outcome.cause as FalPricingUpstreamCause;
        expect(cause.status).to.equal(429);
        expect(cause.endpointIdCount).to.equal(1);
    });

    it('returns 502 without fetching when already past the deadline (ENC-1101)', async () => {
        const fakeNow = 1_000_000;
        let calls = 0;
        const outcome = await fetchPricingBatchWithRetry(
            ['fal-ai/img-a', 'fal-ai/img-b'],
            {
                upstreamFetch: (async () => {
                    calls += 1;
                    return new Response(pricingPayload(['fal-ai/img-a']), { status: 200 });
                }) as typeof fetch,
            },
            API_KEY,
            PRICING_DEFAULT_MAX_RETRIES,
            noSleep,
            { deadlineMs: fakeNow - 1, nowMs: () => fakeNow },
        );
        expect(outcome.kind).to.equal('error');
        if (outcome.kind !== 'error') return;
        expect(outcome.status).to.equal(502);
        expect(calls).to.equal(0);
        const cause = outcome.cause as FalPricingUpstreamCause;
        expect(cause.status).to.equal(502);
        expect(cause.body).to.equal(undefined);
        expect(cause.endpointIdCount).to.equal(2);
    });
});
