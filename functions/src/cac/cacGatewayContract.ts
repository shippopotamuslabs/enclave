// ENC-1030: frozen error vocabulary for the CAC gateway. Every non-2xx
// body is exactly {error:{code,message}}, mirroring the inference proxy
// contract. The request/response shapes and sendError live in
// security/httpProxyGuard.ts, shared by all Gen2 HTTP proxies; only the
// CAC error vocabulary is CAC-specific.
export const CAC_GATEWAY_ERROR_CODES = [
    'unauthenticated',
    'entitlement_required',
    'rate_limited',
    'invalid_request',
    'method_not_allowed',
    'not_found',
    'upstream_error',
    'internal',
] as const;
export type CacGatewayErrorCode = (typeof CAC_GATEWAY_ERROR_CODES)[number];
