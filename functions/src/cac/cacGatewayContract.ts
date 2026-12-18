// ENC-1030: frozen error vocabulary for the CAC gateway. Every non-2xx
// body is exactly {error:{code,message}}, mirroring the inference proxy
// contract.
export const CAC_GATEWAY_ERROR_CODES = [
    'unauthenticated',
    'entitlement_required',
    'rate_limited',
    'invalid_request',
    'method_not_allowed',
    'upstream_error',
    'internal',
] as const;
export type CacGatewayErrorCode = (typeof CAC_GATEWAY_ERROR_CODES)[number];

export interface CacGatewayRequestLike {
    method?: string;
    headers: Record<string, string | string[] | undefined>;
    query?: Record<string, unknown>;
    body?: unknown;
    rawBody?: unknown;
}

export interface CacGatewayResponseLike {
    status(code: number): CacGatewayResponseLike;
    json(body: unknown): void;
    writeHead(status: number, headers: Record<string, string>): void;
    write(chunk: Uint8Array | string): boolean;
    end(): void;
    on(event: string, listener: (...args: unknown[]) => void): void;
    headersSent: boolean;
}

export function sendError(
    res: CacGatewayResponseLike,
    status: number,
    code: CacGatewayErrorCode,
    message: string,
): void {
    if (res.headersSent) {
        return;
    }
    res.status(status).json({ error: { code, message } });
}
