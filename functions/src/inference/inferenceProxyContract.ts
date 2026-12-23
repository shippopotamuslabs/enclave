/**
 * The inference proxy's dedicated service account (ENC-1038): the single
 * definition of this identity. inferenceProxy.ts runs as it, and
 * userKeyStore.ts grants it per-secret accessor bindings.
 */
export const INFERENCE_PROXY_SERVICE_ACCOUNT =
    'enclave-inference-proxy@enclave-497101.iam.gserviceaccount.com';

// Frozen error vocabulary: every non-2xx body is exactly {error:{code,message}}.
// allowance_exhausted (402) is emitted by the ENC-741 usage meter reserve.
export const INFERENCE_PROXY_ERROR_CODES = [
    'unauthenticated',
    'entitlement_required',
    'key_not_provisioned',
    'rate_limited',
    'invalid_request',
    'model_not_in_catalog',
    'method_not_allowed',
    'upstream_error',
    'internal',
    'allowance_exhausted',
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
