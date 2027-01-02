import type { LookupAddress, LookupOptions } from 'node:dns';
import { lookup } from 'node:dns/promises';
import { request as httpsRequest } from 'node:https';
import { isIP } from 'node:net';

/**
 * ENC-1499: shared SSRF-safe custom base URL policy for the BYOK vault
 * and model discovery, exported for the ENC-1500 gateway egress path.
 *
 * A custom base URL is a user-supplied upstream origin the server will
 * fetch with the user's own API key attached. The policy here is
 * fail-closed at two layers: structural validation of the URL itself
 * (HTTPS only, no embedded credentials, no query/fragment, no IP-literal
 * hosts at all, no private-use or reserved hostnames), then DNS
 * resolution where every resolved address must be a public IP (any
 * private/reserved/multicast answer rejects the whole URL). Resolution
 * is re-checked at fetch time because DNS answers change; a resolution
 * failure is a rejection, never a pass-through. The fetch itself is
 * pinned: it connects only to the validated addresses (custom DNS
 * `lookup`, round-robin) with TLS SNI and certificate verification
 * still bound to the original hostname, and redirects are never
 * followed. Provider capability policy (which providers may set a
 * custom URL or an API mode) lives in byokProviderMatrix.ts.
 *
 * Decisions: explicit ports are allowed (1-65535; port 0 rejected, the
 * default 443 is elided by normalization). Trailing slashes and one
 * trailing root dot on the host are stripped during normalization.
 * Percent-encoded path bytes are rejected: base URL paths must be plain
 * segments, so `%2f`/`%2e` smuggling cannot survive into a downstream
 * URL join. IPv6 embedded-IPv4 forms (mapped, compatible, NAT64
 * well-known, 6to4) are judged by the embedded IPv4 address; Teredo and
 * the local-use NAT64 prefix are rejected outright.
 */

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

export type CustomBaseUrlValidation =
    | { ok: true; normalized: string }
    | { ok: false; reason: CustomBaseUrlRejectionReason };

/** A resolved custom base URL plus the validated addresses to pin to. */
export interface ResolvedCustomBaseUrl {
    normalized: string;
    addresses: readonly string[];
}

export type ResolvedCustomBaseUrlValidation =
    | { ok: true; normalized: string; addresses: readonly string[] }
    | { ok: false; reason: CustomBaseUrlRejectionReason };

const MAX_CUSTOM_BASE_URL_CHARS = 2048;

function reject(reason: CustomBaseUrlRejectionReason): CustomBaseUrlValidation {
    return { ok: false, reason };
}

function rejectResolved(reason: CustomBaseUrlRejectionReason): ResolvedCustomBaseUrlValidation {
    return { ok: false, reason };
}

/** Parses a dotted-quad IPv4 host to its 32-bit value, else undefined. */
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

/**
 * True when an IPv4 address is non-public: loopback, private (RFC 1918),
 * carrier-grade NAT, link-local (incl. cloud metadata 169.254.169.254),
 * documentation/benchmarking ranges, multicast, or reserved space.
 */
function isBlockedIpv4Address(address: string): boolean {
    const value = ipv4Value(address);
    if (value === undefined) {
        return true;
    }
    const [a, b, c] = ipv4Octets(value);
    return (
        a === 0 || // 0.0.0.0/8 "this host on this network"
        a === 10 || // 10.0.0.0/8 private
        (a === 100 && b >= 64 && b <= 127) || // 100.64.0.0/10 CGNAT
        a === 127 || // loopback
        (a === 169 && b === 254) || // link-local, incl. cloud metadata
        (a === 172 && b >= 16 && b <= 31) || // 172.16.0.0/12 private
        (a === 192 && b === 0 && c === 0) || // 192.0.0.0/24 IETF special
        (a === 192 && b === 0 && c === 2) || // TEST-NET-1
        (a === 192 && b === 88 && c === 99) || // 6to4 relay anycast (deprecated)
        (a === 192 && b === 168) || // 192.168.0.0/16 private
        (a === 198 && b >= 18 && b <= 19) || // 198.18.0.0/15 benchmarking
        (a === 198 && b === 51 && c === 100) || // TEST-NET-2
        (a === 203 && b === 0 && c === 113) || // TEST-NET-3
        a >= 224 // 224.0.0.0/4 multicast and 240.0.0.0/4 reserved
    );
}

/** Expands an IPv6 literal (incl. an embedded IPv4 tail) to 8 groups. */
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

/**
 * True when an IPv6 address is non-public: unspecified, loopback,
 * link-local, unique-local, multicast, documentation, discard-only, or
 * an embedded-IPv4 form (mapped/compatible/NAT64/6to4) whose embedded
 * IPv4 address is blocked. Teredo (`2001::/32`) and local-use NAT64
 * (`64:ff9b:1::/48`) are blocked outright as tunneling mechanisms.
 */
function isBlockedIpv6Address(address: string): boolean {
    const groups = ipv6Groups(address);
    if (!groups) {
        return true;
    }
    const [g0, g1, g2, g3, g4, g5] = groups;
    const allZero = groups.every((group) => group === 0);
    if (allZero || (groups.slice(0, 7).every((group) => group === 0) && groups[7] === 1)) {
        return true; // :: unspecified, ::1 loopback
    }
    if ((g0 & 0xffc0) === 0xfe80) {
        return true; // fe80::/10 link-local
    }
    if ((g0 & 0xfe00) === 0xfc00) {
        return true; // fc00::/7 unique-local
    }
    if ((g0 & 0xff00) === 0xff00) {
        return true; // ff00::/8 multicast
    }
    if (g0 === 0x2001 && g1 === 0x0db8) {
        return true; // 2001:db8::/32 documentation
    }
    if (g0 === 0x0100 && g1 === 0 && g2 === 0 && g3 === 0) {
        return true; // 100::/64 discard-only
    }
    if (g0 === 0x2001 && g1 === 0) {
        return true; // 2001::/32 Teredo tunneling
    }
    if (g0 === 0x0064 && g1 === 0xff9b && g2 === 0x0001) {
        return true; // 64:ff9b:1::/48 local-use NAT64
    }
    // Embedded-IPv4 forms are judged by the embedded address: the low
    // 32 bits for mapped/compatible/NAT64, groups 1-2 for 6to4.
    if (g0 === 0 && g1 === 0 && g2 === 0 && g3 === 0 && g4 === 0 && g5 === 0xffff) {
        return embeddedIpv4Blocked(groups, 6); // ::ffff:0:0/96 mapped
    }
    if (g0 === 0 && g1 === 0 && g2 === 0 && g3 === 0 && g4 === 0 && g5 === 0) {
        return embeddedIpv4Blocked(groups, 6); // ::/96 compatible (excl. :: and ::1 above)
    }
    if (g0 === 0x0064 && g1 === 0xff9b && g2 === 0 && g3 === 0 && g4 === 0 && g5 === 0) {
        return embeddedIpv4Blocked(groups, 6); // 64:ff9b::/96 well-known NAT64
    }
    if (g0 === 0x2002) {
        return embeddedIpv4Blocked(groups, 1); // 2002::/16 6to4
    }
    return false;
}

/**
 * True when an IP literal (v4 or v6, bare or bracketed) must never be
 * fetched. Unparseable input is blocked: callers fail closed.
 */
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

/**
 * Structural validation and normalization of a custom base URL. No DNS
 * lookup happens here; pair with `resolveAndValidateCustomBaseUrl`
 * before any fetch or store. Normalization: scheme/host lowercased by
 * the URL parser, the default port elided, one trailing root dot on the
 * host removed, and trailing slashes stripped from the path (a root
 * path normalizes to the bare origin).
 */
export function validateCustomBaseUrl(value: unknown): CustomBaseUrlValidation {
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
    // IP literals are rejected outright, public or not. The URL parser
    // already folds obfuscated IPv4 forms (decimal, hex, octal) into
    // dotted-quad, so `isIP` on the parsed host catches those too; the
    // numeric/hex-label checks cover forms it leaves untouched.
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
    // The URL parser resolves dot segments away, so traversal must be
    // caught on the raw path before it normalizes into a different one.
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

/** The normalized custom base URL, or undefined when it is invalid. */
export function normalizeCustomBaseUrl(value: unknown): string | undefined {
    const result = validateCustomBaseUrl(value);
    return result.ok ? result.normalized : undefined;
}

/** Resolves a hostname to all of its IP addresses. Injectable for tests. */
export type CustomBaseUrlHostnameResolver = (hostname: string) => Promise<readonly string[]>;

/** Default resolver: every A/AAAA answer for the hostname, unfiltered. */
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

/**
 * Full egress check for a custom base URL: structural validation, then
 * DNS resolution (bounded by `timeoutMs`) where every resolved address
 * must be public. Any resolution failure (throw, timeout, or no
 * addresses) rejects: fail closed. On success the validated addresses
 * ride along so the fetch can pin to exactly this answer set.
 */
export async function resolveAndValidateCustomBaseUrl(
    value: unknown,
    resolver: CustomBaseUrlHostnameResolver = lookupHostnameAddresses,
    timeoutMs: number = DEFAULT_CUSTOM_BASE_URL_DNS_TIMEOUT_MS,
): Promise<ResolvedCustomBaseUrlValidation> {
    const structural = validateCustomBaseUrl(value);
    if (!structural.ok) {
        return structural;
    }
    const hostname = new URL(structural.normalized).hostname;
    let addresses: readonly string[];
    try {
        addresses = await resolveWithTimeout(resolver, hostname, timeoutMs);
    } catch {
        return rejectResolved('dns_resolution_failed');
    }
    if (addresses.length === 0) {
        return rejectResolved('dns_resolution_failed');
    }
    if (addresses.some((address) => isBlockedIpAddress(address))) {
        return rejectResolved('dns_resolved_blocked_ip');
    }
    return { ok: true, normalized: structural.normalized, addresses };
}

/**
 * The one resolve-or-nothing helper for enroll, update, and discovery:
 * the normalized URL plus its validated addresses, or undefined when
 * any check rejects. Fetch callers pin to `addresses`; store-only
 * callers use `normalized` alone.
 */
export async function resolveCustomBaseUrl(
    value: unknown,
    resolver?: CustomBaseUrlHostnameResolver,
    timeoutMs?: number,
): Promise<ResolvedCustomBaseUrl | undefined> {
    const result = await resolveAndValidateCustomBaseUrl(value, resolver, timeoutMs);
    return result.ok ? { normalized: result.normalized, addresses: result.addresses } : undefined;
}

function withManualRedirect(init: RequestInit): RequestInit {
    return { ...init, redirect: 'manual' };
}

/**
 * Fetches with redirects never followed: a 3xx response surfaces to the
 * caller as-is (callers treat it as an upstream error) and its
 * `Location` is never re-validated or fetched. This is the fetch seam
 * the ENC-1500 gateway inherits for custom-base-URL egress.
 */
export async function fetchWithManualRedirect(
    fetchFn: typeof fetch,
    url: string,
    init: RequestInit,
): Promise<Response> {
    return fetchFn(url, withManualRedirect(init));
}

/**
 * A DNS `lookup` that answers only from the validated address set, so
 * the connection cannot be rebound to an unvalidated answer between
 * the egress check and the connect (DNS-rebinding TOCTOU). Single
 * answers rotate round-robin across the set; `all` returns the set.
 * An empty or unparseable set errors instead of falling back to DNS.
 */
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

/**
 * HTTPS fetch pinned to previously validated addresses: connects only
 * to `addresses` (via `createPinnedLookup`) while TLS SNI, certificate
 * verification, and the `Host` header stay bound to the URL's original
 * hostname. Redirects are never followed (manual semantics): a 3xx
 * response is returned as-is for the caller to treat as an error.
 * Bodies must be a string or Uint8Array; anything else rejects.
 */
export async function fetchPinnedHttps(
    url: string,
    init: RequestInit,
    addresses: readonly string[],
): Promise<Response> {
    const target = new URL(url);
    if (target.protocol !== 'https:') {
        throw new TypeError('fetchPinnedHttps: only https URLs are pinned');
    }
    if (addresses.length === 0) {
        throw new TypeError('fetchPinnedHttps: at least one validated address is required');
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
    const headers = new Headers(init.headers);
    headers.set('host', target.host);
    return new Promise<Response>((resolvePromise, rejectPromise) => {
        const request = httpsRequest(
            {
                hostname: target.hostname,
                port: target.port === '' ? 443 : Number(target.port),
                path: `${target.pathname}${target.search}`,
                method: init.method ?? 'GET',
                headers: Object.fromEntries(headers.entries()),
                servername: target.hostname,
                lookup: createPinnedLookup(addresses),
            },
            (response) => {
                const chunks: Buffer[] = [];
                response.on('data', (chunk: Buffer | string) => {
                    chunks.push(Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk));
                });
                response.on('end', () => {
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
                        resolvePromise(
                            new Response(nullBody ? null : Buffer.concat(chunks), {
                                status,
                                statusText: response.statusMessage ?? '',
                                headers: responseHeaders,
                            }),
                        );
                    } catch (error) {
                        rejectPromise(error instanceof Error ? error : new Error(String(error)));
                    }
                });
                response.on('error', rejectPromise);
            },
        );
        request.on('error', rejectPromise);
        if (init.signal) {
            if (init.signal.aborted) {
                request.destroy(new Error('fetchPinnedHttps: aborted'));
            } else {
                init.signal.addEventListener(
                    'abort',
                    () => request.destroy(new Error('fetchPinnedHttps: aborted')),
                    { once: true },
                );
            }
        }
        if (typeof body === 'string' || body instanceof Uint8Array) {
            request.write(body);
        }
        request.end();
    });
}

