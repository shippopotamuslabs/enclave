import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import { Readable } from 'node:stream';
import 'mocha';
import {
    buildPinnedHttpsRequestOptions,
    createPinnedHttpsFetch,
    createPinnedLookup,
    CustomBaseUrl,
    CustomBaseUrlHostnameResolver,
    fetchPinnedHttps,
    fetchWithManualRedirect,
    isBlockedIpAddress,
    PinnedHttpsRequestFactory,
    ResolvedCustomBaseUrl,
} from './customBaseUrl';

const PUBLIC_RESOLVER: CustomBaseUrlHostnameResolver = async () => ['93.184.216.34'];

describe('CustomBaseUrl.parse normalization', () => {
    it('strips a trailing slash from the path', () => {
        expect(CustomBaseUrl.parse('https://proxy.example.com/v1/')?.url).to.equal(
            'https://proxy.example.com/v1',
        );
    });

    it('normalizes a root path to the bare origin', () => {
        expect(CustomBaseUrl.parse('https://proxy.example.com/')?.url).to.equal(
            'https://proxy.example.com',
        );
        expect(CustomBaseUrl.parse('https://proxy.example.com')?.url).to.equal(
            'https://proxy.example.com',
        );
    });

    it('trims outer whitespace and lowercases scheme and host', () => {
        expect(CustomBaseUrl.parse('  HTTPS://PROXY.Example.COM/V1  ')?.url).to.equal(
            'https://proxy.example.com/V1',
        );
    });

    it('elides the default port and keeps an explicit non-default port', () => {
        expect(CustomBaseUrl.parse('https://proxy.example.com:443/v1')?.url).to.equal(
            'https://proxy.example.com/v1',
        );
        expect(CustomBaseUrl.parse('https://proxy.example.com:8443/v1')?.url).to.equal(
            'https://proxy.example.com:8443/v1',
        );
    });

    it('strips one trailing root dot from the host', () => {
        expect(CustomBaseUrl.parse('https://proxy.example.com./v1')?.url).to.equal(
            'https://proxy.example.com/v1',
        );
    });

    it('accepts a multi-segment path', () => {
        expect(CustomBaseUrl.parse('https://proxy.example.com/api/paas/v4')?.url).to.equal(
            'https://proxy.example.com/api/paas/v4',
        );
    });
});

describe('CustomBaseUrl.parse rejections', () => {
    const cases: Array<[string, unknown]> = [
        ['http scheme', 'http://proxy.example.com/v1'],
        ['ws scheme', 'ws://proxy.example.com/v1'],
        ['missing scheme', 'proxy.example.com/v1'],
        ['scheme-relative', '//proxy.example.com/v1'],
        ['embedded credentials', 'https://user:pass@proxy.example.com/v1'],
        ['embedded username only', 'https://user@proxy.example.com/v1'],
        ['query string', 'https://proxy.example.com/v1?api-version=1'],
        ['empty query marker', 'https://proxy.example.com/v1?'],
        ['fragment', 'https://proxy.example.com/v1#frag'],
        ['empty value', ''],
        ['blank value', '   '],
        ['non-string number', 42],
        ['non-string null', null],
        ['non-string undefined', undefined],
        ['non-string object', {}],
        ['port zero', 'https://proxy.example.com:0/v1'],
        ['port out of range', 'https://proxy.example.com:99999/v1'],
        ['backslash path', 'https://proxy.example.com\\v1'],
        ['double slash in path', 'https://proxy.example.com//v1'],
        ['percent-encoded slash', 'https://proxy.example.com/%2fetc'],
        ['percent-encoded byte', 'https://proxy.example.com/%76%31'],
        ['dot-dot segment', 'https://proxy.example.com/v1/../admin'],
        ['underscore in host', 'https://my_host.example.com/v1'],
        ['single-label host', 'https://intranet/v1'],
        ['internal whitespace', 'https://proxy.example.com/v 1'],
    ];

    for (const [name, value] of cases) {
        it(`rejects ${name}`, () => {
            expect(CustomBaseUrl.parse(value), JSON.stringify(value)).to.equal(undefined);
        });
    }

    it('rejects every IP-literal host form, public or not', () => {
        const literals = [
            'https://93.184.216.34/v1',
            'https://169.254.169.254/latest/meta-data',
            'https://127.0.0.1/v1',
            'https://0.0.0.0/v1',
            'https://10.0.0.5/v1',
            'https://192.168.1.1/v1',
            'https://2130706433/v1',
            'https://0x7f000001/v1',
            'https://0177.0.0.1/v1',
            'https://[::1]/v1',
            'https://[2606:4700:4700::1111]/v1',
            'https://[::ffff:127.0.0.1]/v1',
        ];
        for (const value of literals) {
            expect(CustomBaseUrl.parse(value), value).to.equal(undefined);
        }
    });

    it('rejects localhost and private-use hostname suffixes', () => {
        for (const host of [
            'localhost',
            'api.localhost',
            'printer.local',
            'service.internal',
            'host.invalid',
            'host.test',
            'host.example',
        ]) {
            expect(CustomBaseUrl.parse(`https://${host}/v1`), host).to.equal(undefined);
        }
    });

    it('rejects the headline invalid forms', () => {
        expect(CustomBaseUrl.parse('http://proxy.example.com/v1')).to.equal(undefined);
        expect(CustomBaseUrl.parse('https://u:p@proxy.example.com/v1')).to.equal(undefined);
        expect(CustomBaseUrl.parse('https://proxy.example.com/v1?x=1')).to.equal(undefined);
    });
});

describe('isBlockedIpAddress IPv4 ranges', () => {
    const blocked = [
        '0.1.2.3',
        '10.0.0.1',
        '10.255.255.255',
        '100.64.0.1',
        '100.127.255.255',
        '127.0.0.1',
        '127.255.0.1',
        '169.254.169.254',
        '172.16.0.1',
        '172.31.255.255',
        '192.0.0.1',
        '192.0.2.1',
        '192.88.99.1',
        '192.168.1.1',
        '198.18.0.1',
        '198.19.255.255',
        '198.51.100.1',
        '203.0.113.1',
        '224.0.0.1',
        '239.255.255.255',
        '240.0.0.1',
        '255.255.255.255',
    ];
    for (const address of blocked) {
        it(`blocks ${address}`, () => {
            expect(isBlockedIpAddress(address)).to.equal(true);
        });
    }

    const allowed = [
        '8.8.8.8',
        '93.184.216.34',
        '100.128.0.1',
        '100.63.255.255',
        '172.32.0.1',
        '172.15.0.1',
        '192.0.1.1',
        '198.20.0.1',
        '11.0.0.1',
        '169.253.0.1',
    ];
    for (const address of allowed) {
        it(`allows public ${address}`, () => {
            expect(isBlockedIpAddress(address)).to.equal(false);
        });
    }
});

describe('isBlockedIpAddress IPv6 ranges', () => {
    const blocked = [
        '::1',
        '::',
        'fe80::1',
        'febf::1',
        'fc00::1',
        'fd00::1',
        'fdaa:1234::1',
        'ff02::1',
        '2001:db8::1',
        '::ffff:127.0.0.1',
        '::ffff:7f00:1',
        '::ffff:0a00:0001',
        '::127.0.0.1',
        '64:ff9b::a00:1',
        '64:ff9b:1::1',
        '100::1',
        '2002:0a00:0001::1',
        '2001::1',
        '[::1]',
        'not-an-ip',
        '',
    ];
    for (const address of blocked) {
        it(`blocks ${address}`, () => {
            expect(isBlockedIpAddress(address)).to.equal(true);
        });
    }

    const allowed = [
        '2606:4700:4700::1111',
        '2001:4860:4860::8888',
        '::ffff:8.8.8.8',
        '::8.8.8.8',
        '64:ff9b::808:808',
        '2002:0808:0808::1',
    ];
    for (const address of allowed) {
        it(`allows public ${address}`, () => {
            expect(isBlockedIpAddress(address)).to.equal(false);
        });
    }
});

describe('CustomBaseUrl.resolve', () => {
    it('passes when every resolved address is public', async () => {
        const result = await CustomBaseUrl.resolve(
            'https://proxy.example.com/v1/',
            PUBLIC_RESOLVER,
        );
        expect(result?.url).to.equal('https://proxy.example.com/v1');
        expect(result?.addresses).to.deep.equal(['93.184.216.34']);
    });

    it('passes the DNS hostname to the resolver', async () => {
        let seen: string | undefined;
        await CustomBaseUrl.resolve('https://proxy.example.com:8443/v1', async (host) => {
            seen = host;
            return ['93.184.216.34'];
        });
        expect(seen).to.equal('proxy.example.com');
    });

    it('rejects when any resolved address is private', async () => {
        const result = await CustomBaseUrl.resolve(
            'https://proxy.example.com/v1',
            async () => ['93.184.216.34', '10.0.0.5'],
        );
        expect(result).to.equal(undefined);
    });

    it('rejects loopback and link-local v6 answers', async () => {
        for (const addresses of [['::1'], ['fe80::1'], ['::ffff:7f00:1']]) {
            const result = await CustomBaseUrl.resolve(
                'https://proxy.example.com/v1',
                async () => addresses,
            );
            expect(result, JSON.stringify(addresses)).to.equal(undefined);
        }
    });

    it('fails closed when resolution throws', async () => {
        const result = await CustomBaseUrl.resolve(
            'https://proxy.example.com/v1',
            async () => {
                throw new Error('ENOTFOUND');
            },
        );
        expect(result).to.equal(undefined);
    });

    it('fails closed when resolution returns no addresses', async () => {
        const result = await CustomBaseUrl.resolve(
            'https://proxy.example.com/v1',
            async () => [],
        );
        expect(result).to.equal(undefined);
    });

    it('never calls the resolver for a structurally invalid URL', async () => {
        let calls = 0;
        const result = await CustomBaseUrl.resolve(
            'http://proxy.example.com/v1',
            async () => {
                calls += 1;
                return ['93.184.216.34'];
            },
        );
        expect(result).to.equal(undefined);
        expect(calls).to.equal(0);
    });

    it('fails closed when resolution exceeds the timeout', async () => {
        const neverResolves: CustomBaseUrlHostnameResolver = () =>
            new Promise<readonly string[]>(() => undefined);
        const result = await CustomBaseUrl.resolve(
            'https://proxy.example.com/v1',
            neverResolves,
            20,
        );
        expect(result).to.equal(undefined);
    });
});

describe('manual-redirect fetch helper', () => {
    it('fetchWithManualRedirect passes manual redirect to the fetch fn', async () => {
        let seenRedirect: string | undefined;
        const fakeFetch = (async (_url: unknown, init?: RequestInit) => {
            seenRedirect = init?.redirect;
            return new Response('{}', { status: 200 });
        }) as typeof fetch;
        await fetchWithManualRedirect(fakeFetch, 'https://proxy.example.com/v1/models', {
            redirect: 'follow',
        });
        expect(seenRedirect).to.equal('manual');
    });
});

describe('createPinnedLookup', () => {
    type LookupOutcome =
        | { err: Error | null; address: unknown; family?: number };

    function callLookup(
        lookup: ReturnType<typeof createPinnedLookup>,
        options: { all?: boolean },
    ): Promise<LookupOutcome> {
        return new Promise((resolvePromise) => {
            lookup('proxy.example.com', options, (err, address, family) => {
                resolvePromise({ err: err ?? null, address, family });
            });
        });
    }

    it('returns only the validated addresses for an all lookup', async () => {
        const lookup = createPinnedLookup(['93.184.216.34', '2606:4700:4700::1111']);
        const outcome = await callLookup(lookup, { all: true });
        expect(outcome.err).to.equal(null);
        expect(outcome.address).to.deep.equal([
            { address: '93.184.216.34', family: 4 },
            { address: '2606:4700:4700::1111', family: 6 },
        ]);
    });

    it('rotates single answers round-robin across the validated set', async () => {
        const lookup = createPinnedLookup(['93.184.216.34', '8.8.8.8']);
        const first = await callLookup(lookup, {});
        const second = await callLookup(lookup, {});
        const third = await callLookup(lookup, {});
        expect(first.address).to.equal('93.184.216.34');
        expect(first.family).to.equal(4);
        expect(second.address).to.equal('8.8.8.8');
        expect(third.address).to.equal('93.184.216.34');
    });

    it('errors instead of falling back to DNS for an empty set', async () => {
        const lookup = createPinnedLookup([]);
        const outcome = await callLookup(lookup, { all: true });
        expect(outcome.err).to.not.equal(null);
    });

    it('errors for an unparseable address in the set', async () => {
        const lookup = createPinnedLookup(['not-an-ip']);
        const outcome = await callLookup(lookup, {});
        expect(outcome.err).to.not.equal(null);
    });
});

describe('fetchPinnedHttps guards', () => {
    it('resolve returns a ResolvedCustomBaseUrl and pinned options disable the agent pool', async () => {
        const resolved = await CustomBaseUrl.resolve(
            'https://proxy.example.com/v1',
            PUBLIC_RESOLVER,
        );
        expect(resolved).to.be.instanceOf(ResolvedCustomBaseUrl);
        expect(resolved?.addresses).to.deep.equal(['93.184.216.34']);
        if (resolved === undefined) {
            throw new Error('expected a resolved custom base URL');
        }
        const options = buildPinnedHttpsRequestOptions(resolved, '/models', { method: 'GET' });
        expect(options.agent).to.equal(false);
        expect(options.hostname).to.equal('proxy.example.com');
        expect(options.path).to.equal('/v1/models');
    });

    it('rejects an unresolved-addresses instance without connecting', async () => {
        const parsed = CustomBaseUrl.parse('https://proxy.example.com/v1');
        if (parsed === undefined) {
            throw new Error('expected a parsed custom base URL');
        }
        expect(parsed).to.not.be.instanceOf(ResolvedCustomBaseUrl);
        expect(parsed.addresses).to.equal(undefined);
        let thrown: unknown;
        try {
            await fetchPinnedHttps(
                parsed as unknown as ResolvedCustomBaseUrl,
                '/models',
                {},
            );
        } catch (error) {
            thrown = error;
        }
        expect(thrown).to.be.instanceOf(TypeError);
    });

    it('rejects a raw string at the type level via parse', async () => {
        expect(CustomBaseUrl.parse('http://proxy.example.com/v1')).to.equal(undefined);
    });
});
describe('fetchPinnedHttps streaming', () => {
    interface FakeUpstream {
        factory: PinnedHttpsRequestFactory;
        options: Record<string, unknown> | undefined;
        response: Readable & { statusCode?: number; statusMessage?: string; headers: Record<string, string> };
        requestWrites: string[];
        calls: number;
    }

    function fakeUpstream(statusCode: number): FakeUpstream {
        const response = new Readable({ read() {} }) as FakeUpstream['response'];
        response.statusCode = statusCode;
        response.statusMessage = 'OK';
        response.headers = { 'content-type': 'text/event-stream' };
        const holder: FakeUpstream = {
            factory: undefined as never,
            options: undefined,
            response,
            requestWrites: [],
            calls: 0,
        };
        const factory = ((options: Record<string, unknown>, callback: (res: unknown) => void) => {
            holder.calls += 1;
            holder.options = options;
            const request = new EventEmitter() as EventEmitter & {
                write(chunk: unknown): void;
                end(): void;
                destroy(error?: Error): void;
            };
            request.write = (chunk: unknown) => {
                holder.requestWrites.push(String(chunk));
            };
            request.end = () => {
                queueMicrotask(() => callback(response));
            };
            request.destroy = () => undefined;
            return request;
        }) as unknown as PinnedHttpsRequestFactory;
        holder.factory = factory;
        return holder;
    }

    it('resolves on response head and streams body chunks incrementally', async () => {
        const upstream = fakeUpstream(200);
        const fetchPinned = createPinnedHttpsFetch(upstream.factory);
        const base = await CustomBaseUrl.resolve(
            'https://proxy.example.com/v1',
            PUBLIC_RESOLVER,
        );
        if (base === undefined) {
            throw new Error('expected a resolved custom base URL');
        }
        const pending = fetchPinned(base, '/chat/completions', {
            method: 'POST',
            body: '{"x":1}',
        });
        const response = await pending;
        expect(response.status).to.equal(200);
        expect(upstream.options?.servername).to.equal('proxy.example.com');
        expect(upstream.options?.hostname).to.equal('proxy.example.com');
        expect((upstream.options?.headers as Record<string, string>).host).to.equal(
            'proxy.example.com',
        );
        expect(upstream.options?.lookup).to.be.a('function');
        expect(upstream.requestWrites).to.deep.equal(['{"x":1}']);
        const reader = response.body!.getReader();
        const firstRead = reader.read();
        upstream.response.push(Buffer.from('data: one\n\n'));
        const first = await firstRead;
        expect(Buffer.from(first.value!).toString('utf8')).to.equal('data: one\n\n');
        const secondRead = reader.read();
        upstream.response.push(Buffer.from('data: two\n\n'));
        upstream.response.push(null);
        const second = await secondRead;
        expect(Buffer.from(second.value!).toString('utf8')).to.equal('data: two\n\n');
        expect((await reader.read()).done).to.equal(true);
    });

    it('rejects a pre-aborted signal without creating a request', async () => {
        const upstream = fakeUpstream(200);
        const fetchPinned = createPinnedHttpsFetch(upstream.factory);
        const base = await CustomBaseUrl.resolve(
            'https://proxy.example.com/v1',
            PUBLIC_RESOLVER,
        );
        if (base === undefined) {
            throw new Error('expected a resolved custom base URL');
        }
        const controller = new AbortController();
        controller.abort();
        let thrown: unknown;
        try {
            await fetchPinned(base, '/chat/completions', {
                method: 'POST',
                body: '{}',
                signal: controller.signal,
            });
        } catch (error) {
            thrown = error;
        }
        expect(thrown).to.be.instanceOf(Error);
        expect(upstream.calls).to.equal(0);
        expect(upstream.requestWrites).to.deep.equal([]);
    });

    it('ends the reader when the response closes mid-stream', async () => {
        const upstream = fakeUpstream(200);
        const fetchPinned = createPinnedHttpsFetch(upstream.factory);
        const base = await CustomBaseUrl.resolve(
            'https://proxy.example.com/v1',
            PUBLIC_RESOLVER,
        );
        if (base === undefined) {
            throw new Error('expected a resolved custom base URL');
        }
        const response = await fetchPinned(base, '/chat/completions', {
            method: 'POST',
            body: '{}',
        });
        const reader = response.body!.getReader();
        const firstRead = reader.read();
        upstream.response.push(Buffer.from('data: one\n\n'));
        const first = await firstRead;
        expect(Buffer.from(first.value!).toString('utf8')).to.equal('data: one\n\n');
        const secondRead = reader.read();
        upstream.response.emit('close');
        const second = await secondRead;
        expect(second.done).to.equal(true);
    });

    it('surfaces a 3xx response as-is without following redirects', async () => {
        const upstream = fakeUpstream(302);
        upstream.response.statusMessage = 'Found';
        const fetchPinned = createPinnedHttpsFetch(upstream.factory);
        const base = await CustomBaseUrl.resolve(
            'https://proxy.example.com/v1',
            PUBLIC_RESOLVER,
        );
        if (base === undefined) {
            throw new Error('expected a resolved custom base URL');
        }
        const response = await fetchPinned(base, '/chat/completions', {
            method: 'POST',
            body: '{}',
        });
        expect(response.status).to.equal(302);
        expect(upstream.calls).to.equal(1);
        upstream.response.push(null);
    });
});

