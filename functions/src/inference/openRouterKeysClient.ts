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

export interface OpenRouterKeyInfo {
    hash: string;
    limitUsd: number | undefined;
    usageUsd: number | undefined;
    limitRemainingUsd: number | undefined;
    disabled: boolean;
}

export interface OpenRouterManagementClient {
    createKey(params: { name: string; limitUsd: number }): Promise<{ rawKey: string; hash: string }>;
    getKey(hash: string): Promise<OpenRouterKeyInfo>;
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

function finiteNumber(value: unknown): number | undefined {
    return typeof value === 'number' && Number.isFinite(value) ? value : undefined;
}

function nonEmptyString(value: unknown): string | undefined {
    return typeof value === 'string' && value.length > 0 ? value : undefined;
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
            throw new Error('OpenRouter management request failed.');
        }
        if (!response.ok) {
            throw new Error(`OpenRouter management request failed (status ${response.status}).`);
        }
        if (init.method === 'DELETE') {
            return undefined;
        }
        try {
            return (await response.json()) as unknown;
        } catch {
            throw new Error('OpenRouter management request failed (invalid response).');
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
                throw new Error('OpenRouter management request failed (invalid response).');
            }
            return { rawKey, hash };
        },
        async getKey(hash) {
            const body = await request(`/keys/${encodeURIComponent(hash)}`, { method: 'GET' });
            const payload = keyPayload(body);
            if (!payload) {
                throw new Error('OpenRouter management request failed (invalid response).');
            }
            return {
                hash: nonEmptyString(payload.hash) ?? hash,
                limitUsd: finiteNumber(payload.limit),
                usageUsd: finiteNumber(payload.usage),
                limitRemainingUsd: finiteNumber(payload.limit_remaining),
                disabled: payload.disabled === true,
            };
        },
        async updateKey(hash, patch) {
            const body: Record<string, unknown> = {};
            if (patch.limitUsd !== undefined) {
                body.limit = patch.limitUsd;
                body.limit_reset = 'monthly';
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
