import { expect } from 'chai';
import 'mocha';
import {
    createPinnedLookup,
    CustomBaseUrlHostnameResolver,
    fetchPinnedHttps,
    fetchWithManualRedirect,
    isBlockedIpAddress,
    normalizeCustomBaseUrl,
    resolveAndValidateCustomBaseUrl,
    resolveCustomBaseUrl,
    validateCustomBaseUrl,
} from './customBaseUrl';

/**
 * ENC-1499: the shared custom-base-URL egress policy. Structural cases
 * pin `validateCustomBaseUrl`; resolution cases inject resolvers so no
 * test touches real DNS.
 */

const PUBLIC_RESOLVER: CustomBaseUrlHostnameResolver = async () => ['93.184.216.34'];

describe('validateCustomBaseUrl normalization', () => {
    it('strips a trailing slash from the path', () => {
        expect(normalizeCustomBaseUrl('https://proxy.example.com/v1/')).to.equal(
            'https://proxy.example.com/v1',
        );
    });

    it('normalizes a root path to the bare origin', () => {
        expect(normalizeCustomBaseUrl('https://proxy.example.com/')).to.equal(
            'https://proxy.example.com',
        );
        expect(normalizeCustomBaseUrl('https://proxy.example.com')).to.equal(
            'https://proxy.example.com',
        );
    });

    it('trims outer whitespace and lowercases scheme and host', () => {
        expect(normalizeCustomBaseUrl('  HTTPS://PROXY.Example.COM/V1  ')).to.equal(
            'https://proxy.example.com/V1',
        );
    });

    it('elides the default port and keeps an explicit non-default port', () => {
        expect(normalizeCustomBaseUrl('https://proxy.example.com:443/v1')).to.equal(
            'https://proxy.example.com/v1',
        );
        expect(normalizeCustomBaseUrl('https://proxy.example.com:8443/v1')).to.equal(
            'https://proxy.example.com:8443/v1',
        );
    });

    it('strips one trailing root dot from the host', () => {
        expect(normalizeCustomBaseUrl('https://proxy.example.com./v1')).to.equal(
            'https://proxy.example.com/v1',
        );
    });

    it('accepts a multi-segment path', () => {
        expect(normalizeCustomBaseUrl('https://proxy.example.com/api/paas/v4')).to.equal(
            'https://proxy.example.com/api/paas/v4',
        );
    });
});

describe('validateCustomBaseUrl rejections', () => {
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
            expect(validateCustomBaseUrl(value).ok, JSON.stringify(value)).to.equal(false);
            expect(normalizeCustomBaseUrl(value)).to.equal(undefined);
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
            'https://2130706433/v1', // decimal 127.0.0.1
            'https://0x7f000001/v1', // hex 127.0.0.1
            'https://0177.0.0.1/v1', // octal 127.0.0.1
            'https://[::1]/v1',
            'https://[2606:4700:4700::1111]/v1',
            'https://[::ffff:127.0.0.1]/v1',
        ];
        for (const value of literals) {
            const result = validateCustomBaseUrl(value);
            expect(result.ok, value).to.equal(false);
            if (!result.ok) {
                expect(result.reason, value).to.equal('ip_literal');
            }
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
            const result = validateCustomBaseUrl(`https://${host}/v1`);
            expect(result.ok, host).to.equal(false);
            if (!result.ok) {
                expect(result.reason, host).to.equal('blocked_hostname');
            }
        }
    });

    it('names the reason for the headline cases', () => {
        expect(validateCustomBaseUrl('http://proxy.example.com/v1')).to.deep.equal({
            ok: false,
            reason: 'not_https',
        });
        expect(validateCustomBaseUrl('https://u:p@proxy.example.com/v1')).to.deep.equal({
            ok: false,
            reason: 'embedded_credentials',
        });
        expect(validateCustomBaseUrl('https://proxy.example.com/v1?x=1')).to.deep.equal({
            ok: false,
            reason: 'query_or_fragment',
        });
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

describe('resolveAndValidateCustomBaseUrl', () => {
    it('passes when every resolved address is public', async () => {
        const result = await resolveAndValidateCustomBaseUrl(
            'https://proxy.example.com/v1/',
            PUBLIC_RESOLVER,
        );
        expect(result).to.deep.equal({
            ok: true,
            normalized: 'https://proxy.example.com/v1',
            addresses: ['93.184.216.34'],
        });
    });

    it('passes the DNS hostname to the resolver', async () => {
        let seen: string | undefined;
        await resolveAndValidateCustomBaseUrl('https://proxy.example.com:8443/v1', async (host) => {
            seen = host;
            return ['93.184.216.34'];
        });
        expect(seen).to.equal('proxy.example.com');
    });

    it('rejects when any resolved address is private', async () => {
        const result = await resolveAndValidateCustomBaseUrl(
            'https://proxy.example.com/v1',
            async () => ['93.184.216.34', '10.0.0.5'],
        );
        expect(result).to.deep.equal({ ok: false, reason: 'dns_resolved_blocked_ip' });
    });

    it('rejects loopback and link-local v6 answers', async () => {
        for (const addresses of [['::1'], ['fe80::1'], ['::ffff:7f00:1']]) {
            const result = await resolveAndValidateCustomBaseUrl(
                'https://proxy.example.com/v1',
                async () => addresses,
            );
            expect(result.ok, JSON.stringify(addresses)).to.equal(false);
        }
    });

    it('fails closed when resolution throws', async () => {
        const result = await resolveAndValidateCustomBaseUrl(
            'https://proxy.example.com/v1',
            async () => {
                throw new Error('ENOTFOUND');
            },
        );
        expect(result).to.deep.equal({ ok: false, reason: 'dns_resolution_failed' });
    });

    it('fails closed when resolution returns no addresses', async () => {
        const result = await resolveAndValidateCustomBaseUrl(
            'https://proxy.example.com/v1',
            async () => [],
        );
        expect(result).to.deep.equal({ ok: false, reason: 'dns_resolution_failed' });
    });

    it('never calls the resolver for a structurally invalid URL', async () => {
        let calls = 0;
        const result = await resolveAndValidateCustomBaseUrl(
            'http://proxy.example.com/v1',
            async () => {
                calls += 1;
                return ['93.184.216.34'];
            },
        );
        expect(result.ok).to.equal(false);
        expect(calls).to.equal(0);
    });

    it('fails closed when resolution exceeds the timeout', async () => {
        const neverResolves: CustomBaseUrlHostnameResolver = () =>
            new Promise<readonly string[]>(() => undefined);
        const result = await resolveAndValidateCustomBaseUrl(
            'https://proxy.example.com/v1',
            neverResolves,
            20,
        );
        expect(result).to.deep.equal({ ok: false, reason: 'dns_resolution_failed' });
    });

    it('resolveCustomBaseUrl returns normalized plus addresses, or undefined', async () => {
        expect(
            await resolveCustomBaseUrl('https://proxy.example.com/v1/', PUBLIC_RESOLVER),
        ).to.deep.equal({
            normalized: 'https://proxy.example.com/v1',
            addresses: ['93.184.216.34'],
        });
        expect(
            await resolveCustomBaseUrl('https://proxy.example.com/v1', async () => ['10.0.0.1']),
        ).to.equal(undefined);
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
    it('rejects a non-https URL without connecting', async () => {
        let thrown: unknown;
        try {
            await fetchPinnedHttps('http://proxy.example.com/v1', {}, ['93.184.216.34']);
        } catch (error) {
            thrown = error;
        }
        expect(thrown).to.be.instanceOf(TypeError);
    });

    it('rejects an empty validated address set without connecting', async () => {
        let thrown: unknown;
        try {
            await fetchPinnedHttps('https://proxy.example.com/v1', {}, []);
        } catch (error) {
            thrown = error;
        }
        expect(thrown).to.be.instanceOf(TypeError);
    });
});

