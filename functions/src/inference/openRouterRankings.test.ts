import { expect } from 'chai';
import 'mocha';
import {
    aggregateWeeklyTrendingModelIds,
    buildCanonicalSlugToModelId,
    fetchWeeklyTrendingModelIds,
    OPENROUTER_RANKINGS_DAILY_URL,
    resolveTrendingIdsToCatalog,
} from './openRouterRankings';

describe('openRouterRankings', () => {
    it('aggregates trailing 7 UTC days with BigInt sums, excludes other, and caps at 10', () => {
        const rows: Array<Record<string, unknown>> = [
            { date: '2026-12-23', model_permaslug: 'old/model', total_tokens: '999999999999999999999' },
            { date: '2026-12-30', model_permaslug: 'other', total_tokens: '999999999999999999999' },
            { date: '2026-12-30', model_permaslug: 'bad/tokens', total_tokens: '12.5' },
            { date: '2026-12-24', model_permaslug: 'top/one', total_tokens: '9007199254740993' },
            { date: '2026-12-30', model_permaslug: 'top/one', total_tokens: '10' },
            { date: '2026-12-30', model_permaslug: 'top/two', total_tokens: '9007199254740993' },
        ];
        for (let i = 3; i <= 12; i += 1) {
            rows.push({
                date: '2026-12-29',
                model_permaslug: `ranked/m${String(i).padStart(2, '0')}`,
                total_tokens: String(1000 - i),
            });
        }
        const ranked = aggregateWeeklyTrendingModelIds({
            data: rows,
            meta: { end_date: '2026-12-30' },
        });
        expect(ranked).to.have.lengthOf(10);
        expect(ranked?.[0]).to.equal('top/one');
        expect(ranked?.[1]).to.equal('top/two');
        expect(ranked).to.not.include('old/model');
        expect(ranked).to.not.include('other');
        expect(ranked).to.not.include('bad/tokens');
        expect(ranked?.[9]).to.equal('ranked/m10');
    });

    it('returns undefined when top-level payload shape is invalid or yields no valid rows', () => {
        expect(aggregateWeeklyTrendingModelIds({})).to.equal(undefined);
        expect(aggregateWeeklyTrendingModelIds(null)).to.equal(undefined);
        expect(aggregateWeeklyTrendingModelIds({ data: [] })).to.equal(undefined);
        expect(
            aggregateWeeklyTrendingModelIds({
                data: [{ date: '2026-12-30', model_permaslug: 'bad/tokens', total_tokens: '12.5' }],
            }),
        ).to.equal(undefined);
    });

    it('propagates caller AbortSignal cancellation during json parsing', async () => {
        const controller = new AbortController();
        const abortReason = new DOMException('cancelled during body read', 'AbortError');
        let caught: unknown;
        try {
            await fetchWeeklyTrendingModelIds({
                apiKey: 'or-key',
                signal: controller.signal,
                upstreamFetch: (async () =>
                    ({
                        status: 200,
                        json: async () => {
                            controller.abort(abortReason);
                            throw abortReason;
                        },
                    }) as unknown as Response) as typeof fetch,
            });
        } catch (error) {
            caught = error;
        }
        expect(caught).to.equal(abortReason);
    });

    it('prefers base canonical_slug match and keeps variant suffixes separate', () => {
        const map = buildCanonicalSlugToModelId([
            { id: 'acme/alpha:free', canonical_slug: 'acme/alpha-20261201' },
            { id: 'acme/alpha', canonical_slug: 'acme/alpha-20261201' },
        ]);
        expect(
            resolveTrendingIdsToCatalog(
                ['acme/alpha-20261201', 'acme/alpha-20261201:free', 'openai/gpt-5'],
                map,
            ),
        ).to.deep.equal(['acme/alpha', 'acme/alpha:free', 'openai/gpt-5']);
    });

    it('returns rankings_missing_api_key without issuing an HTTP call when apiKey is absent', async () => {
        let called = false;
        const res = await fetchWeeklyTrendingModelIds({
            upstreamFetch: (async () => {
                called = true;
                return new Response('', { status: 401 });
            }) as typeof fetch,
        });
        expect(called).to.equal(false);
        expect(res).to.deep.equal({
            kind: 'unavailable',
            reason: 'rankings_missing_api_key',
        });
    });

    it('reports rankings_upstream_error with status 401 when unauthorized', async () => {
        const urls: string[] = [];
        const res = await fetchWeeklyTrendingModelIds({
            apiKey: 'or-key',
            upstreamFetch: (async (url: string | URL | Request) => {
                urls.push(String(url));
                return new Response('unauthorized', { status: 401 });
            }) as typeof fetch,
        });
        expect(urls[0]).to.equal(OPENROUTER_RANKINGS_DAILY_URL);
        expect(res).to.deep.equal({
            kind: 'unavailable',
            reason: 'rankings_upstream_error',
            status: 401,
        });
    });

    it('reports rankings_upstream_error with status 429 and cancels body when rate-limited', async () => {
        let cancelled = 0;
        const res = await fetchWeeklyTrendingModelIds({
            apiKey: 'or-key',
            upstreamFetch: (async () => {
                const stream = new ReadableStream({
                    cancel() {
                        cancelled += 1;
                    },
                });
                return new Response(stream, { status: 429 });
            }) as typeof fetch,
        });
        expect(cancelled).to.equal(1);
        expect(res).to.deep.equal({
            kind: 'unavailable',
            reason: 'rankings_upstream_error',
            status: 429,
        });
    });

    it('reports rankings_fetch_failed preserving cause when fetch throws', async () => {
        const rootCause = new Error('network down');
        const res = await fetchWeeklyTrendingModelIds({
            apiKey: 'or-key',
            upstreamFetch: (async () => {
                throw rootCause;
            }) as typeof fetch,
        });
        expect(res.kind).to.equal('unavailable');
        if (res.kind !== 'unavailable') return;
        expect(res.reason).to.equal('rankings_fetch_failed');
        expect(res.cause).to.equal(rootCause);
    });

    it('propagates caller AbortSignal cancellation unchanged', async () => {
        const controller = new AbortController();
        const abortReason = new DOMException('cancelled by caller', 'AbortError');
        let caught: unknown;
        try {
            await fetchWeeklyTrendingModelIds({
                apiKey: 'or-key',
                signal: controller.signal,
                upstreamFetch: (async () => {
                    controller.abort(abortReason);
                    throw abortReason;
                }) as typeof fetch,
            });
        } catch (error) {
            caught = error;
        }
        expect(caught).to.equal(abortReason);
    });

    it('reports rankings_invalid_json when body is not valid JSON', async () => {
        const res = await fetchWeeklyTrendingModelIds({
            apiKey: 'or-key',
            upstreamFetch: (async () => new Response('{bad', { status: 200 })) as typeof fetch,
        });
        expect(res.kind).to.equal('unavailable');
        if (res.kind !== 'unavailable') return;
        expect(res.reason).to.equal('rankings_invalid_json');
    });

    it('reports rankings_malformed_payload when data array is missing', async () => {
        const res = await fetchWeeklyTrendingModelIds({
            apiKey: 'or-key',
            upstreamFetch: (async () => new Response(JSON.stringify({}), { status: 200 })) as typeof fetch,
        });
        expect(res).to.deep.equal({
            kind: 'unavailable',
            reason: 'rankings_malformed_payload',
        });
    });
});
