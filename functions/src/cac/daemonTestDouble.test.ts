import { expect } from 'chai';
import 'mocha';
import { CacDaemonTestDouble, DaemonDoubleResponse } from './daemonTestDouble';
import { AssertionKeyring, mintTenantAssertion } from './tenantAssertion';

const NOW_MS = 1_700_000_000_000;
const TRANSPORT_BEARER = 'daemon-transport-bearer';
const KEYRING: AssertionKeyring = {
    current: { kid: 'k1', secret: 'current-secret' },
};

function makeDouble(): CacDaemonTestDouble {
    return new CacDaemonTestDouble({
        transportBearer: TRANSPORT_BEARER,
        keyring: KEYRING,
        nowMs: () => NOW_MS,
    });
}

function assertionFor(tenantUid: string, jti: string): string {
    return mintTenantAssertion({ tenantUid, keyring: KEYRING, nowMs: NOW_MS, jti });
}

function errorOf(response: DaemonDoubleResponse): string {
    return (response.body as { error: string }).error;
}

const CALL_BODY = { jsonrpc: '2.0', id: 7, method: 'tools/call', params: {} };

describe('CacDaemonTestDouble', () => {
    it('rejects a wrong transport bearer with 401 and records nothing', () => {
        const double = makeDouble();
        const response = double.handle({
            authorization: 'Bearer not-the-daemon-token',
            assertion: assertionFor('user-a', 'jti-1'),
            body: CALL_BODY,
        });
        expect(response.status).to.equal(401);
        expect(errorOf(response)).to.equal('unauthorized: mcp token required');
        expect(double.calls).to.have.lengthOf(0);
        expect(double.lastResolvedTenant()).to.equal(undefined);
    });

    it('rejects a missing assertion with 401 and a security event', () => {
        const double = makeDouble();
        const response = double.handle({
            authorization: `Bearer ${TRANSPORT_BEARER}`,
            body: CALL_BODY,
        });
        expect(response.status).to.equal(401);
        expect(errorOf(response)).to.equal('assertion_missing');
        expect(double.securityEvents).to.deep.equal(['assertion_missing']);
        expect(double.calls).to.have.lengthOf(0);
    });

    it('rejects a malformed assertion with 401 naming the failure code', () => {
        const double = makeDouble();
        const response = double.handle({
            authorization: `Bearer ${TRANSPORT_BEARER}`,
            assertion: 'not-a-token',
            body: CALL_BODY,
        });
        expect(response.status).to.equal(401);
        expect(errorOf(response)).to.equal('assertion_malformed');
        expect(double.securityEvents).to.deep.equal(['assertion_malformed']);
        expect(double.calls).to.have.lengthOf(0);
    });

    it('accepts a valid assertion, resolves its tenant, and records the call', () => {
        const double = makeDouble();
        const response = double.handle({
            authorization: `Bearer ${TRANSPORT_BEARER}`,
            assertion: assertionFor('user-a', 'jti-1'),
            body: CALL_BODY,
        });
        expect(response.status).to.equal(200);
        expect(response.body).to.deep.equal({
            jsonrpc: '2.0',
            id: 7,
            result: { tenant: 'user-a', method: 'tools/call' },
        });
        expect(double.calls).to.have.lengthOf(1);
        expect(double.calls[0].tenantUid).to.equal('user-a');
        expect(double.calls[0].body).to.deep.equal(CALL_BODY);
        expect(double.lastResolvedTenant()).to.equal('user-a');
        expect(double.securityEvents).to.deep.equal([]);
    });

    it('answers a notification body (no id) with 202 and no body', () => {
        const double = makeDouble();
        const response = double.handle({
            authorization: `Bearer ${TRANSPORT_BEARER}`,
            assertion: assertionFor('user-a', 'jti-1'),
            body: { jsonrpc: '2.0', method: 'notifications/initialized', params: {} },
        });
        expect(response.status).to.equal(202);
        expect(response.body).to.equal(undefined);
        expect(double.calls).to.have.lengthOf(1);
        expect(double.lastResolvedTenant()).to.equal('user-a');
    });

    it('rejects a replayed assertion: the same token presented twice fails the second time', () => {
        const double = makeDouble();
        const assertion = assertionFor('user-a', 'jti-1');
        const first = double.handle({
            authorization: `Bearer ${TRANSPORT_BEARER}`,
            assertion,
            body: CALL_BODY,
        });
        expect(first.status).to.equal(200);
        const second = double.handle({
            authorization: `Bearer ${TRANSPORT_BEARER}`,
            assertion,
            body: CALL_BODY,
        });
        expect(second.status).to.equal(401);
        expect(errorOf(second)).to.equal('assertion_replayed');
        expect(double.securityEvents).to.deep.equal(['assertion_replayed']);
        expect(double.calls).to.have.lengthOf(1);
    });

    it('trusts the assertion alone: an assertion for tenant B resolves tenant B', () => {
        // The double holds no notion of an "expected" tenant — whatever
        // a validly signed assertion names is who the call runs as. This
        // pins that the gateway (which mints assertions only for the
        // verified uid) is the trust boundary.
        const double = makeDouble();
        const response = double.handle({
            authorization: `Bearer ${TRANSPORT_BEARER}`,
            assertion: assertionFor('user-b', 'jti-1'),
            body: CALL_BODY,
        });
        expect(response.status).to.equal(200);
        expect(response.body).to.deep.equal({
            jsonrpc: '2.0',
            id: 7,
            result: { tenant: 'user-b', method: 'tools/call' },
        });
        expect(double.lastResolvedTenant()).to.equal('user-b');
    });
});
