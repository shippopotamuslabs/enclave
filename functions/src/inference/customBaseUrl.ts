import type { LookupAddress, LookupOptions } from 'node:dns';
import { lookup } from 'node:dns/promises';
import { request as httpsRequest } from 'node:https';
import { isIP } from 'node:net';

export type CustomBaseUrlRejectionReason =
    | 'not_a_string'
    | 'empty'
    | 'too_long'
    | 'parse_error'
    | 'not_https'
    | 'embedded_credentials'
    | 'query_or_fragment'
    | 'invalid_port'
    | 'invalid_hostname'
    | 'blocked_hostname'
    | 'ip_literal'
    | 'invalid_path'
    | 'dns_resolution_failed'
    | 'dns_resolved_blocked_ip';

type StructuralValidation =
    | { ok: true; normalized: string }
    | { ok: false; reason: CustomBaseUrlRejectionReason };

const MAX_CUSTOM_BASE_URL_CHARS = 2048;

function reject(reason: CustomBaseUrlRejectionReason): StructuralValidation {
    return { ok: false, reason };
}

function ipv4Value(address: string): number | undefined {
    if (isIP(address) !== 4) {
        return undefined;
    }
    const parts = address.split('.');
    if (parts.length !== 4) {
        return undefined;
    }
    let value = 0;
    for (const part of parts) {
        const octet = Number(part);
        if (!Number.isInteger(octet) || octet < 0 || octet > 255) {
            return undefined;
        }
        value = value * 256 + octet;
    }
    return value;
}

function ipv4Octets(value: number): [number, number, number, number] {
    return [
        Math.floor(value / 2 ** 24) % 256,
        Math.floor(value / 2 ** 16) % 256,
        Math.floor(value / 2 ** 8) % 256,
        value % 256,
    ];
}

function isBlockedIpv4Address(address: string): boolean {
    const value = ipv4Value(address);
    if (value === undefined) {
        return true;
    }
    const [a, b, c] = ipv4Octets(value);
    return (
        a === 0 ||
        a === 10 ||
        (a === 100 && b >= 64 && b <= 127) ||
        a === 127 ||
        (a === 169 && b === 254) ||
        (a === 172 && b >= 16 && b <= 31) ||
        (a === 192 && b === 0 && c === 0) ||
        (a === 192 && b === 0 && c === 2) ||
        (a === 192 && b === 88 && c === 99) ||
        (a === 192 && b === 168) ||
        (a === 198 && b >= 18 && b <= 19) ||
        (a === 198 && b === 51 && c === 100) ||
        (a === 203 && b === 0 && c === 113) ||
        a >= 224
    );
}

function ipv6Groups(address: string): number[] | undefined {
    if (isIP(address) !== 6) {
        return undefined;
    }
    let text = address.toLowerCase();
    const lastColon = text.lastIndexOf(':');
    const tail = text.slice(lastColon + 1);
    if (tail.includes('.')) {
        const value = ipv4Value(tail);
        if (value === undefined) {
            return undefined;
        }
        const hi = Math.floor(value / 65536).toString(16);
        const lo = (value % 65536).toString(16);
        text = `${text.slice(0, lastColon + 1)}${hi}:${lo}`;
    }
    const halves = text.split('::');
    if (halves.length > 2) {
        return undefined;
    }
    const parseSide = (side: string): number[] | undefined => {
        if (side === '') {
            return [];
        }
        const groups = side.split(':').map((part) => Number.parseInt(part, 16));
        return groups.every((group) => group >= 0 && group <= 0xffff) ? groups : undefined;
    };
    const left = parseSide(halves[0]);
    if (left === undefined) {
        return undefined;
    }
    if (halves.length === 1) {
        return left.length === 8 ? left : undefined;
    }
    const right = parseSide(halves[1]);
    if (right === undefined || left.length + right.length > 7) {
        return undefined;
    }
    return [...left, ...Array(8 - left.length - right.length).fill(0), ...right];
}

function embeddedIpv4Blocked(groups: readonly number[], hiIndex: number): boolean {
    const value = groups[hiIndex] * 65536 + groups[hiIndex + 1];
    return isBlockedIpv4Address(
        ipv4Octets(value).join('.'),
    );
}

function isBlockedIpv6Address(address: string): boolean {
    const groups = ipv6Groups(address);
    if (!groups) {
        return true;
    }
    const [g0, g1, g2, g3, g4, g5] = groups;
    const allZero = groups.every((group) => group === 0);
    if (allZero || (groups.slice(0, 7).every((group) => group === 0) && groups[7] === 1)) {
        return true;
    }
    if ((g0 & 0xffc0) === 0xfe80) {
        return true;
    }
    if ((g0 & 0xfe00) === 0xfc00) {
        return true;
    }
    if ((g0 & 0xff00) === 0xff00) {
        return true;
    }
    if (g0 === 0x2001 && g1 === 0x0db8) {
        return true;
    }
    if (g0 === 0x0100 && g1 === 0 && g2 === 0 && g3 === 0) {
        return true;
    }
    if (g0 === 0x2001 && g1 === 0) {
        return true;
    }
    if (g0 === 0x0064 && g1 === 0xff9b && g2 === 0x0001) {
        return true;
    }
    if (g0 === 0 && g1 === 0 && g2 === 0 && g3 === 0 && g4 === 0 && g5 === 0xffff) {
        return embeddedIpv4Blocked(groups, 6);
    }
    if (g0 === 0 && g1 === 0 && g2 === 0 && g3 === 0 && g4 === 0 && g5 === 0) {
        return embeddedIpv4Blocked(groups, 6);
    }
    if (g0 === 0x0064 && g1 === 0xff9b && g2 === 0 && g3 === 0 && g4 === 0 && g5 === 0) {
        return embeddedIpv4Blocked(groups, 6);
    }
    if (g0 === 0x2002) {
        return embeddedIpv4Blocked(groups, 1);
    }
    return false;
}

export function isBlockedIpAddress(address: string): boolean {
    const bare = address.startsWith('[') && address.endsWith(']')
        ? address.slice(1, -1)
        : address;
    const family = isIP(bare);
    if (family === 4) {
        return isBlockedIpv4Address(bare);
    }
    if (family === 6) {
        return isBlockedIpv6Address(bare);
    }
    return true;
}

const BLOCKED_HOSTNAME_SUFFIXES = [
    '.localhost',
    '.local',
    '.internal',
    '.invalid',
    '.test',
    '.example',
] as const;

const HOSTNAME_PATTERN = /^[a-z0-9-]+(\.[a-z0-9-]+)+$/;
const NUMERIC_HOSTNAME_PATTERN = /^[0-9.]+$/;
const HEX_LABEL_PATTERN = /^0x[0-9a-f]+$/i;
const FORBIDDEN_RAW_CHARS = /[\s\\\u0000-\u001f\u007f]/;

function authorityOf(raw: string): string {
    const afterScheme = raw.slice(raw.indexOf('://') + 3);
    const end = afterScheme.search(/[/?#]/);
    return end === -1 ? afterScheme : afterScheme.slice(0, end);
}

function parseStructural(value: unknown): StructuralValidation {
    if (typeof value !== 'string') {
        return reject('not_a_string');
    }
    const raw = value.trim();
    if (raw.length === 0) {
        return reject('empty');
    }
    if (raw.length > MAX_CUSTOM_BASE_URL_CHARS) {
        return reject('too_long');
    }
    if (FORBIDDEN_RAW_CHARS.test(raw) || !raw.includes('://')) {
        return reject('parse_error');
    }
    let url: URL;
    try {
        url = new URL(raw);
    } catch {
        return reject('parse_error');
    }
    if (url.protocol !== 'https:') {
        return reject('not_https');
    }
    if (url.username !== '' || url.password !== '' || authorityOf(raw).includes('@')) {
        return reject('embedded_credentials');
    }
    if (url.search !== '' || url.hash !== '' || raw.includes('?') || raw.includes('#')) {
        return reject('query_or_fragment');
    }
    if (url.port !== '') {
        const port = Number(url.port);
        if (!Number.isInteger(port) || port < 1 || port > 65535) {
            return reject('invalid_port');
        }
    }
    const bracketed = authorityOf(raw).includes('[');
    const hostname = url.hostname.replace(/^\[(.*)\]$/, '$1').replace(/\.$/, '');
    if (hostname === '') {
        return reject('invalid_hostname');
    }
    if (
        bracketed ||
        isIP(hostname) !== 0 ||
        NUMERIC_HOSTNAME_PATTERN.test(hostname) ||
        hostname.split('.').some((label) => HEX_LABEL_PATTERN.test(label))
    ) {
        return reject('ip_literal');
    }
    if (
        hostname === 'localhost' ||
        BLOCKED_HOSTNAME_SUFFIXES.some((suffix) => hostname.endsWith(suffix))
    ) {
        return reject('blocked_hostname');
    }
    if (!HOSTNAME_PATTERN.test(hostname)) {
        return reject('invalid_hostname');
    }
    const pathname = url.pathname;
    const rawPath = raw.slice(raw.indexOf('://') + 3);
    const slashIndex = rawPath.indexOf('/');
    const rawPathOnly = slashIndex === -1 ? '' : rawPath.slice(slashIndex);
    if (
        pathname.includes('%') ||
        pathname.includes('//') ||
        rawPathOnly.split('/').some((segment) => segment === '.' || segment === '..') ||
        pathname.split('/').some((segment) => segment === '.' || segment === '..')
    ) {
        return reject('invalid_path');
    }
    const path = pathname.replace(/\/+$/, '');
    const portSuffix = url.port === '' ? '' : `:${url.port}`;
    return { ok: true, normalized: `https://${hostname}${portSuffix}${path}` };
}

export type CustomBaseUrlHostnameResolver = (hostname: string) => Promise<readonly string[]>;

async function lookupHostnameAddresses(
    hostname: string,
): Promise<readonly string[]> {
    const entries = await lookup(hostname, { all: true, verbatim: true });
    return entries.map((entry) => entry.address);
}

export const DEFAULT_CUSTOM_BASE_URL_DNS_TIMEOUT_MS = 5_000;

async function resolveWithTimeout(
    resolver: CustomBaseUrlHostnameResolver,
    hostname: string,
    timeoutMs: number,
): Promise<readonly string[]> {
    let timer: NodeJS.Timeout | undefined;
    try {
        return await Promise.race([
            resolver(hostname),
            new Promise<never>((_resolve, rejectPromise) => {
                timer = setTimeout(
                    () => rejectPromise(new Error('custom base URL DNS lookup timed out')),
                    timeoutMs,
                );
            }),
        ]);
    } finally {
        if (timer) {
            clearTimeout(timer);
        }
    }
}

export class CustomBaseUrl {
    protected readonly normalizedUrl: string;
    protected readonly resolvedAddresses: readonly string[] | undefined;

    protected constructor(
        normalizedUrl: string,
        resolvedAddresses: readonly string[] | undefined,
    ) {
        this.normalizedUrl = normalizedUrl;
        this.resolvedAddresses = resolvedAddresses;
    }

    get url(): string {
        return this.normalizedUrl;
    }

    get addresses(): readonly string[] | undefined {
        return this.resolvedAddresses;
    }

    static parse(value: unknown): CustomBaseUrl | undefined {
        const result = parseStructural(value);
        return result.ok ? new CustomBaseUrl(result.normalized, undefined) : undefined;
    }

    static async resolve(
        value: unknown,
        resolver: CustomBaseUrlHostnameResolver = lookupHostnameAddresses,
        timeoutMs: number = DEFAULT_CUSTOM_BASE_URL_DNS_TIMEOUT_MS,
    ): Promise<ResolvedCustomBaseUrl | undefined> {
        const parsed = CustomBaseUrl.parse(value);
        if (parsed === undefined) {
            return undefined;
        }
        const hostname = new URL(parsed.url).hostname;
        let addresses: readonly string[];
        try {
            addresses = await resolveWithTimeout(resolver, hostname, timeoutMs);
        } catch {
            return undefined;
        }
        if (
            addresses.length === 0 ||
            addresses.some((address) => isBlockedIpAddress(address))
        ) {
            return undefined;
        }
        return new ResolvedCustomBaseUrl(parsed.url, addresses);
    }
}

export class ResolvedCustomBaseUrl extends CustomBaseUrl {
    constructor(normalizedUrl: string, addresses: readonly string[]) {
        super(normalizedUrl, addresses);
    }

    override get addresses(): readonly string[] {
        return this.resolvedAddresses ?? [];
    }
}

function withManualRedirect(init: RequestInit): RequestInit {
    return { ...init, redirect: 'manual' };
}

export async function fetchWithManualRedirect(
    fetchFn: typeof fetch,
    url: string,
    init: RequestInit,
): Promise<Response> {
    return fetchFn(url, withManualRedirect(init));
}

export type PinnedLookup = (
    hostname: string,
    options: LookupOptions,
    callback: (
        err: NodeJS.ErrnoException | null,
        address: string | LookupAddress[],
        family?: number,
    ) => void,
) => void;

export function createPinnedLookup(addresses: readonly string[]): PinnedLookup {
    const entries: LookupAddress[] = addresses.map((address) => ({
        address,
        family: isIP(address),
    }));
    let next = 0;
    const pinned = ((
        _hostname: string,
        options: LookupOptions,
        callback: (
            err: NodeJS.ErrnoException | null,
            address: string | LookupAddress[],
            family?: number,
        ) => void,
    ) => {
        if (entries.length === 0 || entries.some((entry) => entry.family === 0)) {
            callback(new Error('pinned lookup: no validated addresses'), '');
            return;
        }
        if (options?.all) {
            callback(null, entries);
            return;
        }
        const entry = entries[next % entries.length];
        next += 1;
        callback(null, entry.address, entry.family);
    }) as PinnedLookup;
    return pinned;
}

export function buildPinnedHttpsRequestOptions(
    base: ResolvedCustomBaseUrl,
    pathSuffix: string,
    init: RequestInit,
): {
    hostname: string;
    port: number;
    path: string;
    method: string;
    headers: Record<string, string>;
    servername: string;
    lookup: PinnedLookup;
    agent: false;
} {
    const target = new URL(`${base.url}${pathSuffix}`);
    const headers = new Headers(init.headers);
    headers.set('host', target.host);
    return {
        hostname: target.hostname,
        port: target.port === '' ? 443 : Number(target.port),
        path: `${target.pathname}${target.search}`,
        method: init.method ?? 'GET',
        headers: Object.fromEntries(headers.entries()),
        servername: target.hostname,
        lookup: createPinnedLookup(base.addresses),
        agent: false,
    };
}

export type PinnedHttpsRequestFactory = typeof httpsRequest;

export function createPinnedHttpsFetch(
    requestFactory: PinnedHttpsRequestFactory = httpsRequest,
): (base: ResolvedCustomBaseUrl, pathSuffix: string, init: RequestInit) => Promise<Response> {
    return async (base, pathSuffix, init) => {
        if (base.addresses === undefined || base.addresses.length === 0) {
            throw new TypeError('fetchPinnedHttps: custom base URL has no resolved addresses');
        }
        if (init.signal?.aborted) {
            throw new Error('fetchPinnedHttps: aborted');
        }
        const body = init.body;
        if (
            body !== undefined &&
            body !== null &&
            typeof body !== 'string' &&
            !(body instanceof Uint8Array)
        ) {
            throw new TypeError('fetchPinnedHttps: unsupported body type');
        }
        return new Promise<Response>((resolvePromise, rejectPromise) => {
            let settled = false;
            let aborted = false;
            let request: ReturnType<PinnedHttpsRequestFactory> | undefined;
            const onAbort = (): void => {
                aborted = true;
                try {
                    request?.destroy(new Error('fetchPinnedHttps: aborted'));
                } catch {
                }
            };
            const removeAbortListener = (): void => {
                init.signal?.removeEventListener('abort', onAbort);
            };
            const fail = (error: unknown): void => {
                if (!settled) {
                    settled = true;
                    rejectPromise(error instanceof Error ? error : new Error(String(error)));
                }
                removeAbortListener();
            };
            init.signal?.addEventListener('abort', onAbort, { once: true });
            request = requestFactory(
                buildPinnedHttpsRequestOptions(base, pathSuffix, init),
                (response) => {
                    const status = response.statusCode ?? 502;
                    const responseHeaders = new Headers();
                    for (const [name, value] of Object.entries(response.headers)) {
                        if (value === undefined) {
                            continue;
                        }
                        if (Array.isArray(value)) {
                            for (const entry of value) {
                                responseHeaders.append(name, entry);
                            }
                        } else {
                            responseHeaders.set(name, value);
                        }
                    }
                    const nullBody =
                        status === 204 ||
                        status === 205 ||
                        status === 304 ||
                        init.method?.toUpperCase() === 'HEAD';
                    try {
                        if (nullBody) {
                            settled = true;
                            response.resume();
                            removeAbortListener();
                            resolvePromise(
                                new Response(null, {
                                    status,
                                    statusText: response.statusMessage ?? '',
                                    headers: responseHeaders,
                                }),
                            );
                            return;
                        }
                        const stream = new ReadableStream<Uint8Array>({
                            start(controller) {
                                response.on('data', (chunk: Buffer | string) => {
                                    try {
                                        controller.enqueue(
                                            Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk),
                                        );
                                    } catch {
                                        return;
                                    }
                                    if (
                                        controller.desiredSize !== null &&
                                        controller.desiredSize <= 0
                                    ) {
                                        response.pause();
                                    }
                                });
                                response.on('end', () => {
                                    removeAbortListener();
                                    try {
                                        controller.close();
                                    } catch {
                                    }
                                });
                                response.on('close', () => {
                                    removeAbortListener();
                                    try {
                                        controller.close();
                                    } catch {
                                    }
                                });
                                response.on('error', (error: Error) => {
                                    removeAbortListener();
                                    try {
                                        controller.error(error);
                                    } catch {
                                    }
                                });
                            },
                            pull() {
                                response.resume();
                            },
                            cancel(reason) {
                                response.destroy(
                                    reason instanceof Error ? reason : undefined,
                                );
                            },
                        });
                        settled = true;
                        resolvePromise(
                            new Response(stream, {
                                status,
                                statusText: response.statusMessage ?? '',
                                headers: responseHeaders,
                            }),
                        );
                    } catch (error) {
                        fail(error);
                    }
                },
            );
            request.on('error', (error: Error) => {
                fail(error);
            });
            if (aborted || init.signal?.aborted) {
                aborted = true;
                try {
                    request.destroy(new Error('fetchPinnedHttps: aborted'));
                } catch {
                }
                fail(new Error('fetchPinnedHttps: aborted'));
                return;
            }
            if (typeof body === 'string' || body instanceof Uint8Array) {
                request.write(body);
            }
            if (aborted) {
                fail(new Error('fetchPinnedHttps: aborted'));
                return;
            }
            request.end();
        });
    };
}

export const fetchPinnedHttps = createPinnedHttpsFetch();
