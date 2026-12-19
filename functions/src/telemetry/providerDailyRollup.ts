import { CallableRequest, HttpsError, onCall } from 'firebase-functions/v2/https';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import { assertOverrideEntitled } from '../entitlement/assertEntitled';
import {
  REBUILD_ROLLUPS_RATE_LIMIT,
  requireGuardedCallerV2,
} from '../security/callableGuard';
import { ProviderDailyRollupDoc, RawTelemetryDoc } from './providerDailyRollupTypes';

type RollupKey = string;

function rollupKey(row: RawTelemetryDoc): RollupKey {
  return [
    row.providerLabel,
    row.modelLabel,
    row.appVersionName ?? 'unknown',
  ].join('|');
}

/** OpenAI/Google input totals include cache reads; Anthropic reports them separately. */
function inputDenominatorForCacheHitRate(row: RawTelemetryDoc): number {
  const input = row.inputTokens ?? 0;
  const cacheRead = row.cacheReadInputTokens ?? 0;
  if (row.providerKey.toUpperCase() === 'ANTHROPIC') {
    return input + cacheRead;
  }
  return input;
}

type RollupAccumulator = ProviderDailyRollupDoc & {
  inputDenominatorForCacheHitRate: number;
};

export function buildProviderDailyRollups(
  _dateUtc: string,
  rows: RawTelemetryDoc[],
): ProviderDailyRollupDoc[] {
  const grouped = new Map<RollupKey, RollupAccumulator>();

  rows.forEach((row) => {
    const key = rollupKey(row);
    const existing: RollupAccumulator =
      grouped.get(key) ??
      ({
        dateUtc: _dateUtc,
        providerKey: row.providerKey,
        providerLabel: row.providerLabel,
        modelId: row.modelId,
        modelLabel: row.modelLabel,
        appVersionName: row.appVersionName ?? 'unknown',
        appVersionCode: row.appVersionCode ?? null,
        telemetrySchemaVersion: row.telemetrySchemaVersion ?? null,
        requestCount: 0,
        turnCount: 0,
        inputTokens: 0,
        outputTokens: 0,
        reasoningTokens: 0,
        cacheReadInputTokens: 0,
        cacheWriteInputTokens: 0,
        cacheCreationInputTokens: 0,
        costUsdDecimal: '0',
        ttftSampleCount: 0,
        ttftMsTotal: 0,
        generationDurationMsTotal: 0,
        cacheHitRatePercent: 0,
        inputDenominatorForCacheHitRate: 0,
      } satisfies RollupAccumulator);

    existing.requestCount += 1;
    existing.inputTokens += row.inputTokens ?? 0;
    existing.inputDenominatorForCacheHitRate += inputDenominatorForCacheHitRate(row);
    existing.outputTokens += row.outputTokens ?? 0;
    existing.reasoningTokens += row.reasoningTokens ?? 0;
    existing.cacheReadInputTokens += row.cacheReadInputTokens ?? 0;
    existing.cacheWriteInputTokens += row.cacheWriteInputTokens ?? 0;
    existing.cacheCreationInputTokens += row.cacheCreationInputTokens ?? 0;
    if (row.costUsdDecimal != null) {
      const prior = Number.parseFloat(existing.costUsdDecimal);
      const next = Number.parseFloat(row.costUsdDecimal);
      existing.costUsdDecimal = (prior + next).toFixed(6);
    }
    grouped.set(key, existing);
  });

  return Array.from(grouped.values()).map((rollup) => {
    const { inputDenominatorForCacheHitRate: inputDenominator, ...doc } = rollup;
    return {
      ...doc,
      cacheHitRatePercent:
        inputDenominator === 0
          ? 0
          : Number(
              ((rollup.cacheReadInputTokens / inputDenominator) * 100).toFixed(1),
            ),
    };
  });
}

/**
 * Admin-only maintenance entry point for rollup refresh. Firestore scan wiring
 * is deferred and must never ship without the override gate below.
 */
export const rebuildProviderDailyRollupsCallOptions = {
  region: 'us-central1',
  serviceAccount: CORE_FUNCTIONS_SERVICE_ACCOUNT,
};

export interface RebuildProviderDailyRollupsDeps {
  assertOverrideEntitled: (uid: string) => Promise<void>;
}

function defaultRebuildProviderDailyRollupsDeps(): RebuildProviderDailyRollupsDeps {
  return { assertOverrideEntitled };
}

export async function runRebuildProviderDailyRollups(
  req: CallableRequest<unknown>,
  deps: RebuildProviderDailyRollupsDeps,
): Promise<{ status: 'noop' }> {
  await requireGuardedCallerV2(req, {
    unauthenticatedMessage: 'User must be logged in.',
    beforeRateLimit: async (uid, r) => {
      if (r.auth?.token?.admin !== true) {
        throw new HttpsError('permission-denied', 'Admin privileges required.');
      }
      await deps.assertOverrideEntitled(uid);
    },
    rateLimitPolicy: REBUILD_ROLLUPS_RATE_LIMIT,
  });
  return { status: 'noop' as const };
}

export const rebuildProviderDailyRollups = onCall<unknown>(
  rebuildProviderDailyRollupsCallOptions,
  (req) => runRebuildProviderDailyRollups(req, defaultRebuildProviderDailyRollupsDeps()),
);
