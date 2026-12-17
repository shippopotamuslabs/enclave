import { expect } from 'chai';
import { createHmac } from 'node:crypto';
import 'mocha';
import {
    AssertionKeyring,
    CAC_ASSERTION_AUDIENCE,
    CAC_ASSERTION_CLOCK_SKEW_MS,
    CAC_ASSERTION_TTL_MS,
    InMemoryAssertionReplayCache,
    mintTenantAssertion,
    verifyTenantAssertion,
} from './tenantAssertion';

const NOW_MS = 1_700_000_000_000;
const KEYRING: AssertionKeyring = {
    current: { kid: 'k1', secret: 'current-secret' },
    previous: { kid: 'k0', secret: 'previous-secret' },
};

function mint(overrides: Partial<Parameters<typeof mintTenantAssertion>[0]> = {}): string {
    return mintTenantAssertion({
        tenantUid: 'user-a',
        keyring: KEYRING,
        nowMs: NOW_MS,
        jti: 'jti-1',
        ...overrides,
    });
}

/**
 * Test-fixture signer: crafts tokens with arbitrary headers and claims
 * (wrong typ, wrong audience, expired or over-long windows) that
 * mintTenantAssertion would never produce. Lives in test code on
 * purpose — the production module exports no low-level signer.
 */
function craftAssertionToken(
    header: { kid: string; typ?: string },
    payload: Record<string, unknown>,
    secret: string,
): string {
    const encodedHeader = Buffer.from(
        JSON.stringify({ alg: 'HS256', typ: header.typ ?? 'cac-assertion', kid: header.kid }),
        'utf8',
    ).toString('base64url');
    const encodedPayload = Buffer.from(JSON.stringify(payload), 'utf8').toString('base64url');
    const signingInput = `${encodedHeader}.${encodedPayload}`;
    const signature = createHmac('sha256', secret)
        .update(signingInput, 'utf8')
        .digest()
        .toString('base64url');
    return `${signingInput}.${signature}`;
}

function decodeSegment(segment: string): Record<string, unknown> {
    return JSON.parse(Buffer.from(segment, 'base64url').toString('utf8')) as Record<
        string,
        unknown
    >;
}

function tamperPayload(
    token: string,
    mutate: (payload: Record<string, unknown>) => void,
): string {
    const [header, payloadSegment, signature] = token.split('.');
    const payload = decodeSegment(payloadSegment);
    mutate(payload);
    const reEncoded = Buffer.from(JSON.stringify(payload), 'utf8').toString('base64url');
    return `${header}.${reEncoded}.${signature}`;
}

describe('mintTenantAssertion / verifyTenantAssertion', () => {
    it('round-trips: a minted assertion verifies and returns the tenant', () => {
        const token = mint();
        const result = verifyTenantAssertion(
            token,
            KEYRING,
            new InMemoryAssertionReplayCache(),
            NOW_MS,
        );
        expect(result).to.deep.equal({ ok: true, tenantUid: 'user-a', jti: 'jti-1' });
    });

    it('mints the documented header and claims, with the TTL window in milliseconds', () => {
        const [headerSegment, payloadSegment] = mint().split('.');
        const header = decodeSegment(headerSegment);
        expect(header.alg).to.equal('HS256');
        expect(header.typ).to.equal('cac-assertion');
        expect(header.kid).to.equal('k1');
        const payload = decodeSegment(payloadSegment);
        expect(payload.sub).to.equal('user-a');
        expect(payload.aud).to.equal(CAC_ASSERTION_AUDIENCE);
        expect(payload.iat).to.equal(NOW_MS);
        expect(payload.exp).to.equal(NOW_MS + CAC_ASSERTION_TTL_MS);
        expect(payload.jti).to.equal('jti-1');
    });

    it('rejects a tampered payload with bad_signature', () => {
        const token = tamperPayload(mint(), (payload) => {
            payload.sub = 'user-b';
        });
        const result = verifyTenantAssertion(
            token,
            KEYRING,
            new InMemoryAssertionReplayCache(),
            NOW_MS,
        );
        expect(result).to.deep.equal({ ok: false, code: 'bad_signature' });
    });

    it('rejects a token verified under the wrong secret with bad_signature', () => {
        const wrongKeyring: AssertionKeyring = {
            current: { kid: 'k1', secret: 'some-other-secret' },
        };
        const result = verifyTenantAssertion(
            mint(),
            wrongKeyring,
            new InMemoryAssertionReplayCache(),
            NOW_MS,
        );
        expect(result).to.deep.equal({ ok: false, code: 'bad_signature' });
    });

    it('rejects a token whose kid is not in the keyring with unknown_kid', () => {
        const foreign = mint({
            keyring: { current: { kid: 'k-foreign', secret: 'current-secret' } },
        });
        const result = verifyTenantAssertion(
            foreign,
            KEYRING,
            new InMemoryAssertionReplayCache(),
            NOW_MS,
        );
        expect(result).to.deep.equal({ ok: false, code: 'unknown_kid' });
    });

    it('rejects a token at its expiry instant with expired', () => {
        const result = verifyTenantAssertion(
            mint(),
            KEYRING,
            new InMemoryAssertionReplayCache(),
            NOW_MS + CAC_ASSERTION_TTL_MS,
        );
        expect(result).to.deep.equal({ ok: false, code: 'expired' });
    });

    it('rejects a token minted for another audience with wrong_audience', () => {
        const token = craftAssertionToken(
            { kid: 'k1' },
            {
                sub: 'user-a',
                aud: 'other',
                iat: NOW_MS,
                exp: NOW_MS + CAC_ASSERTION_TTL_MS,
                jti: 'jti-wrong-aud',
            },
            'current-secret',
        );
        const result = verifyTenantAssertion(
            token,
            KEYRING,
            new InMemoryAssertionReplayCache(),
            NOW_MS,
        );
        expect(result).to.deep.equal({ ok: false, code: 'wrong_audience' });
    });

    it('rejects malformed tokens without throwing', () => {
        const cache = new InMemoryAssertionReplayCache();
        const headerSegment = Buffer.from(
            JSON.stringify({ alg: 'HS256', typ: 'cac-assertion', kid: 'k1' }),
            'utf8',
        ).toString('base64url');
        const nonJsonPayload = Buffer.from('not json', 'utf8').toString('base64url');
        for (const token of ['', 'only.two', `${headerSegment}.${nonJsonPayload}.AAAA`]) {
            expect(verifyTenantAssertion(token, KEYRING, cache, NOW_MS)).to.deep.equal({
                ok: false,
                code: 'malformed',
            });
        }
    });

    it('verifies a token minted under the previous key after rotation', () => {
        const mintedUnderPrevious = mintTenantAssertion({
            tenantUid: 'user-a',
            keyring: { current: { kid: 'k0', secret: 'previous-secret' } },
            nowMs: NOW_MS,
            jti: 'jti-rotated',
        });
        const result = verifyTenantAssertion(
            mintedUnderPrevious,
            KEYRING,
            new InMemoryAssertionReplayCache(),
            NOW_MS,
        );
        expect(result).to.deep.equal({ ok: true, tenantUid: 'user-a', jti: 'jti-rotated' });
    });

    it('rejects the second presentation of the same token with replayed', () => {
        const cache = new InMemoryAssertionReplayCache();
        const token = mint();
        expect(verifyTenantAssertion(token, KEYRING, cache, NOW_MS)).to.deep.equal({
            ok: true,
            tenantUid: 'user-a',
            jti: 'jti-1',
        });
        expect(verifyTenantAssertion(token, KEYRING, cache, NOW_MS)).to.deep.equal({
            ok: false,
            code: 'replayed',
        });
    });

    it('does not burn the jti when verification fails before the replay check', () => {
        const cache = new InMemoryAssertionReplayCache();
        const expired = craftAssertionToken(
            { kid: 'k1' },
            {
                sub: 'user-a',
                aud: CAC_ASSERTION_AUDIENCE,
                iat: NOW_MS - CAC_ASSERTION_TTL_MS - 1000,
                exp: NOW_MS - 1000,
                jti: 'jti-shared',
            },
            'current-secret',
        );
        expect(verifyTenantAssertion(expired, KEYRING, cache, NOW_MS)).to.deep.equal({
            ok: false,
            code: 'expired',
        });
        const fresh = mint({ jti: 'jti-shared' });
        expect(verifyTenantAssertion(fresh, KEYRING, cache, NOW_MS)).to.deep.equal({
            ok: true,
            tenantUid: 'user-a',
            jti: 'jti-shared',
        });
    });

    it('refuses to mint when the current secret is empty', () => {
        expect(() =>
            mint({ keyring: { current: { kid: 'k1', secret: '' } } }),
        ).to.throw(/non-empty kid and secret/);
    });

    it('refuses to mint when a configured previous secret is blank', () => {
        expect(() =>
            mint({
                keyring: {
                    current: { kid: 'k1', secret: 'current-secret' },
                    previous: { kid: 'k0', secret: '   ' },
                },
            }),
        ).to.throw(/non-empty kid and secret/);
    });

    it('fails verification closed with misconfigured when the keyring has an empty secret', () => {
        const result = verifyTenantAssertion(
            mint(),
            { current: { kid: 'k1', secret: '' } },
            new InMemoryAssertionReplayCache(),
            NOW_MS,
        );
        expect(result).to.deep.equal({ ok: false, code: 'misconfigured' });
    });

    it('rejects a token whose header typ is not cac-assertion with malformed', () => {
        const token = craftAssertionToken(
            { kid: 'k1', typ: 'JWT' },
            {
                sub: 'user-a',
                aud: CAC_ASSERTION_AUDIENCE,
                iat: NOW_MS,
                exp: NOW_MS + CAC_ASSERTION_TTL_MS,
                jti: 'jti-wrong-typ',
            },
            'current-secret',
        );
        expect(
            verifyTenantAssertion(token, KEYRING, new InMemoryAssertionReplayCache(), NOW_MS),
        ).to.deep.equal({ ok: false, code: 'malformed' });
    });

    it('rejects a token with an iat beyond the clock-skew allowance with expired', () => {
        const iat = NOW_MS + CAC_ASSERTION_CLOCK_SKEW_MS + 1000;
        const token = craftAssertionToken(
            { kid: 'k1' },
            {
                sub: 'user-a',
                aud: CAC_ASSERTION_AUDIENCE,
                iat,
                exp: iat + CAC_ASSERTION_TTL_MS,
                jti: 'jti-future-iat',
            },
            'current-secret',
        );
        expect(
            verifyTenantAssertion(token, KEYRING, new InMemoryAssertionReplayCache(), NOW_MS),
        ).to.deep.equal({ ok: false, code: 'expired' });
    });

    it('rejects a token whose lifetime exceeds the TTL plus skew with expired', () => {
        const token = craftAssertionToken(
            { kid: 'k1' },
            {
                sub: 'user-a',
                aud: CAC_ASSERTION_AUDIENCE,
                iat: NOW_MS,
                exp: NOW_MS + CAC_ASSERTION_TTL_MS + CAC_ASSERTION_CLOCK_SKEW_MS + 1000,
                jti: 'jti-over-long',
            },
            'current-secret',
        );
        expect(
            verifyTenantAssertion(token, KEYRING, new InMemoryAssertionReplayCache(), NOW_MS),
        ).to.deep.equal({ ok: false, code: 'expired' });
    });

    it('rejects a token whose iat is after its exp with expired', () => {
        const token = craftAssertionToken(
            { kid: 'k1' },
            {
                sub: 'user-a',
                aud: CAC_ASSERTION_AUDIENCE,
                iat: NOW_MS + 1000,
                exp: NOW_MS + 500,
                jti: 'jti-iat-after-exp',
            },
            'current-secret',
        );
        expect(
            verifyTenantAssertion(token, KEYRING, new InMemoryAssertionReplayCache(), NOW_MS),
        ).to.deep.equal({ ok: false, code: 'expired' });
    });
});

describe('InMemoryAssertionReplayCache', () => {
    it('records a jti once, then reports it until its expiry passes', () => {
        const cache = new InMemoryAssertionReplayCache();
        expect(cache.checkAndRecord('jti-1', NOW_MS + 1000, NOW_MS)).to.equal(true);
        expect(cache.checkAndRecord('jti-1', NOW_MS + 1000, NOW_MS)).to.equal(false);
        expect(cache.checkAndRecord('jti-2', NOW_MS + 1000, NOW_MS)).to.equal(true);
        // Past the recorded expiry the entry is pruned, so the jti is
        // fresh again (an expired token never reaches this check anyway).
        expect(cache.checkAndRecord('jti-1', NOW_MS + 5000, NOW_MS + 2000)).to.equal(true);
    });
});
