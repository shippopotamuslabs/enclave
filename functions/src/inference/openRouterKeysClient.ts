/**
 * ENC-980: OpenRouter Management API client for per-user inference keys.
 *
 * Verified against live OpenRouter docs on 2026-12-17:
 * - https://openrouter.ai/docs/guides/overview/auth/management-api-keys
 * - https://openrouter.ai/docs/api/api-reference/api-keys/create-a-new-api-key.md
 *
 * POST /api/v1/keys accepts { name, limit, limit_reset } where limit_reset is
 * one of 'daily' | 'weekly' | 'monthly' | null. The create (201) response is
 * { data: { hash, limit, limit_remaining, usage, disabled, ... }, key } where
 * `key` is the plaintext key shown only once. GET/PATCH/DELETE address a key
 * by its hash at /api/v1/keys/{hash}; key payloads carry hash, limit, usage,
 * limit_remaining, disabled, and limit_reset.
 *
 * Fail closed: any missing raw key/hash on create, non-2xx status, or network
 * error throws a generic Error carrying only a status code — never the
 * management key or the upstream response body.
 */

export class OpenRouterManagementError extends Error {
    readonly status?: number;

    constructor(message: string, status?: number) {
        super(message);
        this.name = 'OpenRouterManagementError';
        this.status = status;
    }
}

/** HTTP status carried by an OpenRouterManagementError, else undefined. */
export function managementErrorStatus(error: unknown): number | undefined {
    return error instanceof OpenRouterManagementError ? error.status : undefined;
}

export interface OpenRouterKeyInfo {
    hash: string;
    name?: string;
    /** Key spend limit in dollars as returned upstream; null when unlimited. */
    limitUsd: number | null;
    /** Lifetime upstream usage total, in integer micro-USD (1 USD = 1_000_000). */
    usageMicroUsd: number;
    /** Current UTC calendar-month upstream usage, in integer micro-USD. */
    usageMonthlyMicroUsd: number;
    disabled: boolean;
    createdAtMillis?: number;
}

export interface OpenRouterKeySummary {
    hash: string;
    name?: string;
    createdAtMillis?: number;
}

export interface OpenRouterManagementClient {
    createKey(params: { name: string; limitUsd: number }): Promise<{ rawKey: string; hash: string }>;
    getKeyInfo(hash: string): Promise<OpenRouterKeyInfo>;
    listKeys(): Promise<OpenRouterKeySummary[]>;
    updateKey(hash: string, patch: { limitUsd?: number; disabled?: boolean }): Promise<void>;
    deleteKey(hash: string): Promise<void>;
}

const DEFAULT_OPENROUTER_BASE_URL = 'https://openrouter.ai/api/v1';
const OPENROUTER_REQUEST_TIMEOUT_MS = 15_000;

function asRecord(value: unknown): Record<string, unknown> | undefined {
    return value !== null && typeof value === 'object' && !Array.isArray(value)
        ? (value as Record<string, unknown>)
        : undefined;
}

function nonEmptyString(value: unknown): string | undefined {
    return typeof value === 'string' && value.length > 0 ? value : undefined;
}

function invalidResponseError(): OpenRouterManagementError {
    return new OpenRouterManagementError(
        'OpenRouter management request failed (invalid response).',
        502,
    );
}

/** Dollars-as-number from OpenRouter to integer micro-USD; throws on invalid money data. */
function dollarsToMicroUsd(value: unknown): number {
    if (typeof value !== 'number' || !Number.isFinite(value) || value < 0) {
        throw invalidResponseError();
    }
    return Math.round(value * 1_000_000);
}

function parseCreatedAtMillis(record: Record<string, unknown>): number | undefined {
    const raw = record.created_at;
    if (typeof raw !== 'string') {
        return undefined;
    }
    const parsed = Date.parse(raw);
    return Number.isFinite(parsed) ? parsed : undefined;
}

function parseKeySummary(record: Record<string, unknown>): OpenRouterKeySummary {
    const hash = nonEmptyString(record.hash);
    if (!hash) {
        throw invalidResponseError();
    }
    const summary: OpenRouterKeySummary = { hash };
    const name = nonEmptyString(record.name);
    if (name !== undefined) {
        summary.name = name;
    }
    const createdAtMillis = parseCreatedAtMillis(record);
    if (createdAtMillis !== undefined) {
        summary.createdAtMillis = createdAtMillis;
    }
    return summary;
}

/** Unwraps a `{ data: {...} }` envelope when present, else uses the body itself. */
function keyPayload(body: unknown): Record<string, unknown> | undefined {
    const record = asRecord(body);
    if (!record) {
        return undefined;
    }
    return asRecord(record.data) ?? record;
}

export function createOpenRouterManagementClient(deps: {
    managementApiKey: string;
    fetchFn?: typeof fetch;
    baseUrl?: string;
}): OpenRouterManagementClient {
    const fetchFn = deps.fetchFn ?? fetch;
    const baseUrl = (deps.baseUrl ?? DEFAULT_OPENROUTER_BASE_URL).replace(/\/+$/, '');

    async function request(path: string, init: { method: string; body?: Record<string, unknown> }): Promise<unknown> {
        let response: Response;
        try {
            response = await fetchFn(`${baseUrl}${path}`, {
                method: init.method,
                headers: {
                    Authorization: `Bearer ${deps.managementApiKey}`,
                    'Content-Type': 'application/json',
                },
                ...(init.body !== undefined ? { body: JSON.stringify(init.body) } : {}),
                signal: AbortSignal.timeout(OPENROUTER_REQUEST_TIMEOUT_MS),
            });
        } catch {
            throw new OpenRouterManagementError('OpenRouter management request failed.');
        }
        if (!response.ok) {
            throw new OpenRouterManagementError(
                `OpenRouter management request failed (status ${response.status}).`,
                response.status,
            );
        }
        if (init.method === 'DELETE') {
            return undefined;
        }
        try {
            return (await response.json()) as unknown;
        } catch {
            throw new OpenRouterManagementError('OpenRouter management request failed (invalid response).');
        }
    }

    return {
        async createKey(params) {
            const body = await request('/keys', {
                method: 'POST',
                body: { name: params.name, limit: params.limitUsd, limit_reset: 'monthly' },
            });
            const record = asRecord(body);
            const rawKey = nonEmptyString(record?.key);
            const hash = nonEmptyString(keyPayload(body)?.hash);
            if (!rawKey || !hash) {
                throw new OpenRouterManagementError('OpenRouter management request failed (invalid response).');
            }
            return { rawKey, hash };
        },
        async getKeyInfo(hash) {
            const body = await request(`/keys/${encodeURIComponent(hash)}`, { method: 'GET' });
            const record = keyPayload(body);
            if (!record) {
                throw invalidResponseError();
            }
            const summary = parseKeySummary(record);
            // Money fields fail closed: missing/invalid limit or usage throws
            // rather than guessing (limit may legitimately be null = unlimited).
            let limitUsd: number | null;
            if (record.limit === null) {
                limitUsd = null;
            } else if (typeof record.limit === 'number') {
                dollarsToMicroUsd(record.limit);
                limitUsd = record.limit;
            } else {
                throw invalidResponseError();
            }
            if (typeof record.disabled !== 'boolean') {
                throw invalidResponseError();
            }
            const info: OpenRouterKeyInfo = {
                hash: summary.hash,
                limitUsd,
                usageMicroUsd: dollarsToMicroUsd(record.usage),
                usageMonthlyMicroUsd: dollarsToMicroUsd(record.usage_monthly),
                disabled: record.disabled,
            };
            if (summary.name !== undefined) {
                info.name = summary.name;
            }
            if (summary.createdAtMillis !== undefined) {
                info.createdAtMillis = summary.createdAtMillis;
            }
            return info;
        },
        async listKeys() {
            // GET /keys paginates via `offset` (max 10000) and excludes
            // disabled keys unless include_disabled=true; the sweep needs
            // disabled orphans too. Stop on an empty page, a page with no
            // previously-unseen hashes, or when offset exceeds 10000.
            const collected: OpenRouterKeySummary[] = [];
            const seenHashes = new Set<string>();
            let offset = 0;
            for (;;) {
                const body = await request(
                    `/keys?include_disabled=true&offset=${offset}`,
                    { method: 'GET' },
                );
                const record = asRecord(body);
                const items = Array.isArray(record?.data)
                    ? record.data
                    : Array.isArray(body)
                      ? body
                      : undefined;
                if (!items) {
                    throw invalidResponseError();
                }
                const page = items.map((item) => {
                    const itemRecord = asRecord(item);
                    if (!itemRecord) {
                        throw invalidResponseError();
                    }
                    return parseKeySummary(itemRecord);
                });
                if (page.length === 0) {
                    break;
                }
                const unseen = page.filter((summary) => !seenHashes.has(summary.hash));
                if (unseen.length === 0) {
                    break;
                }
                for (const summary of unseen) {
                    seenHashes.add(summary.hash);
                }
                collected.push(...unseen);
                offset += page.length;
                if (offset > 10000) {
                    break;
                }
            }
            return collected;
        },
        async updateKey(hash, patch) {
            // Send ONLY the provided fields: re-sending limit_reset on every
            // patch would silently re-pin the reset cadence; the monthly
            // reset is set once at mint time in createKey.
            const body: Record<string, unknown> = {};
            if (patch.limitUsd !== undefined) {
                body.limit = patch.limitUsd;
            }
            if (patch.disabled !== undefined) {
                body.disabled = patch.disabled;
            }
            await request(`/keys/${encodeURIComponent(hash)}`, { method: 'PATCH', body });
        },
        async deleteKey(hash) {
            await request(`/keys/${encodeURIComponent(hash)}`, { method: 'DELETE' });
        },
    };
}
