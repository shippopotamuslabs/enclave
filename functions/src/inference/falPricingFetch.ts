import { isRecord, nonNegativeFiniteNumber } from './byokShared';
import { byokMediaAuthHeader } from './byokProviderMatrix';
import { readBoundedErrorSnippet } from './falMediaShared';

/**
 * ENC-1101: Fal pricing API fetch and payload parsing.
 *
 * Split out of `falPricingBuilder.ts` (stack restructure): this
 * module owns only the pricing-call mechanics — batch URL
 * building, bounded-retry batch fetch, `unit_price` conversion,
 * and payload normalization. Population merge, the single-flight
 * service, and the resolver stay in `falPricingBuilder.ts`.
 * Pricing calls happen only inside builds, never per user request.
 */

export const FAL_PRICING_API_URL = 'https://api.fal.ai/v1/models/pricing';
export const FAL_PRICING_BATCH_SIZE = 50;
// ENC-1101 live evidence 2026-12-25: Fal returned 429
// {"error":"Too Many Requests","message":"Rate limit exceeded"}
// on consecutive retriggers, even after a 150s cooldown, at
// concurrency 6. Lower the fan-out to 2 parallel batch workers
// and allow more retries; see PRICING_RETRY_MAX_MS below.
export const PRICING_DEFAULT_CONCURRENCY = 2;
export const PRICING_DEFAULT_MAX_RETRIES = 4;
const PRICING_UPSTREAM_TIMEOUT_MS = 30_000;
const PRICING_RETRY_BASE_MS = 250;
// Honor the server Retry-After up to 60s. The old 5s cap made the
// client retry inside Fal's rate-limit window and re-arm the 429s
// seen live on 2026-12-25. Headerless retries keep the base-250ms
// exponential doubling, now also capped at this ceiling.
const PRICING_RETRY_MAX_MS = 60_000;
const PRICING_MAX_RETRIES_CAP = 5;
const PRICING_ERROR_BODY_SNIPPET_MAX_CHARS = 1_000;

/**
 * Sanitizes a retry count so the retry loop always terminates:
 * NaN, non-finite, and negative values take the default (4);
 * fractional values floor; large finite values cap at 5 (mirrors
 * the slice-2 catalog cap). The result is always >= 0, so the
 * loop attempts at least once.
 */
function sanitizePricingMaxRetries(value: unknown): number {
    const parsed = nonNegativeFiniteNumber(value);
    const retries = parsed === undefined ? PRICING_DEFAULT_MAX_RETRIES : Math.floor(parsed);
    return Math.min(retries, PRICING_MAX_RETRIES_CAP);
}
export function defaultSleep(ms: number): Promise<void> {
    return new Promise((resolve) => setTimeout(resolve, ms));
}

function nonEmptyString(value: unknown): string | undefined {
    return typeof value === 'string' && value.trim().length > 0 ? value.trim() : undefined;
}

async function cancelBodySafely(response: Response): Promise<void> {
    try {
        await response.body?.cancel();
    } catch {
        // Response body cancellation is best-effort connection cleanup.
    }
}

function retryDelayMs(attempt: number, retryAfterHeader: string | null): number {
    if (retryAfterHeader) {
        const seconds = Number.parseFloat(retryAfterHeader);
        if (Number.isFinite(seconds) && seconds > 0) {
            return Math.min(Math.round(seconds * 1000), PRICING_RETRY_MAX_MS);
        }
    }
    return Math.min(PRICING_RETRY_BASE_MS * Math.pow(2, attempt), PRICING_RETRY_MAX_MS);
}

const NUMERIC_STRING_PATTERN = /^[0-9]*(\.[0-9]+)?([eE][+-]?[0-9]+)?$/;

/**
 * Converts a Fal `unit_price` (USD per billing unit) to integer
 * micro-USD with `Math.round(price * 1_000_000)`. Accepts a finite
 * positive number, or a plain decimal numeric string. Anything else
 * (non-positive, non-finite, unparseable, or a conversion that is
 * not a safe positive integer) fails closed as undefined.
 */
export function parseUnitPriceMicroUsd(value: unknown): number | undefined {
    let price: number;
    if (typeof value === 'number') {
        price = value;
    } else if (typeof value === 'string') {
        const trimmed = value.trim();
        if (!trimmed || !NUMERIC_STRING_PATTERN.test(trimmed) || !/[0-9]/.test(trimmed)) {
            return undefined;
        }
        price = Number(trimmed);
    } else {
        return undefined;
    }
    if (!Number.isFinite(price) || price <= 0) {
        return undefined;
    }
    const microUsd = Math.round(price * 1_000_000);
    return Number.isSafeInteger(microUsd) && microUsd > 0 ? microUsd : undefined;
}

export interface ParsedFalPricingEntry {
    endpointId: string;
    unitPriceMicroUsd: number;
    billingUnit: string;
    currency: string;
}

function firstStringField(row: Record<string, unknown>, keys: string[]): string | undefined {
    for (const key of keys) {
        const value = nonEmptyString(row[key]);
        if (value) {
            return value;
        }
    }
    return undefined;
}

function parsePricingRow(
    row: unknown,
    fallbackEndpointId: string | undefined,
): ParsedFalPricingEntry | undefined {
    if (!isRecord(row)) {
        return undefined;
    }
    const endpointId =
        firstStringField(row, ['endpoint_id', 'endpointId', 'id']) ?? fallbackEndpointId;
    if (!endpointId) {
        return undefined;
    }
    let unitPriceMicroUsd: number | undefined;
    for (const key of ['unit_price', 'unitPrice']) {
        unitPriceMicroUsd = parseUnitPriceMicroUsd(row[key]);
        if (unitPriceMicroUsd !== undefined) {
            break;
        }
    }
    if (unitPriceMicroUsd === undefined) {
        return undefined;
    }
    const billingUnit = firstStringField(row, ['unit', 'billing_unit', 'billingUnit']);
    const currency = firstStringField(row, ['currency']);
    if (!billingUnit || !currency) {
        return undefined;
    }
    return {
        endpointId,
        unitPriceMicroUsd,
        billingUnit: billingUnit.toLowerCase(),
        currency: currency.toUpperCase(),
    };
}

const PRICING_ARRAY_KEYS = ['prices', 'pricing', 'models', 'data', 'items', 'results'] as const;

/**
 * Locates the pricing rows in one Fal response payload. Accepted
 * shapes: a bare array; an object holding an array under
 * `prices` (Fal's live key)/`pricing`/`models`/`data`/`items`/
 * `results`; or an object mapping endpoint IDs to row objects
 * (`keyed` rows carry their endpoint ID as the fallback). Returns
 * undefined when the payload shape is not recognizable at all.
 */
function locatePricingRows(payload: unknown): { rows: unknown[]; keyed: boolean } | undefined {
    if (Array.isArray(payload)) {
        return { rows: payload, keyed: false };
    }
    if (!isRecord(payload)) {
        return undefined;
    }
    for (const key of PRICING_ARRAY_KEYS) {
        const rows = payload[key];
        if (Array.isArray(rows)) {
            return { rows, keyed: false };
        }
    }
    const entries = Object.entries(payload);
    if (entries.length > 0 && entries.every(([, value]) => isRecord(value))) {
        return { rows: entries, keyed: true };
    }
    return undefined;
}

/**
 * Number of pricing rows the payload carried, by the same shape
 * walk as `normalizeFalPricingPayload` (0 for unrecognizable
 * shapes). Lets batch handling tell "Fal returned no rows"
 * (unpriced endpoints omitted; the batch stays ok) apart from
 * "Fal returned rows the parser cannot read" (a parser-shape
 * mismatch worth failing loudly with a payload snippet).
 */
function pricingPayloadRowCount(payload: unknown): number {
    return locatePricingRows(payload)?.rows.length ?? 0;
}

/**
 * Normalizes one Fal pricing response payload into per-endpoint
 * entries. Returns undefined when the payload shape is not
 * recognizable at all (callers fail the batch, hence the build);
 * unparseable individual rows are skipped and their models stay
 * unpriced.
 */
export function normalizeFalPricingPayload(payload: unknown): Map<string, ParsedFalPricingEntry> | undefined {
    const located = locatePricingRows(payload);
    if (!located) {
        return undefined;
    }
    const byEndpoint = new Map<string, ParsedFalPricingEntry>();
    const addRow = (row: unknown, fallbackEndpointId?: string): void => {
        const parsed = parsePricingRow(row, fallbackEndpointId);
        if (parsed && !byEndpoint.has(parsed.endpointId)) {
            byEndpoint.set(parsed.endpointId, parsed);
        }
    };
    for (const row of located.rows) {
        if (located.keyed) {
            const [endpointId, keyedRow] = row as [string, unknown];
            addRow(keyedRow, endpointId);
        } else {
            addRow(row);
        }
    }
    return byEndpoint;
}

/** Typed upstream-error cause carried on terminal pricing batch errors (ENC-1101). */
export interface FalPricingUpstreamCause {
    status: number;
    body: string | undefined;
    endpointIdCount: number;
}

export type FalPricingBatchOutcome =
    | { kind: 'ok'; entries: Map<string, ParsedFalPricingEntry> }
    | { kind: 'error'; status: number; cause?: unknown };

/**
 * Bounded snippet of a 200 pricing payload for terminal-error
 * causes (ENC-1101 diagnostics): stringifies the payload and
 * slices to the shared error-snippet cap. Stringify failures
 * (circular references, BigInt) and non-string results yield
 * undefined so the cause still carries status and count.
 */
function pricingPayloadSnippet(payload: unknown): string | undefined {
    try {
        const serialized = JSON.stringify(payload);
        return typeof serialized === 'string'
            ? serialized.slice(0, PRICING_ERROR_BODY_SNIPPET_MAX_CHARS)
            : undefined;
    } catch {
        return undefined;
    }
}

function pricingBatchUrl(endpointIds: string[]): string {
    const params = new URLSearchParams();
    for (const endpointId of endpointIds) {
        params.append('endpoint_id', endpointId);
    }
    return `${FAL_PRICING_API_URL}?${params.toString()}`;
}

export async function fetchPricingBatchWithRetry(
    endpointIds: string[],
    deps: { upstreamFetch: typeof fetch },
    apiKey: string,
    maxRetries: number,
    sleep: (ms: number) => Promise<void>,
    options?: { deadlineMs?: number; nowMs?: () => number },
): Promise<FalPricingBatchOutcome> {
    const retries = sanitizePricingMaxRetries(maxRetries);
    const url = pricingBatchUrl(endpointIds);
    const headers = { Accept: 'application/json', ...byokMediaAuthHeader('fal', apiKey) };

    // ENC-1101: overall build deadline. Cumulative retry sleeps
    // (up to 4 retries x 60s Retry-After per batch, sequential
    // batches per worker) must not outrun the 540s function
    // timeout and get the instance force-killed mid-build; the
    // builder passes a deadline ~60s inside that timeout so the
    // build fails gracefully and releases its lock instead.
    // Undefined deadline = pre-deadline behavior (always sleep).
    const deadlineMs = options?.deadlineMs;
    const nowMs = options?.nowMs ?? Date.now;
    const sleepWouldExceedDeadline = (delayMs: number): boolean =>
        deadlineMs !== undefined && nowMs() + delayMs > deadlineMs;

    if (deadlineMs !== undefined && nowMs() >= deadlineMs) {
        const cause: FalPricingUpstreamCause = {
            status: 502,
            body: undefined,
            endpointIdCount: endpointIds.length,
        };
        return { kind: 'error', status: 502, cause };
    }

    for (let attempt = 0; attempt <= retries; attempt++) {
        let upstream: Response;
        try {
            upstream = await deps.upstreamFetch(url, {
                method: 'GET',
                headers,
                redirect: 'manual',
                signal: AbortSignal.timeout(PRICING_UPSTREAM_TIMEOUT_MS),
            });
        } catch (error) {
            // Retry any rejection (including DOMException timeouts
            // from AbortSignal.timeout) while attempts remain.
            if (attempt < retries) {
                const delayMs = retryDelayMs(attempt, null);
                if (sleepWouldExceedDeadline(delayMs)) {
                    return { kind: 'error', status: 502, cause: error };
                }
                await sleep(delayMs);
                continue;
            }
            return { kind: 'error', status: 502, cause: error };
        }

        if (upstream.status === 429 || upstream.status >= 500) {
            const retryAfter = upstream.headers.get('retry-after');
            if (attempt < retries) {
                const delayMs = retryDelayMs(attempt, retryAfter);
                if (!sleepWouldExceedDeadline(delayMs)) {
                    await cancelBodySafely(upstream);
                    await sleep(delayMs);
                    continue;
                }
                // Deadline: fall through to the shared terminal
                // upstream-error return below without sleeping.
            }
            // Retries exhausted: fall through to the shared terminal
            // upstream-error return below (429/5xx are also >= 300).
        }

        if (upstream.status < 200 || upstream.status >= 300) {
            const snippet = await readBoundedErrorSnippet(upstream, PRICING_ERROR_BODY_SNIPPET_MAX_CHARS);
            const cause: FalPricingUpstreamCause = {
                status: upstream.status,
                body: snippet,
                endpointIdCount: endpointIds.length,
            };
            return { kind: 'error', status: upstream.status, cause };
        }

        let payload: unknown;
        try {
            payload = await upstream.json();
        } catch (error) {
            // Retry any json() rejection while attempts remain.
            if (attempt < retries) {
                const delayMs = retryDelayMs(attempt, null);
                if (sleepWouldExceedDeadline(delayMs)) {
                    return { kind: 'error', status: 502, cause: error };
                }
                await sleep(delayMs);
                continue;
            }
            return { kind: 'error', status: 502, cause: error };
        }
        const entries = normalizeFalPricingPayload(payload);
        if (entries === undefined || (entries.size === 0 && pricingPayloadRowCount(payload) > 0)) {
            // Unrecognizable shape, or a batch whose rows all fail
            // parsing (e.g. the parser's field assumptions miss
            // Fal's actual payload): fail the batch with a cause
            // carrying a bounded payload snippet so the live shape
            // reaches the logs instead of surfacing later as a
            // cause-less empty build. A batch carrying no rows at
            // all stays ok below: those endpoints remain unpriced
            // per-model, and an all-empty build still fails in the
            // builder via priced === 0.
            const cause: FalPricingUpstreamCause = {
                status: upstream.status,
                body: pricingPayloadSnippet(payload),
                endpointIdCount: endpointIds.length,
            };
            return { kind: 'error', status: 502, cause };
        }
        return { kind: 'ok', entries };
    }
    return { kind: 'error', status: 502 };
}
