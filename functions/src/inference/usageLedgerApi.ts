import { randomUUID } from 'node:crypto';
import { timingSafeEqual } from 'node:crypto';
import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { defineSecret } from 'firebase-functions/params';
import { EntitlementDocs, getEntitlementDocs } from '../entitlement/assertEntitled';
import { PROXY_SERVICE_ACCOUNT } from './inferenceProxy';
import {
    computeRemainingMicroUsd,
    LedgerEntry,
    SettleUsageResult,
    UsageKind,
    UsageOutcome,
    UsagePeriodRef,
    UsageLedgerRepository,
    UsageSummary,
} from './usageLedger';
import { createFirestoreUsageLedgerRepository } from './usageLedgerFirestore';
import { resolveUsagePeriod, USAGE_HOLD_TTL_MS } from './usageMeter';

/**
 * ENC-741: internal usage-ledger endpoint for the future CAC client
 * (ENC-811, separate repo — nothing calls this yet).
 *
 * Auth is a static service token from Secret Manager
 * (`USAGE_LEDGER_SERVICE_TOKEN`): the `Authorization: Bearer <token>`
 * header must match. Responses are JSON: `{ok:true, ...}` on success and
 * `{ok:false, code, message}` on failure, reusing the proxy error codes
 * where sensible (`allowance_exhausted` -> 402).
 */
const serviceTokenSecret = defineSecret('USAGE_LEDGER_SERVICE_TOKEN');

export interface UsageLedgerApiDeps {
    secretValue: () => string | undefined;
    repo: UsageLedgerRepository;
    getEntitlementDocs: (uid: string) => Promise<EntitlementDocs>;
    nowMs: () => number;
    newReservationId: () => string;
}

export interface UsageLedgerApiRequest {
    method?: string;
    authorization?: string | string[];
    body?: unknown;
}

export interface UsageLedgerApiResponse {
    status: number;
    body: Record<string, unknown>;
}

function errorResponse(
    status: number,
    code: string,
    message: string,
): UsageLedgerApiResponse {
    return { status, body: { ok: false, code, message } };
}

function invalidRequest(message: string): UsageLedgerApiResponse {
    return errorResponse(400, 'invalid_request', message);
}

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function bearerToken(header: string | string[] | undefined): string | undefined {
    const value = Array.isArray(header) ? header[0] : header;
    if (typeof value !== 'string') {
        return undefined;
    }
    const match = /^Bearer\s+(.+)$/.exec(value.trim());
    return match ? match[1] : undefined;
}

function tokenMatches(provided: string | undefined, secret: string | undefined): boolean {
    if (!provided || !secret) {
        return false;
    }
    const providedBuf = Buffer.from(provided, 'utf8');
    const secretBuf = Buffer.from(secret, 'utf8');
    if (providedBuf.length !== secretBuf.length) {
        return false;
    }
    return timingSafeEqual(providedBuf, secretBuf);
}

function parseBody(body: unknown): Record<string, unknown> | undefined {
    if (typeof body === 'string') {
        try {
            const parsed: unknown = JSON.parse(body);
            return isRecord(parsed) ? parsed : undefined;
        } catch {
            return undefined;
        }
    }
    return isRecord(body) ? body : undefined;
}

function nonEmptyString(value: unknown): string | undefined {
    return typeof value === 'string' && value.length > 0 ? value : undefined;
}

function positiveInteger(value: unknown): number | undefined {
    return typeof value === 'number' && Number.isInteger(value) && value > 0
        ? value
        : undefined;
}

function nonNegativeInteger(value: unknown): number | undefined {
    return typeof value === 'number' && Number.isInteger(value) && value >= 0
        ? value
        : undefined;
}

function optionalStringField(
    body: Record<string, unknown>,
    field: string,
): { value?: string } | { error: string } {
    const raw = body[field];
    if (raw === undefined) {
        return {};
    }
    if (typeof raw !== 'string' || raw.length === 0) {
        return { error: `${field} must be a non-empty string when present` };
    }
    return { value: raw };
}

function serializeSummary(summary: UsageSummary): Record<string, unknown> {
    return { ...summary };
}

function serializeEntry(entry: LedgerEntry): Record<string, unknown> {
    return { ...entry };
}

async function resolveCurrentPeriod(
    uid: string,
    deps: UsageLedgerApiDeps,
): Promise<UsagePeriodRef | undefined> {
    try {
        const docs = await deps.getEntitlementDocs(uid);
        return resolveUsagePeriod(docs, deps.nowMs());
    } catch {
        logger.warn('usage ledger api: entitlement resolution failed', { uid });
        return undefined;
    }
}

function settleBody(
    result: SettleUsageResult,
    uid: string,
    periodKey: string,
    reservationId: string,
): Record<string, unknown> {
    const base: Record<string, unknown> = {
        ok: true,
        uid,
        periodKey,
        reservationId,
        status: result.status,
    };
    if (result.status === 'settled' || result.status === 'already-settled') {
        base.entry = serializeEntry(result.entry);
    }
    if (result.status === 'settled') {
        base.summary = serializeSummary(result.summary);
    }
    return base;
}

export async function handleUsageLedgerApiRequest(
    req: UsageLedgerApiRequest,
    deps: UsageLedgerApiDeps,
): Promise<UsageLedgerApiResponse> {
    let secret: string | undefined;
    try {
        secret = deps.secretValue();
    } catch {
        secret = undefined;
    }
    if (!tokenMatches(bearerToken(req.authorization), secret)) {
        return errorResponse(401, 'unauthenticated', 'Unauthorized.');
    }
    if (req.method !== 'POST') {
        return errorResponse(405, 'method_not_allowed', 'Method not allowed.');
    }
    const body = parseBody(req.body);
    if (!body) {
        return invalidRequest('Request body must be a JSON object.');
    }
    const action = body.action;
    if (
        action !== 'reserve' &&
        action !== 'settle' &&
        action !== 'release' &&
        action !== 'getUsage'
    ) {
        return invalidRequest('action must be one of reserve, settle, release, getUsage.');
    }
    const uid = nonEmptyString(body.uid);
    if (!uid) {
        return invalidRequest('uid must be a non-empty string.');
    }
    const nowMs = deps.nowMs();

    try {
        return await dispatch(action, uid, body, deps, nowMs);
    } catch (error) {
        logger.error('usage ledger api: action failed', { uid, action });
        return errorResponse(500, 'internal', 'Internal error.');
    }
}

async function dispatch(
    action: 'reserve' | 'settle' | 'release' | 'getUsage',
    uid: string,
    body: Record<string, unknown>,
    deps: UsageLedgerApiDeps,
    nowMs: number,
): Promise<UsageLedgerApiResponse> {
    if (action === 'reserve') {
        return handleReserve(uid, body, deps, nowMs);
    }
    if (action === 'settle') {
        return handleSettle(uid, body, deps, nowMs);
    }
    if (action === 'release') {
        return handleRelease(uid, body, deps, nowMs);
    }
    return handleGetUsage(uid, body, deps, nowMs);
}

async function handleReserve(
    uid: string,
    body: Record<string, unknown>,
    deps: UsageLedgerApiDeps,
    nowMs: number,
): Promise<UsageLedgerApiResponse> {
    const kindRaw = body.kind;
    if (kindRaw !== 'tokens' && kindRaw !== 'compute') {
        return invalidRequest('kind must be "tokens" or "compute".');
    }
    const kind: UsageKind = kindRaw;
    const estimatedMicroUsd = positiveInteger(body.estimatedMicroUsd);
    if (estimatedMicroUsd === undefined) {
        return invalidRequest('estimatedMicroUsd must be a positive integer.');
    }
    const reservationField = optionalStringField(body, 'reservationId');
    if ('error' in reservationField) {
        return invalidRequest(reservationField.error);
    }
    const noteField = optionalStringField(body, 'note');
    if ('error' in noteField) {
        return invalidRequest(noteField.error);
    }
    const modelField = optionalStringField(body, 'model');
    if ('error' in modelField) {
        return invalidRequest(modelField.error);
    }
    let holdTtlMs = USAGE_HOLD_TTL_MS;
    if (body.holdTtlMs !== undefined) {
        const parsedTtl = positiveInteger(body.holdTtlMs);
        if (parsedTtl === undefined) {
            return invalidRequest('holdTtlMs must be a positive integer when present.');
        }
        holdTtlMs = parsedTtl;
    }
    const period = await resolveCurrentPeriod(uid, deps);
    if (!period) {
        logger.warn('usage ledger api: allowance unresolved on reserve', { uid });
        return errorResponse(500, 'internal', 'Internal error.');
    }
    const reservationId = reservationField.value ?? deps.newReservationId();
    const result = await deps.repo.reserve({
        uid,
        period,
        kind,
        model: modelField.value,
        note: noteField.value,
        estimatedMicroUsd,
        nowMs,
        holdTtlMs,
        reservationId,
    });
    if (!result.ok) {
        return errorResponse(402, 'allowance_exhausted', 'Monthly inference allowance exhausted.');
    }
    return {
        status: 200,
        body: {
            ok: true,
            uid,
            reservationId: result.reservationId,
            periodKey: result.periodKey,
            kind: result.kind,
            reservedMicroUsd: result.reservedMicroUsd,
            expiresAtMillis: result.expiresAtMillis,
            alreadyReserved: result.alreadyReserved,
            summary: serializeSummary(result.summary),
            remainingMicroUsd: computeRemainingMicroUsd(result.summary),
        },
    };
}

async function resolveTargetPeriod(
    uid: string,
    body: Record<string, unknown>,
    deps: UsageLedgerApiDeps,
): Promise<
    { periodKey: string; refreshPeriod?: UsagePeriodRef } | { error: UsageLedgerApiResponse }
> {
    const periodField = optionalStringField(body, 'periodKey');
    if ('error' in periodField) {
        return { error: invalidRequest(periodField.error) };
    }
    const current = await resolveCurrentPeriod(uid, deps);
    if (periodField.value !== undefined) {
        return {
            periodKey: periodField.value,
            refreshPeriod:
                current && current.periodKey === periodField.value ? current : undefined,
        };
    }
    if (!current) {
        logger.warn('usage ledger api: allowance unresolved; periodKey required implicitly', {
            uid,
        });
        return { error: errorResponse(500, 'internal', 'Internal error.') };
    }
    return { periodKey: current.periodKey, refreshPeriod: current };
}

async function handleSettle(
    uid: string,
    body: Record<string, unknown>,
    deps: UsageLedgerApiDeps,
    nowMs: number,
): Promise<UsageLedgerApiResponse> {
    const reservationId = nonEmptyString(body.reservationId);
    if (!reservationId) {
        return invalidRequest('reservationId must be a non-empty string.');
    }
    const outcomeRaw = body.outcome;
    if (outcomeRaw !== 'completed' && outcomeRaw !== 'aborted') {
        return invalidRequest('outcome must be "completed" or "aborted".');
    }
    const outcome: UsageOutcome = outcomeRaw;
    let actualMicroUsd: number | undefined;
    if (body.actualMicroUsd !== undefined) {
        const parsedActual = nonNegativeInteger(body.actualMicroUsd);
        if (parsedActual === undefined) {
            return invalidRequest('actualMicroUsd must be a non-negative integer when present.');
        }
        actualMicroUsd = parsedActual;
    }
    const noteField = optionalStringField(body, 'note');
    if ('error' in noteField) {
        return invalidRequest(noteField.error);
    }
    const target = await resolveTargetPeriod(uid, body, deps);
    if ('error' in target) {
        return target.error;
    }
    const result = await deps.repo.settle({
        uid,
        periodKey: target.periodKey,
        reservationId,
        actualMicroUsd,
        outcome,
        note: noteField.value,
        period: target.refreshPeriod,
        nowMs,
    });
    return { status: 200, body: settleBody(result, uid, target.periodKey, reservationId) };
}

async function handleRelease(
    uid: string,
    body: Record<string, unknown>,
    deps: UsageLedgerApiDeps,
    nowMs: number,
): Promise<UsageLedgerApiResponse> {
    const reservationId = nonEmptyString(body.reservationId);
    if (!reservationId) {
        return invalidRequest('reservationId must be a non-empty string.');
    }
    const target = await resolveTargetPeriod(uid, body, deps);
    if ('error' in target) {
        return target.error;
    }
    const result = await deps.repo.release({
        uid,
        periodKey: target.periodKey,
        reservationId,
        nowMs,
    });
    return {
        status: 200,
        body: {
            ok: true,
            uid,
            periodKey: target.periodKey,
            reservationId: result.reservationId,
            status: result.status,
        },
    };
}

async function handleGetUsage(
    uid: string,
    body: Record<string, unknown>,
    deps: UsageLedgerApiDeps,
    nowMs: number,
): Promise<UsageLedgerApiResponse> {
    void nowMs;
    const periodField = optionalStringField(body, 'periodKey');
    if ('error' in periodField) {
        return invalidRequest(periodField.error);
    }
    const current = await resolveCurrentPeriod(uid, deps);
    let periodKey: string;
    if (periodField.value !== undefined) {
        periodKey = periodField.value;
    } else if (current) {
        periodKey = current.periodKey;
    } else {
        logger.warn('usage ledger api: allowance unresolved on getUsage', { uid });
        return errorResponse(500, 'internal', 'Internal error.');
    }
    const summary = await deps.repo.getSummary(uid, periodKey);
    const allowanceMicroUsd =
        summary?.allowanceMicroUsd ??
        (current && current.periodKey === periodKey ? current.allowanceMicroUsd : 0);
    const periodEndMillis =
        summary?.periodEndMillis ??
        (current && current.periodKey === periodKey ? current.periodEndMillis : 0);
    const remainingMicroUsd = summary
        ? computeRemainingMicroUsd(summary)
        : allowanceMicroUsd;
    return {
        status: 200,
        body: {
            ok: true,
            uid,
            periodKey,
            allowanceMicroUsd,
            periodEndMillis,
            summary: summary ? serializeSummary(summary) : null,
            remainingMicroUsd,
        },
    };
}

function readSecretValue(): string | undefined {
    try {
        return serviceTokenSecret.value();
    } catch {
        return undefined;
    }
}

function defaultUsageLedgerApiDeps(): UsageLedgerApiDeps {
    return {
        secretValue: readSecretValue,
        repo: createFirestoreUsageLedgerRepository(admin.firestore()),
        getEntitlementDocs,
        nowMs: () => Date.now(),
        newReservationId: () => randomUUID(),
    };
}

export const usageLedgerApi = onRequest(
    {
        region: 'us-central1',
        invoker: 'public',
        serviceAccount: PROXY_SERVICE_ACCOUNT,
        secrets: [serviceTokenSecret],
    },
    async (req, res) => {
        const response = await handleUsageLedgerApiRequest(
            {
                method: req.method,
                authorization: req.headers.authorization,
                body: req.body,
            },
            defaultUsageLedgerApiDeps(),
        );
        res.status(response.status).json(response.body);
    },
);
