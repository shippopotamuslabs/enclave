/**
 * ENC-1291: stale outbox record policy for `otelProxy`.
 *
 * Grafana Cloud Loki defaults `reject_old_samples_max_age` to 1w (168h / 7d).
 * Records strictly older than `nowMs - STALE_RECORD_MAX_AGE_MS` are dropped
 * with a bounded-enum counter rather than re-stamped with receive time, so
 * incident timelines remain accurate.
 *
 * Attribute hygiene check (ENC-1291): `otelProxy` forwards OTLP payloads to
 * Grafana Cloud's OTLP gateway without translating them to Loki push streams,
 * and never promotes reason codes or operation names into Loki stream labels.
 * The emitted drop counter uses only bounded enum attributes (`drop.reason`,
 * `drop.source`).
 *
 * ENC-1293 extends the same policy to spans on `/v1/traces`: spans older
 * than the same horizon are dropped per span (never re-stamped) with the
 * same cumulative counter mechanics and a Tempo horizon reason code. Span
 * names and attributes pass through verbatim sealed vocabulary only; the
 * proxy invents no free-text span data and never routes spans to Loki.
 */

export const STALE_RECORD_MAX_AGE_MS = 7 * 24 * 60 * 60 * 1000;
export const OUTBOX_DROPPED_INSTRUMENT = 'enclave.telemetry.outbox.dropped';
export const OUTBOX_DROP_REASON_STALE_PAST_LOKI_HORIZON = 'stale_past_loki_horizon';
export const OUTBOX_DROP_REASON_STALE_PAST_TEMPO_HORIZON = 'stale_past_tempo_horizon';
export const OUTBOX_DROP_SOURCE_PROXY = 'proxy';

/** The bounded `drop.reason` enum; callers must choose a value explicitly. */
export type OutboxDropReason =
    | typeof OUTBOX_DROP_REASON_STALE_PAST_LOKI_HORIZON
    | typeof OUTBOX_DROP_REASON_STALE_PAST_TEMPO_HORIZON;

const ZERO = BigInt(0);
const SEVEN = BigInt(7);
const THREE = BigInt(3);
const HEX_7F = BigInt(0x7f);
const HEX_80 = BigInt(0x80);
const MAX_FIELD_NUMBER = BigInt(0x1fff_ffff);
const NANOS_PER_MS = BigInt(1_000_000);
const UNSIGNED_INT_PATTERN = /^\d+$/;

const AGGREGATION_TEMPORALITY_CUMULATIVE = 2;

export interface StaleLogFilterResult {
    body: Buffer;
    droppedCount: number;
    keptCount: number;
    isEmpty: boolean;
}

/** Span filtering shares the log result shape and semantics (ENC-1293). */
export type StaleSpanFilterResult = StaleLogFilterResult;

export interface ProxyDropCounterSnapshot {
    cumulativeCount: number;
    startTimeUnixNano: string;
    timeUnixNano: string;
}

/**
 * Per-instance monotonic accumulator for the cumulative
 * `enclave.telemetry.outbox.dropped` counter. Grafana Cloud Mimir rejects
 * DELTA monotonic sums by default, and the Android SDK emits the same
 * instrument with CUMULATIVE temporality.
 */
export class ProxyDropCounterAccumulator {
    private totalDropped = 0;
    private startTimeUnixNano: string | null = null;

    record(droppedCount: number, nowMs: number): ProxyDropCounterSnapshot {
        const nowNs = (BigInt(nowMs) * NANOS_PER_MS).toString();
        if (this.startTimeUnixNano === null) {
            this.startTimeUnixNano = nowNs;
        }
        this.totalDropped += droppedCount;
        return {
            cumulativeCount: this.totalDropped,
            startTimeUnixNano: this.startTimeUnixNano,
            timeUnixNano: nowNs,
        };
    }

    reset(): void {
        this.totalDropped = 0;
        this.startTimeUnixNano = null;
    }
}

function cutoffUnixNano(nowMs: number): bigint {
    return BigInt(nowMs - STALE_RECORD_MAX_AGE_MS) * NANOS_PER_MS;
}

function passthrough(body: Buffer, keptCount = 0): StaleLogFilterResult {
    return { body, droppedCount: 0, keptCount, isEmpty: false };
}

function isRecord(value: unknown): value is Record<string, unknown> {
    return value !== null && typeof value === 'object' && !Array.isArray(value);
}

function logFailOpen(format: 'json' | 'protobuf', reason: string): void {
    console.warn(
        JSON.stringify({
            event: 'otel_proxy_stale_filter_failed_open',
            format,
            reason,
        }),
    );
}

function parseJsonUnixNano(value: unknown): bigint | null {
    if (typeof value === 'string') {
        const trimmed = value.trim();
        return UNSIGNED_INT_PATTERN.test(trimmed) ? BigInt(trimmed) : null;
    }
    if (typeof value === 'number' && Number.isFinite(value) && Number.isInteger(value) && value >= 0) {
        return BigInt(value);
    }
    return null;
}

interface JsonStaleSignalKeys {
    resourceKey: string;
    scopeKey: string;
    itemKey: string;
    /** Timestamp keys in priority order; the first usable value wins. */
    timeKeys: readonly string[];
}

const JSON_LOG_KEYS: JsonStaleSignalKeys = {
    resourceKey: 'resourceLogs',
    scopeKey: 'scopeLogs',
    itemKey: 'logRecords',
    timeKeys: ['timeUnixNano', 'observedTimeUnixNano'],
};

const JSON_TRACE_KEYS: JsonStaleSignalKeys = {
    resourceKey: 'resourceSpans',
    scopeKey: 'scopeSpans',
    itemKey: 'spans',
    timeKeys: ['startTimeUnixNano', 'endTimeUnixNano'],
};

function extractJsonItemTimeNs(item: unknown, timeKeys: readonly string[]): bigint | null {
    if (!isRecord(item)) {
        return null;
    }
    for (const key of timeKeys) {
        const tsNs = parseJsonUnixNano(item[key]);
        if (tsNs !== null && tsNs > ZERO) {
            return tsNs;
        }
    }
    return null;
}

interface JsonFilterResult<T> {
    items: T[];
    droppedCount: number;
    keptCount: number;
}

function filterJsonScopeItems(
    scope: unknown,
    cutoffNs: bigint,
    keys: JsonStaleSignalKeys,
): {
    value: unknown | null;
    droppedCount: number;
    keptCount: number;
} {
    if (!isRecord(scope) || !Array.isArray(scope[keys.itemKey])) {
        return { value: scope, droppedCount: 0, keptCount: 0 };
    }
    const items = scope[keys.itemKey] as unknown[];
    const keptItems: unknown[] = [];
    let droppedCount = 0;
    for (const item of items) {
        const tsNs = extractJsonItemTimeNs(item, keys.timeKeys);
        if (tsNs !== null && tsNs < cutoffNs) {
            droppedCount++;
        } else {
            keptItems.push(item);
        }
    }
    if (droppedCount === 0) {
        return { value: scope, droppedCount: 0, keptCount: keptItems.length };
    }
    if (keptItems.length === 0) {
        return { value: null, droppedCount, keptCount: 0 };
    }
    return { value: { ...scope, [keys.itemKey]: keptItems }, droppedCount, keptCount: keptItems.length };
}

function filterJsonResourceItems(
    resource: unknown,
    cutoffNs: bigint,
    keys: JsonStaleSignalKeys,
): {
    value: unknown | null;
    droppedCount: number;
    keptCount: number;
} {
    if (!isRecord(resource) || !Array.isArray(resource[keys.scopeKey])) {
        return { value: resource, droppedCount: 0, keptCount: 0 };
    }
    const scopes = resource[keys.scopeKey] as unknown[];
    const result = filterJsonContainer(scopes, (s) => filterJsonScopeItems(s, cutoffNs, keys));
    if (result.droppedCount === 0) {
        return { value: resource, droppedCount: 0, keptCount: result.keptCount };
    }
    if (result.items.length === 0) {
        return { value: null, droppedCount: result.droppedCount, keptCount: 0 };
    }
    return {
        value: { ...resource, [keys.scopeKey]: result.items },
        droppedCount: result.droppedCount,
        keptCount: result.keptCount,
    };
}

function filterJsonContainer(
    entries: unknown[],
    filterEntry: (entry: unknown) => { value: unknown | null; droppedCount: number; keptCount: number },
): JsonFilterResult<unknown> {
    const items: unknown[] = [];
    let droppedCount = 0;
    let keptCount = 0;
    for (const entry of entries) {
        const filtered = filterEntry(entry);
        droppedCount += filtered.droppedCount;
        keptCount += filtered.keptCount;
        if (filtered.value !== null) {
            items.push(filtered.value);
        }
    }
    return { items, droppedCount, keptCount };
}

function filterStaleJson(body: Buffer, nowMs: number, keys: JsonStaleSignalKeys): StaleLogFilterResult {
    let parsed: unknown;
    try {
        parsed = JSON.parse(body.toString('utf8'));
    } catch (error) {
        if (error instanceof SyntaxError) {
            logFailOpen('json', 'malformed_json');
            return passthrough(body);
        }
        throw error;
    }
    if (!isRecord(parsed) || !Array.isArray(parsed[keys.resourceKey])) {
        return passthrough(body);
    }

    const resources = parsed[keys.resourceKey] as unknown[];
    const cutoffNs = cutoffUnixNano(nowMs);
    const result = filterJsonContainer(resources, (r) => filterJsonResourceItems(r, cutoffNs, keys));
    if (result.droppedCount === 0) {
        return passthrough(body, result.keptCount);
    }
    return {
        body: Buffer.from(JSON.stringify({ ...parsed, [keys.resourceKey]: result.items }), 'utf8'),
        droppedCount: result.droppedCount,
        keptCount: result.keptCount,
        isEmpty: result.items.length === 0,
    };
}

/**
 * Filters stale records out of an OTLP JSON `ExportLogsServiceRequest`.
 * Missing/zero/unparseable timestamps pass through unchanged (never re-stamped).
 * When no records are dropped, returns the original raw buffer untouched.
 */
export function filterStaleJsonLogs(body: Buffer, nowMs: number): StaleLogFilterResult {
    return filterStaleJson(body, nowMs, JSON_LOG_KEYS);
}

/**
 * Filters stale spans out of an OTLP JSON `ExportTraceServiceRequest`.
 * A span's `startTimeUnixNano` is its occurrence time (falling back to
 * `endTimeUnixNano`); missing/zero/unparseable timestamps pass through
 * unchanged (never re-stamped), exactly as for logs.
 */
export function filterStaleJsonTraces(body: Buffer, nowMs: number): StaleSpanFilterResult {
    return filterStaleJson(body, nowMs, JSON_TRACE_KEYS);
}


class MalformedProtobufError extends Error {
    constructor() {
        super('Malformed protobuf wire format');
    }
}

interface ProtoFieldRange {
    fieldNumber: number;
    wireType: number;
    fieldStart: number;
    tagEnd: number;
    valueStart: number;
    valueEnd: number;
}

function readVarint(buf: Buffer, start: number, end: number): { value: bigint; nextPos: number } {
    let result = ZERO;
    let shift = ZERO;
    let pos = start;
    for (let i = 0; i < 10; i++) {
        if (pos >= end) {
            throw new MalformedProtobufError();
        }
        const byte = buf[pos++];
        if (i === 9 && byte > 1) {
            throw new MalformedProtobufError();
        }
        result |= BigInt(byte & 0x7f) << shift;
        if ((byte & 0x80) === 0) {
            return { value: result, nextPos: pos };
        }
        shift += SEVEN;
    }
    throw new MalformedProtobufError();
}

function readFieldRange(buf: Buffer, pos: number, end: number): ProtoFieldRange {
    const fieldStart = pos;
    const tag = readVarint(buf, pos, end);
    const tagEnd = tag.nextPos;
    const wireType = Number(tag.value & SEVEN);
    const fieldNumberBig = tag.value >> THREE;
    if (fieldNumberBig <= ZERO || fieldNumberBig > MAX_FIELD_NUMBER) {
        throw new MalformedProtobufError();
    }
    const fieldNumber = Number(fieldNumberBig);

    let valueStart = tagEnd;
    let valueEnd: number;
    switch (wireType) {
        case 0:
            valueEnd = readVarint(buf, tagEnd, end).nextPos;
            break;
        case 1:
            valueEnd = tagEnd + 8;
            if (valueEnd > end) {
                throw new MalformedProtobufError();
            }
            break;
        case 2: {
            const lenVarint = readVarint(buf, tagEnd, end);
            valueStart = lenVarint.nextPos;
            if (lenVarint.value < ZERO || BigInt(valueStart) + lenVarint.value > BigInt(end)) {
                throw new MalformedProtobufError();
            }
            valueEnd = valueStart + Number(lenVarint.value);
            break;
        }
        case 5:
            valueEnd = tagEnd + 4;
            if (valueEnd > end) {
                throw new MalformedProtobufError();
            }
            break;
        default:
            throw new MalformedProtobufError();
    }
    return { fieldNumber, wireType, fieldStart, tagEnd, valueStart, valueEnd };
}

function encodeVarint(value: number): Buffer {
    if (!Number.isSafeInteger(value) || value < 0) {
        throw new MalformedProtobufError();
    }
    const bytes: number[] = [];
    let remaining = BigInt(value);
    while (remaining >= HEX_80) {
        bytes.push(Number((remaining & HEX_7F) | HEX_80));
        remaining >>= SEVEN;
    }
    bytes.push(Number(remaining));
    return Buffer.from(bytes);
}

function wrapLengthDelimited(tagBytes: Buffer, payload: Buffer): Buffer {
    return Buffer.concat([tagBytes, encodeVarint(payload.byteLength), payload]);
}

function extractProtobufItemTimeNs(
    buf: Buffer,
    start: number,
    end: number,
    fieldNumbers: readonly [number, number],
): bigint | null {
    let primaryTimeUnixNano: bigint | null = null;
    let fallbackTimeUnixNano: bigint | null = null;
    let pos = start;
    while (pos < end) {
        const field = readFieldRange(buf, pos, end);
        pos = field.valueEnd;
        if (field.fieldNumber === fieldNumbers[0]) {
            if (field.wireType !== 1) {
                throw new MalformedProtobufError();
            }
            primaryTimeUnixNano = buf.readBigUInt64LE(field.valueStart);
        } else if (field.fieldNumber === fieldNumbers[1]) {
            if (field.wireType !== 1) {
                throw new MalformedProtobufError();
            }
            fallbackTimeUnixNano = buf.readBigUInt64LE(field.valueStart);
        }
    }
    if (primaryTimeUnixNano !== null && primaryTimeUnixNano > ZERO) {
        return primaryTimeUnixNano;
    }
    if (fallbackTimeUnixNano !== null && fallbackTimeUnixNano > ZERO) {
        return fallbackTimeUnixNano;
    }
    return null;
}

type ProtoElementResult =
    | { action: 'drop'; droppedCount: number }
    | { action: 'keep'; payload?: Buffer; droppedCount: number; keptCount: number };

interface ProtoFilterResult {
    payload: Buffer;
    droppedCount: number;
    keptCount: number;
    isEmpty: boolean;
}

function filterRepeatedMessageField(
    buf: Buffer,
    start: number,
    end: number,
    targetFieldNumber: number,
    filterElement: (buf: Buffer, elemStart: number, elemEnd: number) => ProtoElementResult,
): ProtoFilterResult {
    const chunks: Buffer[] = [];
    let droppedCount = 0;
    let keptCount = 0;
    let pos = start;
    while (pos < end) {
        const field = readFieldRange(buf, pos, end);
        pos = field.valueEnd;
        if (field.fieldNumber === targetFieldNumber) {
            if (field.wireType !== 2) {
                throw new MalformedProtobufError();
            }
            const elem = filterElement(buf, field.valueStart, field.valueEnd);
            droppedCount += elem.droppedCount;
            if (elem.action === 'drop') {
                continue;
            }
            keptCount += elem.keptCount;
            if (elem.payload !== undefined) {
                chunks.push(wrapLengthDelimited(buf.subarray(field.fieldStart, field.tagEnd), elem.payload));
                continue;
            }
        }
        chunks.push(buf.subarray(field.fieldStart, field.valueEnd));
    }
    if (droppedCount === 0) {
        return { payload: buf.subarray(start, end), droppedCount: 0, keptCount, isEmpty: chunks.length === 0 };
    }
    return {
        payload: Buffer.concat(chunks),
        droppedCount,
        keptCount,
        isEmpty: chunks.length === 0,
    };
}

function filterProtobufContainer(
    buf: Buffer,
    start: number,
    end: number,
    targetFieldNumber: number,
    filterChild: (buf: Buffer, elemStart: number, elemEnd: number) => ProtoElementResult,
): ProtoElementResult {
    const res = filterRepeatedMessageField(buf, start, end, targetFieldNumber, filterChild);
    if (res.droppedCount > 0 && res.isEmpty) {
        return { action: 'drop', droppedCount: res.droppedCount };
    }
    return {
        action: 'keep',
        payload: res.droppedCount > 0 ? res.payload : undefined,
        droppedCount: res.droppedCount,
        keptCount: res.keptCount,
    };
}

/**
 * Minimal zero-dependency protobuf wire-format filter for
 * `opentelemetry.proto.collector.logs.v1.ExportLogsServiceRequest`.
 *
 * Navigates field 1 (`resource_logs`) -> field 2 (`scope_logs`) ->
 * field 2 (`log_records`) -> field 1 (`time_unix_nano`, fixed64) /
 * field 11 (`observed_time_unix_nano`, fixed64).
 *
 * All kept fields are preserved byte-for-byte without decoding or re-stamping.
 * Malformed protobuf bytes fail open (forwarded unchanged).
 */
function filterStaleProtobuf(
    body: Buffer,
    nowMs: number,
    timeFieldNumbers: readonly [number, number],
): StaleLogFilterResult {
    const cutoffNs = cutoffUnixNano(nowMs);
    const filterItem = (buf: Buffer, start: number, end: number): ProtoElementResult => {
        const tsNs = extractProtobufItemTimeNs(buf, start, end, timeFieldNumbers);
        if (tsNs !== null && tsNs < cutoffNs) {
            return { action: 'drop', droppedCount: 1 };
        }
        return { action: 'keep', droppedCount: 0, keptCount: 1 };
    };
    const filterScope = (buf: Buffer, start: number, end: number): ProtoElementResult =>
        filterProtobufContainer(buf, start, end, 2, filterItem);
    const filterResource = (buf: Buffer, start: number, end: number): ProtoElementResult =>
        filterProtobufContainer(buf, start, end, 2, filterScope);

    try {
        const result = filterRepeatedMessageField(body, 0, body.byteLength, 1, filterResource);
        if (result.droppedCount === 0) {
            return passthrough(body, result.keptCount);
        }
        return {
            body: result.payload,
            droppedCount: result.droppedCount,
            keptCount: result.keptCount,
            isEmpty: result.isEmpty,
        };
    } catch (error) {
        if (error instanceof MalformedProtobufError || error instanceof RangeError) {
            logFailOpen('protobuf', 'malformed_protobuf');
            return passthrough(body);
        }
        throw error;
    }
}

export function filterStaleProtobufLogs(body: Buffer, nowMs: number): StaleLogFilterResult {
    return filterStaleProtobuf(body, nowMs, [1, 11]);
}

/**
 * Minimal zero-dependency protobuf wire-format filter for
 * `opentelemetry.proto.collector.trace.v1.ExportTraceServiceRequest`.
 *
 * Navigates field 1 (`resource_spans`) -> field 2 (`scope_spans`) ->
 * field 2 (`spans`) -> field 7 (`start_time_unix_nano`, fixed64) /
 * field 8 (`end_time_unix_nano`, fixed64). All kept fields are preserved
 * byte-for-byte without decoding or re-stamping. Malformed protobuf bytes
 * fail open (forwarded unchanged), exactly as for logs.
 *
 * An all-stale batch counts as empty even when resource/scope fields remain
 * (matching the JSON skip), so the handler posts only the drop counter.
 */
export function filterStaleProtobufTraces(body: Buffer, nowMs: number): StaleSpanFilterResult {
    const result = filterStaleProtobuf(body, nowMs, [7, 8]);
    if (result.droppedCount > 0 && result.keptCount === 0) {
        return { ...result, isEmpty: true };
    }
    return result;
}

export function filterStaleTraces(body: Buffer, contentType: string, nowMs: number): StaleSpanFilterResult {
    if (contentType === 'application/json') {
        return filterStaleJsonTraces(body, nowMs);
    }
    if (contentType === 'application/x-protobuf') {
        return filterStaleProtobufTraces(body, nowMs);
    }
    return passthrough(body);
}

export function filterStaleLogs(body: Buffer, contentType: string, nowMs: number): StaleLogFilterResult {
    if (contentType === 'application/json') {
        return filterStaleJsonLogs(body, nowMs);
    }
    if (contentType === 'application/x-protobuf') {
        return filterStaleProtobufLogs(body, nowMs);
    }
    return passthrough(body);
}

/**
 * Builds an OTLP/HTTP JSON `ExportMetricsServiceRequest` recording cumulative
 * dropped stale outbox records with strictly bounded enum attributes.
 */
export function buildProxyDropCounterPayload(
    snapshot: ProxyDropCounterSnapshot,
    dropReason: OutboxDropReason,
): Buffer {
    const payload = {
        resourceMetrics: [
            {
                resource: {
                    attributes: [
                        { key: 'service.name', value: { stringValue: 'enclave-otel-proxy' } },
                    ],
                },
                scopeMetrics: [
                    {
                        scope: { name: 'enclave.otel_proxy' },
                        metrics: [
                            {
                                name: OUTBOX_DROPPED_INSTRUMENT,
                                unit: '1',
                                description: 'Enclave telemetry outbox records dropped',
                                sum: {
                                    aggregationTemporality: AGGREGATION_TEMPORALITY_CUMULATIVE,
                                    isMonotonic: true,
                                    dataPoints: [
                                        {
                                            attributes: [
                                                {
                                                    key: 'drop.reason',
                                                    value: { stringValue: dropReason },
                                                },
                                                {
                                                    key: 'drop.source',
                                                    value: { stringValue: OUTBOX_DROP_SOURCE_PROXY },
                                                },
                                            ],
                                            startTimeUnixNano: snapshot.startTimeUnixNano,
                                            timeUnixNano: snapshot.timeUnixNano,
                                            asInt: String(snapshot.cumulativeCount),
                                        },
                                    ],
                                },
                            },
                        ],
                    },
                ],
            },
        ],
    };
    return Buffer.from(JSON.stringify(payload), 'utf8');
}
