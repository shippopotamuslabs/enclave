/**
 * The inference proxy's dedicated service account (ENC-1038): the single
 * definition of this identity. inferenceProxy.ts runs as it, and
 * userKeyStore.ts grants it per-secret accessor bindings.
 */
export const INFERENCE_PROXY_SERVICE_ACCOUNT =
    'enclave-inference-proxy@enclave-497101.iam.gserviceaccount.com';

// Frozen error vocabulary for `inferenceProxy` (ENC-1145): every non-2xx body
// is exactly {error:{code,message}}, naming key path + failure kind where
// paths differ. Sibling endpoints (usageLedger, providedMedia/Search, relay)
// retain their existing contracts until separately migrated.
// allowance_exceeded (402) is emitted when the ENC-741 usage meter reserve fails.
// rate_limited (429) is shared by both key paths: the proxy's own limiter
// and an upstream 429 whose provider error code is rate_limited (ENC-1190).
export const INFERENCE_PROXY_ERROR_CODES = [
    'unauthenticated',
    'entitlement_required',
    'provided_key_not_provisioned',
    'rate_limited',
    'invalid_request',
    'provided_model_not_found',
    'byok_model_not_found',
    'byok_key_unreadable',
    'byok_key_rejected',
    'method_not_allowed',
    'provided_upstream_error',
    'byok_upstream_error',
    'internal',
    'allowance_exceeded',
    // BYOK branch (ENC-1161): vaulted credential not found / provider mismatch.
    'credential_not_found',
] as const;
export type InferenceProxyErrorCode = (typeof INFERENCE_PROXY_ERROR_CODES)[number];

export interface InferenceUsageEvent {
    uid: string;
    model: string;
    usage?: Record<string, unknown>;
    latencyMs: number;
    outcome: 'completed' | 'aborted';
}

export interface InferenceProxyRequestLike {
    method?: string;
    headers: { authorization?: string | string[] };
    body?: unknown;
    rawBody?: unknown;
}

export interface InferenceProxyResponseLike {
    status(code: number): InferenceProxyResponseLike;
    json(body: unknown): void;
    setHeader?(name: string, value: string): void;
    writeHead(status: number, headers: Record<string, string>): void;
    write(chunk: Uint8Array | string): boolean;
    end(): void;
    on(event: string, listener: (...args: unknown[]) => void): void;
    headersSent: boolean;
}

export function sendError(
    res: InferenceProxyResponseLike,
    status: number,
    code: InferenceProxyErrorCode,
    message: string,
): void {
    if (res.headersSent) {
        return;
    }
    res.status(status).json({ error: { code, message } });
}
