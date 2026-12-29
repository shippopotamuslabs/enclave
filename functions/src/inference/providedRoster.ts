import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { isRecord, nonNegativeFiniteNumber } from './byokShared';

/**
 * ENC-1042: the Provided roster's single source of truth is the
 * published Remote Config template parameter `provided_models_json`.
 * The Android client reads the same JSON through the Remote Config
 * client SDK (its bundled in-app default is the only shipped copy).
 * No hard-coded roster lives in this codebase any more.
 *
 * Shape: `{roster: CatalogModel[], defaultEnabledIds: string[]}`.
 * Parsing is defensive: any malformed entry makes the whole roster
 * unavailable rather than silently dropping or guessing values.
 */

export interface CatalogModel {
    modelId: string;
    upstreamId: string;
    displayName: string;
    enabled: boolean;
    /** ENC-1306: true when every live endpoint requires data
     * collection, so Provided routing sends `data_collection: allow`
     * (and the picker shows the disclosure chip). Absent = false. */
    requiresDataCollection?: boolean;
    contextLength: number;
    maxOutputTokens: number;
    capabilities: {
        vision: boolean;
        reasoning: boolean;
        tools: boolean;
    };
    pricing: {
        promptUsdPerMillion: number;
        completionUsdPerMillion: number;
        /** ENC-1044: optional cache-read rate (USD per million). Absent on
         * roster models until Remote Config publishes it; live-catalog
         * models carry OpenRouter's `input_cache_read` when published. */
        cacheReadUsdPerMillion?: number;
    };
}

export interface ProvidedRoster {
    roster: CatalogModel[];
    defaultEnabledIds: string[];
}

export const PROVIDED_MODELS_RC_PARAM = 'provided_models_json';

/** 5 minutes: bounds Remote Config template reads per instance. */
export const PROVIDED_ROSTER_CACHE_TTL_MS = 5 * 60 * 1000;

/** 30 seconds: after a failed fetch, suppress refetch until this backoff
 * expires so every proxy request does not re-call Remote Config. */
export const PROVIDED_ROSTER_FAILURE_BACKOFF_MS = 30 * 1000;

/** Parity bound with the Android parser's `Int` fields (ENC-1042). */
const MAX_ROSTER_INTEGER = 2147483647;

/** Where a resolved catalog model came from (ENC-1044). */
export type CatalogSource = 'roster' | 'live';

export type RosterResolution =
    | { kind: 'found'; model: CatalogModel }
    | { kind: 'disabled' }
    | { kind: 'not_found' }
    | { kind: 'unavailable' };

/** Neutral name for a catalog resolution from either source (ENC-1044);
 * the live resolver never yields `disabled`. `RosterResolution` stays
 * for existing roster callers. */
export type CatalogResolution = RosterResolution;

export interface ProvidedRosterSource {
    resolveCatalogModel(modelId: string): Promise<RosterResolution>;
}

export interface ProvidedRosterDeps {
    /** Returns the raw `provided_models_json` string, or undefined when absent. */
    fetchTemplateJson: () => Promise<string | undefined>;
    nowMs: () => number;
    ttlMs?: number;
}

/** Enabled-entries-only resolver over a parsed roster (the former catalog lookup). */
export function resolveCatalogModelFromRoster(
    roster: readonly CatalogModel[],
    modelId: string,
): CatalogModel | undefined {
    const model = roster.find((entry) => entry.modelId === modelId);
    return model && model.enabled ? model : undefined;
}

/**
 * Non-negative integers only (ENC-1042 parity rule with the Android
 * parser): `contextLength` and `maxOutputTokens` reject fractional
 * values on both sides and must fit the Android `Int` range;
 * pricing keeps the finite-number rule above.
 */
function isNonNegativeInteger(value: unknown): value is number {
    return (
        typeof value === 'number' &&
        Number.isInteger(value) &&
        value >= 0 &&
        value <= MAX_ROSTER_INTEGER
    );
}

function parseCatalogModel(row: unknown): CatalogModel | undefined {
    if (!isRecord(row)) {
        return undefined;
    }
    const { modelId, upstreamId, displayName, enabled, contextLength, maxOutputTokens } = row;
    if (
        typeof modelId !== 'string' ||
        modelId.length === 0 ||
        typeof upstreamId !== 'string' ||
        upstreamId.length === 0 ||
        typeof displayName !== 'string' ||
        displayName.length === 0 ||
        typeof enabled !== 'boolean' ||
        !isNonNegativeInteger(contextLength) ||
        !isNonNegativeInteger(maxOutputTokens)
    ) {
        return undefined;
    }
    const capabilities = row.capabilities;
    if (
        !isRecord(capabilities) ||
        typeof capabilities.vision !== 'boolean' ||
        typeof capabilities.reasoning !== 'boolean' ||
        typeof capabilities.tools !== 'boolean'
    ) {
        return undefined;
    }
    const pricing = row.pricing;
    if (!isRecord(pricing)) {
        return undefined;
    }
    const promptUsdPerMillion = nonNegativeFiniteNumber(pricing.promptUsdPerMillion);
    const completionUsdPerMillion = nonNegativeFiniteNumber(pricing.completionUsdPerMillion);
    if (promptUsdPerMillion === undefined || completionUsdPerMillion === undefined) {
        return undefined;
    }
    // ENC-1044: an invalid optional cache-read rate is dropped (field
    // omitted), never poisons the whole roster; the row keeps its
    // prompt/completion rates.
    const cacheReadUsdPerMillion = nonNegativeFiniteNumber(pricing.cacheReadUsdPerMillion);
    // ENC-1306: like the optional cache-read rate, a non-boolean
    // `requiresDataCollection` is dropped (read as false) and never
    // poisons the whole roster.
    const requiresDataCollection = row.requiresDataCollection === true;
    return {
        modelId,
        upstreamId,
        displayName,
        enabled,
        ...(requiresDataCollection ? { requiresDataCollection } : {}),
        contextLength,
        maxOutputTokens,
        capabilities: {
            vision: capabilities.vision,
            reasoning: capabilities.reasoning,
            tools: capabilities.tools,
        },
        pricing: {
            promptUsdPerMillion,
            completionUsdPerMillion,
            ...(cacheReadUsdPerMillion !== undefined
                ? { cacheReadUsdPerMillion }
                : {}),
        },
    };
}

/**
 * Parses the `provided_models_json` value. Returns undefined for any
 * malformed input (unparseable JSON, wrong types, non-finite numbers,
 * fractional `contextLength`/`maxOutputTokens`): callers treat that
 * as roster unavailable, never as an empty roster. An empty roster
 * array, a roster with no enabled entry, and a roster with duplicate
 * `modelId` values are also unavailable; an empty
 * `defaultEnabledIds` is valid.
 * Every row is validated fully before `enabled` resolution, matching
 * the Android parser (ENC-1042 parity).
 */
export function parseProvidedModelsJson(raw: unknown): ProvidedRoster | undefined {
    let parsed: unknown = raw;
    if (typeof raw === 'string') {
        try {
            parsed = JSON.parse(raw);
        } catch {
            return undefined;
        }
    }
    if (!isRecord(parsed) || !Array.isArray(parsed.roster) || !Array.isArray(parsed.defaultEnabledIds)) {
        return undefined;
    }
    if (parsed.roster.length === 0) {
        return undefined;
    }
    const roster: CatalogModel[] = [];
    const seenModelIds = new Set<string>();
    for (const row of parsed.roster) {
        const model = parseCatalogModel(row);
        if (model === undefined || seenModelIds.has(model.modelId)) {
            return undefined;
        }
        seenModelIds.add(model.modelId);
        roster.push(model);
    }
    if (!roster.some((model) => model.enabled)) {
        return undefined;
    }
    const defaultEnabledIds: string[] = [];
    for (const id of parsed.defaultEnabledIds) {
        if (typeof id !== 'string' || id.trim().length === 0) {
            return undefined;
        }
        defaultEnabledIds.push(id.trim());
    }
    return { roster, defaultEnabledIds };
}

export function createProvidedRosterSource(deps: ProvidedRosterDeps): ProvidedRosterSource {
    const ttlMs = deps.ttlMs ?? PROVIDED_ROSTER_CACHE_TTL_MS;
    let cached: { roster: ProvidedRoster; expiresAtMs: number } | undefined;
    let inFlight: Promise<ProvidedRoster | undefined> | undefined;
    let failureBackoffUntilMs = 0;

    const getRoster = async (): Promise<ProvidedRoster | undefined> => {
        if (cached && deps.nowMs() < cached.expiresAtMs) {
            return cached.roster;
        }
        if (inFlight) {
            return inFlight;
        }
        if (deps.nowMs() < failureBackoffUntilMs) {
            return cached?.roster;
        }
        inFlight = (async (): Promise<ProvidedRoster | undefined> => {
            try {
                const raw = await deps.fetchTemplateJson();
                const parsed = raw !== undefined ? parseProvidedModelsJson(raw) : undefined;
                if (parsed !== undefined) {
                    failureBackoffUntilMs = 0;
                    cached = { roster: parsed, expiresAtMs: deps.nowMs() + ttlMs };
                    return parsed;
                }
                // Malformed or absent: negatively cache briefly, then
                // serve last-known when we have it, else unavailable.
                failureBackoffUntilMs = deps.nowMs() + PROVIDED_ROSTER_FAILURE_BACKOFF_MS;
                logger.warn('provided roster: remote config param unavailable or malformed');
                return cached?.roster;
            } catch {
                failureBackoffUntilMs = deps.nowMs() + PROVIDED_ROSTER_FAILURE_BACKOFF_MS;
                logger.warn('provided roster: remote config fetch failed');
                return cached?.roster;
            } finally {
                inFlight = undefined;
            }
        })();
        return inFlight;
    };

    return {
        async resolveCatalogModel(modelId: string): Promise<RosterResolution> {
            const roster = await getRoster();
            if (roster === undefined) {
                return { kind: 'unavailable' };
            }
            // ENC-1044: a row that exists but is disabled resolves
            // `disabled` (never falls through to the live catalog);
            // an absent row resolves `not_found`.
            const entry = roster.roster.find((candidate) => candidate.modelId === modelId);
            if (!entry) {
                return { kind: 'not_found' };
            }
            return entry.enabled ? { kind: 'found', model: entry } : { kind: 'disabled' };
        },
    };
}

let defaultProvidedRosterSource: ProvidedRosterSource | undefined;

/**
 * Extracts a parameter's raw `defaultValue.value` from a Remote Config
 * template. Pure so the Admin SDK shape stays testable without the SDK.
 */
export function readRemoteConfigDefaultValue(
    template: unknown,
    paramName: string,
): unknown {
    if (!isRecord(template) || !isRecord(template.parameters)) {
        return undefined;
    }
    const parameter = template.parameters[paramName];
    if (!isRecord(parameter) || !isRecord(parameter.defaultValue)) {
        return undefined;
    }
    return parameter.defaultValue.value;
}

/**
 * Extracts the roster JSON from a Remote Config template
 * (ENC-1042). Only the parameter `defaultValue.value` counts:
 * conditional values are never evaluated here, so publishing must
 * set the parameter default to the roster JSON.
 */
export function extractProvidedModelsJson(template: unknown): string | undefined {
    const value = readRemoteConfigDefaultValue(template, PROVIDED_MODELS_RC_PARAM);
    return typeof value === 'string' ? value : undefined;
}

export function getDefaultProvidedRosterSource(): ProvidedRosterSource {
    defaultProvidedRosterSource ??= createProvidedRosterSource({
        fetchTemplateJson: async () => {
            const template = await admin.remoteConfig().getTemplate();
            return extractProvidedModelsJson(template);
        },
        nowMs: () => Date.now(),
    });
    return defaultProvidedRosterSource;
}
