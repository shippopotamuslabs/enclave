import { EventEmitter } from 'node:events';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import { HttpProxyRequestLike, HttpProxyResponseLike } from '../security/httpProxyGuard';
import {
    CacGatewayCallEvent,
    CacGatewayDeps,
    CacGatewaySecurityEvent,
    handleCacGatewayRequest,
} from './cacGateway';
import { AssertionKeyring } from './tenantAssertion';

/**
 * Shared harness for the CAC gateway suites (cacGateway.test.ts and
 * cacGatewayNegative.test.ts), mirroring inferenceTestFakes.ts: the
 * request/response fakes, the queued daemon fetch, and a parameterized
 * deps builder live here once, so a contract change is made in one
 * place instead of drifting between copies.
 */

export const GATEWAY_TEST_NOW_MS = 1_700_000_000_000;
export const GATEWAY_TEST_TOKEN = 'token-a';
export const GATEWAY_TEST_UID = 'user-a';
export const GATEWAY_TEST_DAEMON_URL = 'https://cac-daemon.example.test/mcp';
export const GATEWAY_TEST_DAEMON_BEARER = 'daemon-transport-bearer';
export const GATEWAY_TEST_KEYRING: AssertionKeyring = {
    current: { kid: 'k1', secret: 'test-assertion-secret' },
};

export class FakeRequest extends EventEmitter {
    method?: string = 'POST';
    headers: Record<string, string | string[] | undefined> = {
        authorization: `Bearer ${GATEWAY_TEST_TOKEN}`,
    };
    query?: Record<string, unknown>;
    url?: string;
    path?: string;
    body: unknown;
    rawBody?: unknown;

    constructor(overrides: Partial<FakeRequest> = {}) {
        super();
        Object.assign(this, overrides);
        if (overrides.headers) {
            this.headers = overrides.headers;
        }
        if (overrides.body !== undefined) {
            this.body = overrides.body;
        }
    }
}

export class FakeResponse extends EventEmitter {
    statusCode = 0;
    headersSent = false;
    jsonBody: unknown;
    writeHeadStatus = 0;
    writeHeadHeaders: Record<string, string> = {};
    chunks: Buffer[] = [];
    ended = false;

    status(code: number): this {
        this.statusCode = code;
        return this;
    }

    json(body: unknown): void {
        this.jsonBody = body;
        this.headersSent = true;
    }

    writeHead(status: number, headers: Record<string, string>): void {
        this.writeHeadStatus = status;
        this.writeHeadHeaders = headers;
        this.headersSent = true;
    }

    write(chunk: Uint8Array | string): boolean {
        this.chunks.push(Buffer.from(chunk as Uint8Array));
        this.headersSent = true;
        return true;
    }

    end(): void {
        this.ended = true;
        this.headersSent = true;
    }

    bodyText(): string {
        return Buffer.concat(this.chunks).toString('utf8');
    }

    errorBody(): { error: { code: string; message: string } } {
        return this.jsonBody as { error: { code: string; message: string } };
    }
}

export interface FetchCall {
    url: string;
    init: {
        method?: string;
        headers?: Record<string, string>;
        body?: string;
        signal?: AbortSignal;
    };
}

/** Queued-response stand-in for the daemon fetch; records every call. */
export class FakeDaemonFetch {
    readonly calls: FetchCall[] = [];
    private readonly queue: Array<() => Response> = [];

    push(response: Response): void {
        this.queue.push(() => response);
    }

    pushError(error: Error): void {
        this.queue.push(() => {
            throw error;
        });
    }

    readonly fetch: typeof fetch = async (input, init) => {
        const url = typeof input === 'string' ? input : (input as { url: string }).url;
        const callInit = (init ?? {}) as FetchCall['init'];
        this.calls.push({ url, init: callInit });
        const next = this.queue.shift();
        if (!next) {
            throw new Error('FakeDaemonFetch: no queued response');
        }
        return next();
    };
}

export function jsonResponse(status: number, body: unknown): Response {
    return new Response(JSON.stringify(body), {
        status,
        headers: { 'Content-Type': 'application/json' },
    });
}

export function codedError(code: string): Error {
    return Object.assign(new Error(code), { code });
}

export interface CacGatewayHarness {
    deps: CacGatewayDeps;
    daemonFetch: FakeDaemonFetch;
    callEvents: CacGatewayCallEvent[];
    securityEvents: CacGatewaySecurityEvent[];
}

export interface CacGatewayHarnessOptions {
    /** Defaults to accepting GATEWAY_TEST_TOKEN as GATEWAY_TEST_UID. */
    verifyIdToken?: CacGatewayDeps['verifyIdToken'];
    assertEntitled?: CacGatewayDeps['assertEntitled'];
    /**
     * Replaces the queued FakeDaemonFetch as the daemon transport (the
     * negative suite backs it with CacDaemonTestDouble instead). The
     * returned harness's daemonFetch then records nothing.
     */
    daemonFetchImpl?: typeof fetch;
    onCallLog?: CacGatewayDeps['onCallLog'];
}

export function makeCacGatewayHarness(options: CacGatewayHarnessOptions = {}): CacGatewayHarness {
    const daemonFetch = new FakeDaemonFetch();
    const callEvents: CacGatewayCallEvent[] = [];
    const securityEvents: CacGatewaySecurityEvent[] = [];
    let jtiCounter = 0;
    const deps: CacGatewayDeps = {
        verifyIdToken:
            options.verifyIdToken ??
            (async (token) => {
                if (token === GATEWAY_TEST_TOKEN) {
                    return { uid: GATEWAY_TEST_UID };
                }
                throw new Error('invalid token');
            }),
        assertEntitled: options.assertEntitled ?? (async () => undefined),
        rateLimiter: new InMemoryCallableRateLimiter(),
        assertionKeyring: () => GATEWAY_TEST_KEYRING,
        newJti: () => `jti-${++jtiCounter}`,
        daemon: {
            url: GATEWAY_TEST_DAEMON_URL,
            bearer: GATEWAY_TEST_DAEMON_BEARER,
            fetch: options.daemonFetchImpl ?? daemonFetch.fetch,
        },
        onCallLog:
            options.onCallLog ??
            ((event) => {
                callEvents.push(event);
            }),
        onSecurityEvent: (event) => {
            securityEvents.push(event);
        },
        nowMs: () => GATEWAY_TEST_NOW_MS,
    };
    return { deps, daemonFetch, callEvents, securityEvents };
}

export async function runCacGateway(
    req: FakeRequest,
    deps: CacGatewayDeps,
): Promise<FakeResponse> {
    const res = new FakeResponse();
    await handleCacGatewayRequest(
        req as unknown as HttpProxyRequestLike,
        res as unknown as HttpProxyResponseLike,
        deps,
    );
    return res;
}
