import { expect } from 'chai';
import { CapturedWarnLog } from './inferenceTestFakes';

/**
 * Asserts the shared ENC-1327 gate-rejection log pair (missing bearer,
 * then verify failed with `authErrorCode`) under `msg`, with optional
 * call-site extras (e.g. `operation`) first in each meta. Returns the
 * matched entries so callers can keep token-absence assertions.
 */
export function expectGateRejectionLogs(
    logged: CapturedWarnLog[],
    msg: string,
    authErrorCode: string,
    extra?: Record<string, unknown>,
): CapturedWarnLog[] {
    const gateLogs = logged.filter((entry) => entry.msg === msg);
    expect(gateLogs).to.have.lengthOf(2);
    expect(gateLogs[0]!.meta).to.deep.equal({
        ...(extra ?? {}),
        status: 401,
        gateCode: 'unauthenticated',
        reason: 'missing_bearer',
    });
    expect(gateLogs[1]!.meta).to.deep.equal({
        ...(extra ?? {}),
        status: 401,
        gateCode: 'unauthenticated',
        reason: 'verify_failed',
        authErrorCode,
    });
    return gateLogs;
}
