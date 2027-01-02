/**
 * Shared OpenRouter provider-slug validation (ENC-1077, ENC-1498): one
 * owner for the slug pattern, limits, and list sanitize core. Callers keep
 * their own error semantics — the proxy maps `{ok:false}` to its frozen
 * 400, the gateway boundary throws `invalid_request`.
 */
export const PROVIDER_SLUG_PATTERN = /^[a-z0-9]+([._-][a-z0-9]+)*(\/[a-z0-9]+([._-][a-z0-9]+)*)*$/i;
export const MAX_PROVIDER_SLUG_LENGTH = 64;
export const MAX_PROVIDER_SLUGS = 16;

export type SanitizeProviderSlugListResult =
    | { ok: true; value: string[] }
    | { ok: false };

export function sanitizeProviderSlugList(value: unknown): SanitizeProviderSlugListResult {
    if (!Array.isArray(value) || value.length === 0 || value.length > MAX_PROVIDER_SLUGS) {
        return { ok: false };
    }
    const seen = new Set<string>();
    const result: string[] = [];
    for (const item of value) {
        if (typeof item !== 'string') {
            return { ok: false };
        }
        const trimmed = item.trim();
        if (
            trimmed.length === 0 ||
            trimmed.length > MAX_PROVIDER_SLUG_LENGTH ||
            trimmed.includes('..') ||
            !PROVIDER_SLUG_PATTERN.test(trimmed)
        ) {
            return { ok: false };
        }
        const key = trimmed.toLowerCase();
        if (!seen.has(key)) {
            seen.add(key);
            result.push(trimmed);
        }
    }
    return { ok: true, value: result };
}
