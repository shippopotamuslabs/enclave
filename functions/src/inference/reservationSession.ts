import { logger } from 'firebase-functions';
import { EnclaveTurnUsage } from './gatewayBoundary';
import { InferenceUsageEvent } from './inferenceProxyContract';
import { ReserveTokensMeterResult, UsageMeter } from './usageMeter';
import {
    settleMicroUsdFromCounts,
    UsageCounts,
    usageCountsFromRawUsage,
} from './upstreamForwarding';

export { settleMicroUsdFromCounts, usageCountsFromRawUsage };
export type { UsageCounts };

/**
 * The raw OpenAI-shaped record carried on usage events, rebuilt from
 * normalized counts. This shapes the `onUsage` payload only; settling
 * reads the normalized counts directly via `settleMicroUsdFromCounts`.
 */
export function usageRecordFromNormalizedUsage(
    usage: EnclaveTurnUsage | undefined,
): Record<string, unknown> | undefined {
    if (!usage) {
        return undefined;
    }
    const raw: Record<string, unknown> = {
        prompt_tokens: usage.inputTokens,
        completion_tokens: usage.outputTokens,
    };
    if (usage.cachedTokens !== undefined) {
        raw.prompt_tokens_details = { cached_tokens: usage.cachedTokens };
    }
    if (usage.reasoningTokens !== undefined) {
        raw.completion_tokens_details = { reasoning_tokens: usage.reasoningTokens };
    }
    if (usage.costUsd !== undefined) {
        raw.cost = usage.costUsd;
    }
    return raw;
}

export interface ReservationSessionDeps {
    usageMeter: UsageMeter;
    onUsage: (event: InferenceUsageEvent) => void | Promise<void>;
    nowMs: () => number;
    uid: () => string;
    model: () => string;
    startedAtMs: () => number;
    /** Log prefix, e.g. 'inference proxy' / 'inference gateway'. */
    label: string;
}

export interface ReservationSession {
    reserve(estimatedMicroUsd: number): Promise<ReserveTokensMeterResult>;
    release(reason: string): Promise<void>;
    fireUsage(
        outcome: 'completed' | 'aborted',
        eventUsage: Record<string, unknown> | undefined,
        actualMicroUsd: number | undefined,
        tokens: {
            inputTokens?: number;
            outputTokens?: number;
            reasoningTokens?: number;
        },
    ): Promise<void>;
}

/**
 * One reservation lifecycle (ENC-741): reserve stores the hold on
 * success, release drops it at most once and never after firing, and
 * fireUsage settles exactly once (firing `onUsage` for log parity
 * first, even when no reservation exists). Shared by `inferenceProxy`
 * and `inferenceGateway`; callers compute the settle amount and token
 * counts from their own usage dialect before calling `fireUsage`.
 */
export function createReservationSession(deps: ReservationSessionDeps): ReservationSession {
    let reservation: { reservationId: string; periodKey: string } | undefined;
    let reservationReleased = false;
    let usageFired = false;
    return {
        async reserve(estimatedMicroUsd) {
            const result = await deps.usageMeter.reserveTokens({
                uid: deps.uid(),
                model: deps.model(),
                estimatedMicroUsd,
                nowMs: deps.nowMs(),
            });
            if (result.ok) {
                reservation = {
                    reservationId: result.reservationId,
                    periodKey: result.periodKey,
                };
            }
            return result;
        },
        async release(reason) {
            if (!reservation || usageFired || reservationReleased) {
                return;
            }
            reservationReleased = true;
            try {
                await deps.usageMeter.releaseUsage({
                    uid: deps.uid(),
                    periodKey: reservation.periodKey,
                    reservationId: reservation.reservationId,
                    nowMs: deps.nowMs(),
                });
            } catch {
                logger.warn(`${deps.label}: usage release failed`, {
                    uid: deps.uid(),
                    reservationId: reservation.reservationId,
                    reason,
                });
            }
        },
        async fireUsage(outcome, eventUsage, actualMicroUsd, tokens) {
            if (usageFired) {
                return;
            }
            usageFired = true;
            try {
                await deps.onUsage({
                    uid: deps.uid(),
                    model: deps.model(),
                    usage: eventUsage,
                    latencyMs: Math.max(0, deps.nowMs() - deps.startedAtMs()),
                    outcome,
                });
            } catch {
                logger.warn(`${deps.label}: usage recorder failed`, { uid: deps.uid() });
            }
            if (!reservation) {
                return;
            }
            try {
                if (outcome === 'completed' && actualMicroUsd === undefined) {
                    logger.warn(
                        `${deps.label}: completed usage without numeric cost; settling at estimate`,
                        { uid: deps.uid(), reservationId: reservation.reservationId },
                    );
                }
                await deps.usageMeter.settleUsage({
                    uid: deps.uid(),
                    periodKey: reservation.periodKey,
                    reservationId: reservation.reservationId,
                    actualMicroUsd,
                    tokens,
                    outcome,
                    nowMs: deps.nowMs(),
                });
            } catch {
                logger.error(
                    `${deps.label}: usage settle failed; reaper will convert orphaned hold`,
                    { uid: deps.uid(), reservationId: reservation.reservationId },
                );
            }
        },
    };
}
