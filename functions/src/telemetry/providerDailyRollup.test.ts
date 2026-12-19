import { expect } from 'chai';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import {
  InMemoryCallableRateLimiter,
  resetCallableRateLimiterFactory,
  setCallableRateLimiterFactory,
} from '../security/callableGuard';
import { expectHttpsError, makeCallableRequest } from '../sharedChatTestHelpers';
import {
  buildProviderDailyRollups,
  rebuildProviderDailyRollups,
  rebuildProviderDailyRollupsCallOptions,
  RebuildProviderDailyRollupsDeps,
  runRebuildProviderDailyRollups,
} from './providerDailyRollup';
import { RawTelemetryDoc } from './providerDailyRollupTypes';

describe('providerDailyRollup', () => {
  it('TEL_015 provider daily rollup detects cache hit rate changes by app version', () => {
    const rows: RawTelemetryDoc[] = [
      {
        providerKey: 'google',
        providerLabel: 'Google',
        modelId: 'gemini-2.5-flash',
        modelLabel: 'gemini-2.5-flash',
        appVersionName: '1.3.0',
        appVersionCode: 130,
        telemetrySchemaVersion: 1,
        inputTokens: 1000,
        outputTokens: 0,
        reasoningTokens: 0,
        cacheReadInputTokens: 700,
        cacheWriteInputTokens: 0,
        cacheCreationInputTokens: 0,
        costUsdDecimal: null,
        requestStartedAtMs: 0,
        firstOutputTokenAtMs: null,
        completedAtMs: 0,
      },
      {
        providerKey: 'google',
        providerLabel: 'Google',
        modelId: 'gemini-2.5-flash',
        modelLabel: 'gemini-2.5-flash',
        appVersionName: '1.3.0',
        appVersionCode: 130,
        telemetrySchemaVersion: 1,
        inputTokens: 1000,
        outputTokens: 0,
        reasoningTokens: 0,
        cacheReadInputTokens: 500,
        cacheWriteInputTokens: 0,
        cacheCreationInputTokens: 0,
        costUsdDecimal: null,
        requestStartedAtMs: 0,
        firstOutputTokenAtMs: null,
        completedAtMs: 0,
      },
      {
        providerKey: 'google',
        providerLabel: 'Google',
        modelId: 'gemini-2.5-flash',
        modelLabel: 'gemini-2.5-flash',
        appVersionName: '1.4.0',
        appVersionCode: 140,
        telemetrySchemaVersion: 1,
        inputTokens: 1000,
        outputTokens: 0,
        reasoningTokens: 0,
        cacheReadInputTokens: 100,
        cacheWriteInputTokens: 0,
        cacheCreationInputTokens: 0,
        costUsdDecimal: null,
        requestStartedAtMs: 0,
        firstOutputTokenAtMs: null,
        completedAtMs: 0,
      },
      {
        providerKey: 'google',
        providerLabel: 'Google',
        modelId: 'gemini-2.5-flash',
        modelLabel: 'gemini-2.5-flash',
        appVersionName: '1.4.0',
        appVersionCode: 140,
        telemetrySchemaVersion: 1,
        inputTokens: 1000,
        outputTokens: 0,
        reasoningTokens: 0,
        cacheReadInputTokens: 0,
        cacheWriteInputTokens: 0,
        cacheCreationInputTokens: 0,
        costUsdDecimal: null,
        requestStartedAtMs: 0,
        firstOutputTokenAtMs: null,
        completedAtMs: 0,
      },
    ];

    const rollups = buildProviderDailyRollups('2026-05-10', rows);
    const oldVersion = rollups.find(
      (rollup) =>
        rollup.providerLabel === 'Google' &&
        rollup.modelLabel === 'gemini-2.5-flash' &&
        rollup.appVersionName === '1.3.0',
    );
    const newVersion = rollups.find(
      (rollup) =>
        rollup.providerLabel === 'Google' &&
        rollup.modelLabel === 'gemini-2.5-flash' &&
        rollup.appVersionName === '1.4.0',
    );

    expect(oldVersion?.requestCount).to.equal(2);
    expect(oldVersion?.inputTokens).to.equal(2000);
    expect(oldVersion?.cacheReadInputTokens).to.equal(1200);
    expect(oldVersion?.cacheHitRatePercent).to.equal(60.0);
    expect(newVersion?.requestCount).to.equal(2);
    expect(newVersion?.inputTokens).to.equal(2000);
    expect(newVersion?.cacheReadInputTokens).to.equal(100);
    expect(newVersion?.cacheHitRatePercent).to.equal(5.0);
  });

  it('Anthropic cache hit rate uses non-cached plus cache-read input', () => {
    const rows: RawTelemetryDoc[] = [
      {
        providerKey: 'anthropic',
        providerLabel: 'Anthropic',
        modelId: 'claude-sonnet-4-20250514',
        modelLabel: 'claude-sonnet-4-20250514',
        appVersionName: '1.4.0',
        appVersionCode: 140,
        telemetrySchemaVersion: 1,
        inputTokens: 7787,
        outputTokens: 1515,
        reasoningTokens: 0,
        cacheReadInputTokens: 16000,
        cacheWriteInputTokens: 0,
        cacheCreationInputTokens: 0,
        costUsdDecimal: null,
        requestStartedAtMs: 0,
        firstOutputTokenAtMs: null,
        completedAtMs: 0,
      },
    ];

    const rollups = buildProviderDailyRollups('2026-05-10', rows);
    const anthropic = rollups.find((rollup) => rollup.providerLabel === 'Anthropic');

    expect(anthropic?.cacheHitRatePercent).to.equal(67.3);
  });
});

describe('rebuildProviderDailyRollups callable boundary (Gen 2, ENC-1036 slice 3)', () => {
  beforeEach(() => {
    const limiter = new InMemoryCallableRateLimiter();
    setCallableRateLimiterFactory(() => limiter);
  });

  afterEach(() => {
    resetCallableRateLimiterFactory();
  });

  function makeDeps(
    overrides: Partial<RebuildProviderDailyRollupsDeps> = {},
  ): { deps: RebuildProviderDailyRollupsDeps; overrideCheckedFor: string[] } {
    const overrideCheckedFor: string[] = [];
    const deps: RebuildProviderDailyRollupsDeps = {
      assertOverrideEntitled: async (uid) => {
        overrideCheckedFor.push(uid);
      },
      ...overrides,
    };
    return { deps, overrideCheckedFor };
  }

  it('pins the core service account and region in the callable options', () => {
    expect(CORE_FUNCTIONS_SERVICE_ACCOUNT).to.equal(
      'enclave-functions-core@enclave-497101.iam.gserviceaccount.com',
    );
    expect(rebuildProviderDailyRollupsCallOptions.serviceAccount).to.equal(
      CORE_FUNCTIONS_SERVICE_ACCOUNT,
    );
    expect(rebuildProviderDailyRollupsCallOptions.region).to.equal('us-central1');
    expect(rebuildProviderDailyRollups).to.be.a('function');
  });

  it('rejects unauthenticated callers', async () => {
    const { deps, overrideCheckedFor } = makeDeps();
    await expectHttpsError(
      () => runRebuildProviderDailyRollups(makeCallableRequest<unknown>(null, {}), deps),
      'unauthenticated',
      'User must be logged in.',
    );
    expect(overrideCheckedFor).to.have.length(0);
  });

  it('rejects callers without the admin claim before the override check', async () => {
    const { deps, overrideCheckedFor } = makeDeps();
    await expectHttpsError(
      () => runRebuildProviderDailyRollups(makeCallableRequest<unknown>('alice', {}), deps),
      'permission-denied',
      'Admin privileges required.',
    );
    await expectHttpsError(
      () =>
        runRebuildProviderDailyRollups(
          makeCallableRequest<unknown>('alice', {}, { admin: false }),
          deps,
        ),
      'permission-denied',
      'Admin privileges required.',
    );
    expect(overrideCheckedFor).to.have.length(0);
  });

  it('returns noop for admin claim holders with an override entitlement', async () => {
    const { deps, overrideCheckedFor } = makeDeps();
    const result = await runRebuildProviderDailyRollups(
      makeCallableRequest<unknown>('alice', {}, { admin: true }),
      deps,
    );
    expect(result).to.deep.equal({ status: 'noop' });
    expect(overrideCheckedFor).to.deep.equal(['alice']);
  });

  it('propagates an override entitlement failure for admin claim holders', async () => {
    const overrideCheckedFor: string[] = [];
    const deps: RebuildProviderDailyRollupsDeps = {
      assertOverrideEntitled: async (uid) => {
        overrideCheckedFor.push(uid);
        const err = new Error('Enclave subscription required.') as Error & { code?: string };
        err.code = 'permission-denied';
        throw err;
      },
    };
    await expectHttpsError(
      () =>
        runRebuildProviderDailyRollups(
          makeCallableRequest<unknown>('alice', {}, { admin: true }),
          deps,
        ),
      'permission-denied',
      'Enclave subscription required.',
    );
    expect(overrideCheckedFor).to.deep.equal(['alice']);
  });
});
