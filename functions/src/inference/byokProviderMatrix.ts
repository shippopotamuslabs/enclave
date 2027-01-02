/**
 * ENC-1159: BYOK provider matrix for the vault and proxy.
 *
 * One row per vaultable provider: the canonical base URL the proxy
 * forwards to, the provider's normal auth-header shape, and the exact
 * POST paths the proxy will forward. Anything not listed here is
 * rejected before any credential is decrypted or any upstream call is
 * made. Providers mirror the Android `ApiProvider` enum; `fal` is
 * excluded here (media-only queue API, no chat surface — it joins as
 * a media row below, ENC-1164) and `zai` pins the public endpoint
 * (the coding-plan endpoint is a second base URL and joins later if
 * needed).
 */

export const BYOK_PROVIDER_IDS = [
    'openai',
    'anthropic',
    'google',
    'openrouter',
    'xai',
    'zai',
    'deepseek',
    'meta',
] as const;
export type ByokProviderId = (typeof BYOK_PROVIDER_IDS)[number];

export type ByokAuthHeaderKind = 'bearer' | 'x-api-key' | 'x-goog-api-key' | 'fal-key';

export interface ByokProviderSpec {
    /** Canonical upstream base URL (no trailing slash). */
    baseUrl: string;
    authHeader: ByokAuthHeaderKind;
    /** Exact allowlisted POST paths, relative to baseUrl. */
    exactPaths: readonly string[];
    /**
     * Allowlisted path prefixes for models-in-path APIs (Google
     * generateContent). A prefix match must still satisfy
     * `pathSuffixPattern` when present.
     */
    pathPrefixes: readonly string[];
    pathSuffixPattern?: RegExp;
    /** Extra fixed headers the provider requires on every call. */
    fixedHeaders?: Readonly<Record<string, string>>;
}

const CHAT_COMPLETIONS = '/chat/completions';

export const BYOK_PROVIDER_MATRIX: Record<ByokProviderId, ByokProviderSpec> = {
    openai: {
        baseUrl: 'https://api.openai.com/v1',
        authHeader: 'bearer',
        exactPaths: [CHAT_COMPLETIONS, '/embeddings', '/audio/speech', '/images/generations'],
        pathPrefixes: [],
    },
    anthropic: {
        baseUrl: 'https://api.anthropic.com/v1',
        authHeader: 'x-api-key',
        exactPaths: ['/messages', '/messages/count_tokens'],
        pathPrefixes: [],
        fixedHeaders: { 'anthropic-version': '2023-06-01' },
    },
    google: {
        baseUrl: 'https://generativelanguage.googleapis.com/v1beta',
        authHeader: 'x-goog-api-key',
        exactPaths: [],
        pathPrefixes: ['/models/'],
        pathSuffixPattern: /:(generateContent|streamGenerateContent)$/,
    },
    openrouter: {
        baseUrl: 'https://openrouter.ai/api/v1',
        authHeader: 'bearer',
        exactPaths: [CHAT_COMPLETIONS, '/embeddings'],
        pathPrefixes: [],
    },
    xai: {
        baseUrl: 'https://api.x.ai/v1',
        authHeader: 'bearer',
        exactPaths: [CHAT_COMPLETIONS, '/embeddings'],
        pathPrefixes: [],
    },
    zai: {
        baseUrl: 'https://api.z.ai/api/paas/v4',
        authHeader: 'bearer',
        exactPaths: [CHAT_COMPLETIONS],
        pathPrefixes: [],
    },
    deepseek: {
        baseUrl: 'https://api.deepseek.com',
        authHeader: 'bearer',
        exactPaths: [CHAT_COMPLETIONS],
        pathPrefixes: [],
    },
    // ENC-1163: Meta is vaultable for speech only. The relay unwraps a
    // `meta` credential in-process and speaks the realtime STT protocol
    // itself; the chat proxy allowlist stays empty so no chat path can
    // be forwarded with a meta key (chat matrix semantics unchanged).
    meta: {
        baseUrl: 'https://api.meta.ai/v1',
        authHeader: 'bearer',
        exactPaths: [],
        pathPrefixes: [],
    },
};

export function isByokProviderId(value: unknown): value is ByokProviderId {
    // Own-property check, not `in`: prototype keys ('constructor',
    // 'toString', ...) must not validate as providers.
    return (
        typeof value === 'string' &&
        Object.prototype.hasOwnProperty.call(BYOK_PROVIDER_MATRIX, value)
    );
}

/** Providers a custom base URL may be set on (ENC-1499). */
export const CUSTOM_BASE_URL_PROVIDER_IDS = ['openai', 'anthropic'] as const;
export type CustomBaseUrlProviderId = (typeof CUSTOM_BASE_URL_PROVIDER_IDS)[number];

export function supportsCustomBaseUrl(provider: unknown): provider is CustomBaseUrlProviderId {
    return (
        typeof provider === 'string' &&
        (CUSTOM_BASE_URL_PROVIDER_IDS as readonly string[]).includes(provider)
    );
}

/** OpenAI wire modes; stored only when explicitly set (ENC-1499). */
export const OPENAI_API_MODES = ['responses', 'chat_completions'] as const;
export type OpenAiApiMode = (typeof OPENAI_API_MODES)[number];

/** Unset mode means this default everywhere routing applies (ENC-1501). */
export const DEFAULT_OPENAI_API_MODE: OpenAiApiMode = 'responses';

export function isOpenAiApiMode(value: unknown): value is OpenAiApiMode {
    return (
        typeof value === 'string' &&
        (OPENAI_API_MODES as readonly string[]).includes(value)
    );
}

/** True only for `openai`, the sole provider an API mode may be set on. */
export function supportsOpenAiApiMode(provider: unknown): boolean {
    return provider === 'openai';
}

/** The mode routing must use: the stored value, else the default. */
export function effectiveOpenAiApiMode(mode: OpenAiApiMode | undefined): OpenAiApiMode {
    return mode ?? DEFAULT_OPENAI_API_MODE;
}

/**
 * True when `path` is on the provider's POST allowlist. Paths carrying a
 * query string, traversal segments, or backslashes never match: the
 * caller supplies a bare provider path and the proxy owns the URL join.
 */
export function isByokProxyPathAllowed(provider: ByokProviderId, path: string): boolean {
    const lowerPath = path.toLowerCase();
    if (
        lowerPath.includes('%2e') ||
        lowerPath.includes('%2f') ||
        lowerPath.includes('%5c') ||
        path.length === 0 ||
        !path.startsWith('/') ||
        path.includes('?') ||
        path.includes('#') ||
        path.includes('\\') ||
        path.includes('//') ||
        path.split('/').includes('..')
    ) {
        return false;
    }
    const spec = BYOK_PROVIDER_MATRIX[provider];
    if (spec.exactPaths.includes(path)) {
        return true;
    }
    return spec.pathPrefixes.some(
        (prefix) =>
            path.startsWith(prefix) &&
            path.length > prefix.length &&
            (spec.pathSuffixPattern?.test(path) ?? true),
    );
}

export function byokAuthHeader(
    provider: ByokProviderId,
    apiKey: string,
): Record<string, string> {
    return authHeaderForKind(BYOK_PROVIDER_MATRIX[provider].authHeader, apiKey);
}

function authHeaderForKind(kind: ByokAuthHeaderKind, apiKey: string): Record<string, string> {
    switch (kind) {
        case 'bearer':
            return { Authorization: `Bearer ${apiKey}` };
        case 'x-api-key':
            return { 'x-api-key': apiKey };
        case 'x-goog-api-key':
            return { 'x-goog-api-key': apiKey };
        case 'fal-key':
            // fal.ai queue/sync APIs authenticate with `Key <token>`.
            return { Authorization: `Key ${apiKey}` };
    }
}

/**
 * ENC-1162: search-provider rows. These join the vault (enrollment)
 * but are deliberately NOT chat providers: `BYOK_PROVIDER_MATRIX`,
 * `isByokProviderId`, and `isByokProxyPathAllowed` keep their chat-only
 * semantics, so the chat proxy (`byokProxy`) still rejects a search
 * provider id and a chat path allowlist is never loosened by a search
 * row. Search forwarding happens only inside the Provided search
 * functions, which pin each operation to exactly one row here.
 * `xai-x` is the X recent-search API (api.x.com), distinct from the
 * `xai` chat provider above.
 */
export const BYOK_SEARCH_PROVIDER_IDS = ['tavily', 'exa', 'xai-x'] as const;
export type ByokSearchProviderId = (typeof BYOK_SEARCH_PROVIDER_IDS)[number];

/** Every provider id the vault will enroll (chat + search + media + backup). */
export type ByokVaultProviderId =
    | ByokProviderId
    | ByokSearchProviderId
    | ByokMediaProviderId
    | ByokBackupProviderId;

export const BYOK_SEARCH_PROVIDER_MATRIX: Record<ByokSearchProviderId, ByokProviderSpec> = {
    tavily: {
        baseUrl: 'https://api.tavily.com',
        authHeader: 'bearer',
        exactPaths: ['/search', '/extract'],
        pathPrefixes: [],
    },
    exa: {
        baseUrl: 'https://api.exa.ai',
        authHeader: 'x-api-key',
        exactPaths: ['/search', '/contents'],
        pathPrefixes: [],
    },
    'xai-x': {
        baseUrl: 'https://api.x.com',
        authHeader: 'bearer',
        exactPaths: ['/2/tweets/search/recent'],
        pathPrefixes: [],
    },
};

export function isByokSearchProviderId(value: unknown): value is ByokSearchProviderId {
    return (
        typeof value === 'string' &&
        Object.prototype.hasOwnProperty.call(BYOK_SEARCH_PROVIDER_MATRIX, value)
    );
}

export function isByokVaultProviderId(value: unknown): value is ByokVaultProviderId {
    return (
        isByokProviderId(value) ||
        isByokSearchProviderId(value) ||
        isByokMediaProviderId(value) ||
        isByokBackupProviderId(value)
    );
}

export function byokSearchAuthHeader(
    provider: ByokSearchProviderId,
    apiKey: string,
): Record<string, string> {
    return authHeaderForKind(BYOK_SEARCH_PROVIDER_MATRIX[provider].authHeader, apiKey);
}

/**
 * ENC-1164: media-provider rows (image/video generation). Same
 * deliberate separation as the search rows: media ids join the vault
 * (enrollment) but are NOT chat providers — `BYOK_PROVIDER_MATRIX`,
 * `isByokProviderId`, and `isByokProxyPathAllowed` keep their
 * chat-only semantics, so the chat proxy still rejects a media
 * provider id. Media generation runs only inside the Provided media
 * functions (`providedMedia.ts`): each operation pins its provider
 * id, connection facts (base URL, auth header) come from this
 * matrix, and the provider's queue dialect (submit/poll/result/
 * cancel fields, trusted control-URL hosts, status vocabulary)
 * lives in that module's per-provider runner map. A future provider
 * (e.g. Higgsfield) joins as another row here plus a runner entry
 * and operation pin there, without touching chat/search. Paths are
 * not allowlisted here: the media functions validate the model id
 * shape and build the queue-submit URL themselves.
 */
export const BYOK_MEDIA_PROVIDER_IDS = ['fal'] as const;
export type ByokMediaProviderId = (typeof BYOK_MEDIA_PROVIDER_IDS)[number];

export interface ByokMediaProviderSpec {
    /** Canonical queue-submit base URL (no trailing slash). */
    baseUrl: string;
    authHeader: ByokAuthHeaderKind;
}

export const BYOK_MEDIA_PROVIDER_MATRIX: Record<ByokMediaProviderId, ByokMediaProviderSpec> = {
    fal: {
        baseUrl: 'https://queue.fal.run',
        authHeader: 'fal-key',
    },
};

export function isByokMediaProviderId(value: unknown): value is ByokMediaProviderId {
    return (
        typeof value === 'string' &&
        Object.prototype.hasOwnProperty.call(BYOK_MEDIA_PROVIDER_MATRIX, value)
    );
}

export function byokMediaAuthHeader(
    provider: ByokMediaProviderId,
    apiKey: string,
): Record<string, string> {
    return authHeaderForKind(BYOK_MEDIA_PROVIDER_MATRIX[provider].authHeader, apiKey);
}

/**
 * ENC-1100: backup-only rows. These join the vault (enrollment) but
 * have no upstream API: no base URL, no auth header, and no proxy
 * path. `cac` holds the user's CAC MCP password as a backup copy so
 * a fresh install can restore it into the device-local store exactly
 * once (see `byokCacCredentialRestore`); the CAC daemon itself is
 * reached through the gateway with the Firebase ID token, never with
 * this credential. Chat/search/media semantics are unchanged: the
 * chat proxy still rejects a backup id because `BYOK_PROVIDER_MATRIX`
 * has no row for it.
 */
export const BYOK_BACKUP_PROVIDER_IDS = ['cac'] as const;
export type ByokBackupProviderId = (typeof BYOK_BACKUP_PROVIDER_IDS)[number];

/** The CAC MCP password backup row (ENC-1100). */
export const BYOK_CAC_BACKUP_PROVIDER_ID: ByokBackupProviderId = 'cac';

export function isByokBackupProviderId(value: unknown): value is ByokBackupProviderId {
    return (
        typeof value === 'string' &&
        (BYOK_BACKUP_PROVIDER_IDS as readonly string[]).includes(value)
    );
}
