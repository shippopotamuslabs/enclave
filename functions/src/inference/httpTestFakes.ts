import { EventEmitter } from 'node:events';

/**
 * Shared HTTP test fakes (ENC-1500): request/response/fetch doubles for
 * the gateway and adapter suites. The proxy suites keep their local
 * fakes; their `FakeResponse` adds proxy-specific helpers
 * (`expectNoRawKey`, a write hook) that do not migrate mechanically.
 */

export const FAKE_HTTP_TOKEN = 'valid-' + 'token';
export const FAKE_HTTP_AUTH_HEADER = 'Bearer ' + FAKE_HTTP_TOKEN;

export class FakeRequest extends EventEmitter {
    method?: string = 'POST';
    headers: { authorization?: string } = { authorization: FAKE_HTTP_AUTH_HEADER };
    body: unknown;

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
    headers: Record<string, string> = {};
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

    setHeader(name: string, value: string): void {
        this.headers[name] = value;
    }

    writeHead(status: number, headers: Record<string, string> = {}): void {
        this.writeHeadStatus = status;
        this.writeHeadHeaders = headers;
        this.headersSent = true;
    }

    writeHook: ((chunk: Uint8Array | string) => boolean) | undefined;

    write(chunk: Uint8Array | string): boolean {
        this.chunks.push(Buffer.from(chunk as Uint8Array));
        this.headersSent = true;
        return this.writeHook ? this.writeHook(chunk) : true;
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

    /** Parses the SSE `data:` payloads written to this response, in order. */
    parseEvents(): Record<string, unknown>[] {
        return this.bodyText()
            .split('\n\n')
            .filter((block) => block.length > 0)
            .map((block) => {
                const line = block.split('\n').find((entry) => entry.startsWith('data:'));
                return JSON.parse(line!.slice('data:'.length)) as Record<string, unknown>;
            });
    }
}

export interface FetchCall {
    url: string;
    init: {
        method?: string;
        headers?: Record<string, string>;
        body?: string;
        signal?: AbortSignal;
        redirect?: string;
    };
}

export class FakeFetch {
    readonly calls: FetchCall[] = [];
    private readonly queue: Array<(init: FetchCall['init']) => Response>;

    constructor(responses: Response[] = []) {
        this.queue = responses.map((response) => () => response);
    }

    push(factory: (init: FetchCall['init']) => Response): void {
        this.queue.push(factory);
    }

    readonly fetch: typeof fetch = async (input, init) => {
        const url = typeof input === 'string' ? input : (input as { url: string }).url;
        const callInit = (init ?? {}) as FetchCall['init'];
        this.calls.push({ url, init: callInit });
        const next = this.queue.shift();
        if (!next) {
            throw new Error('FakeFetch: no queued response');
        }
        return next(callInit);
    };
}

export function sseResponse(payloads: unknown[]): Response {
    const text = payloads
        .map((payload) => `data: ${typeof payload === 'string' ? payload : JSON.stringify(payload)}\n\n`)
        .join('');
    return new Response(text, {
        status: 200,
        headers: { 'Content-Type': 'text/event-stream' },
    });
}

export function jsonResponse(status: number, body: unknown): Response {
    return new Response(JSON.stringify(body), {
        status,
        headers: { 'Content-Type': 'application/json' },
    });
}
