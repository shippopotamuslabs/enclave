import { BYOK_PROVIDER_MATRIX } from './byokProviderMatrix';
import { bearerAuthHeaders, isRecord, trimmedNonEmptyString } from './byokShared';

export const OPENROUTER_RANKINGS_DAILY_URL = `${BYOK_PROVIDER_MATRIX.openrouter.baseUrl}/datasets/rankings-daily`;
export const OPENROUTER_TRENDING_WINDOW_DAYS = 7;
export const OPENROUTER_TRENDING_LIMIT = 10;

const RANKINGS_TIMEOUT_MS = 30_000;
const ISO_DAY_REGEX = /^\d{4}-\d{2}-\d{2}$/;
const NON_NEGATIVE_INT_REGEX = /^\d+$/;
const DAY_MS = 24 * 60 * 60 * 1000;

export type RankingsFailureReason =
    | 'rankings_missing_api_key'
    | 'rankings_fetch_failed'
    | 'rankings_upstream_error'
    | 'rankings_invalid_json'
    | 'rankings_malformed_payload';

export type RankingsFetchResult =
    | { kind: 'ok'; modelIds: string[] }
    | { kind: 'unavailable'; reason: RankingsFailureReason; status?: number; cause?: unknown };

function parseUtcDayMs(raw: unknown): number | undefined {
    if (typeof raw !== 'string' || !ISO_DAY_REGEX.test(raw)) {
        return undefined;
    }
    const [year, month, day] = raw.split('-').map((part) => Number.parseInt(part, 10));
    const ms = Date.UTC(year, month - 1, day);
    const check = new Date(ms);
    if (
        check.getUTCFullYear() !== year ||
        check.getUTCMonth() !== month - 1 ||
        check.getUTCDate() !== day
    ) {
        return undefined;
    }
    return ms;
}

/**
 * Ranks models across the trailing UTC day window anchored to `meta.end_date`
 * or the latest valid row date, excluding `"other"`. Returns `undefined` when
 * the top-level payload shape is invalid.
 */
export function aggregateWeeklyTrendingModelIds(
    payload: unknown,
    limit: number = OPENROUTER_TRENDING_LIMIT,
    windowDays: number = OPENROUTER_TRENDING_WINDOW_DAYS,
): string[] | undefined {
    if (!isRecord(payload) || !Array.isArray(payload.data) || payload.data.length === 0) {
        return undefined;
    }
    if (limit <= 0 || windowDays <= 0) {
        return [];
    }
    let anchorDayMs = isRecord(payload.meta) ? parseUtcDayMs(payload.meta.end_date) : undefined;
    if (anchorDayMs === undefined) {
        for (const row of payload.data) {
            if (!isRecord(row)) continue;
            const dayMs = parseUtcDayMs(row.date);
            if (dayMs !== undefined && (anchorDayMs === undefined || dayMs > anchorDayMs)) {
                anchorDayMs = dayMs;
            }
        }
    }
    if (anchorDayMs === undefined) {
        return [];
    }
    const minDayMs = anchorDayMs - (windowDays - 1) * DAY_MS;
    const totals = new Map<string, bigint>();
    for (const row of payload.data) {
        if (!isRecord(row)) continue;
        const dayMs = parseUtcDayMs(row.date);
        if (dayMs === undefined || dayMs < minDayMs || dayMs > anchorDayMs) continue;
        const slug = trimmedNonEmptyString(row.model_permaslug);
        if (!slug || slug.toLowerCase() === 'other') continue;
        const rawTokens = row.total_tokens;
        if (typeof rawTokens !== 'string' || !NON_NEGATIVE_INT_REGEX.test(rawTokens)) continue;
        totals.set(slug, (totals.get(slug) ?? BigInt(0)) + BigInt(rawTokens));
    }
    if (totals.size === 0) {
        return undefined;
    }
    return [...totals.entries()]
        .sort((a, b) => (b[1] > a[1] ? 1 : b[1] < a[1] ? -1 : a[0].localeCompare(b[0])))
        .slice(0, limit)
        .map(([slug]) => slug);
}

/**
 * Builds a `canonical_slug` (including variant suffixes like `:free`) to
 * routable catalog `id` map without letting variant rows clobber the base key.
 */
export function buildCanonicalSlugToModelId(rows: readonly unknown[]): Map<string, string> {
    const map = new Map<string, string>();
    for (const row of rows) {
        if (!isRecord(row)) continue;
        const id = trimmedNonEmptyString(row.id);
        const canonicalSlug = trimmedNonEmptyString(row.canonical_slug);
        if (!id || !canonicalSlug) continue;
        const colonIdx = id.indexOf(':');
        if (colonIdx >= 0) {
            const variantKey = `${canonicalSlug}${id.slice(colonIdx)}`;
            if (!map.has(variantKey)) {
                map.set(variantKey, id);
            }
            continue;
        }
        if (id === canonicalSlug || !map.has(canonicalSlug)) {
            map.set(canonicalSlug, id);
        }
    }
    return map;
}

/** Maps ranked `model_permaslug` values to catalog routable IDs via `canonical_slug`, keeping exact matches. */
export function resolveTrendingIdsToCatalog(
    rankedSlugs: readonly string[],
    canonicalSlugToModelId: ReadonlyMap<string, string>,
): string[] {
    const seen = new Set<string>();
    const resolved: string[] = [];
    for (const slug of rankedSlugs) {
        const mapped = canonicalSlugToModelId.get(slug) ?? slug;
        if (!seen.has(mapped)) {
            seen.add(mapped);
            resolved.push(mapped);
        }
    }
    return resolved;
}

/**
 * Fetches weekly trending model slugs from OpenRouter's Data API, returning a
 * typed `unavailable` outcome when no API key is configured or on fetch, HTTP,
 * or payload errors. Caller abort cancellation propagates unchanged.
 */
export async function fetchWeeklyTrendingModelIds(params: {
    upstreamFetch: typeof fetch;
    apiKey?: string;
    signal?: AbortSignal;
}): Promise<RankingsFetchResult> {
    const headers = bearerAuthHeaders(params.apiKey);
    if (!headers) {
        return { kind: 'unavailable', reason: 'rankings_missing_api_key' };
    }
    const timeoutSignal = AbortSignal.timeout(RANKINGS_TIMEOUT_MS);
    const signal = params.signal ? AbortSignal.any([params.signal, timeoutSignal]) : timeoutSignal;
    let upstream: Response;
    try {
        upstream = await params.upstreamFetch(OPENROUTER_RANKINGS_DAILY_URL, {
            method: 'GET',
            headers,
            redirect: 'manual',
            signal,
        });
    } catch (error) {
        if (params.signal?.aborted) {
            throw error;
        }
        return { kind: 'unavailable', reason: 'rankings_fetch_failed', cause: error };
    }
    if (upstream.status < 200 || upstream.status >= 300) {
        let cancelCause: unknown;
        try {
            await upstream.body?.cancel();
        } catch (error) {
            if (params.signal?.aborted) {
                throw error;
            }
            cancelCause = error;
        }
        return {
            kind: 'unavailable',
            reason: 'rankings_upstream_error',
            status: upstream.status,
            ...(cancelCause !== undefined ? { cause: cancelCause } : {}),
        };
    }
    let payload: unknown;
    try {
        payload = await upstream.json();
    } catch (error) {
        if (params.signal?.aborted) {
            throw error;
        }
        return { kind: 'unavailable', reason: 'rankings_invalid_json', cause: error };
    }
    const modelIds = aggregateWeeklyTrendingModelIds(payload);
    if (modelIds === undefined) {
        return { kind: 'unavailable', reason: 'rankings_malformed_payload' };
    }
    return { kind: 'ok', modelIds };
}
