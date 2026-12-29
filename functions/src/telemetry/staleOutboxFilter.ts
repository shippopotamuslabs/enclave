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
 */

export const STALE_RECORD_MAX_AGE_MS = 7 * 24 * 60 * 60 * 1000;
export const OUTBOX_DROPPED_INSTRUMENT = 'enclave.telemetry.outbox.dropped';
export const OUTBOX_DROP_REASON_STALE_PAST_LOKI_HORIZON = 'stale_past_loki_horizon';
export const OUTBOX_DROP_SOURCE_PROXY = 'proxy';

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

function extractJsonLogRecordTimeNs(record: unknown): bigint | null {
    if (!isRecord(record)) {
        return null;
    }
    const timeNs = parseJsonUnixNano(record.timeUnixNano);
    if (timeNs !== null && timeNs > ZERO) {
        return timeNs;
    }
    const observedNs = parseJsonUnixNano(record.observedTimeUnixNano);
    if (observedNs !== null && observedNs > ZERO) {
        return observedNs;
    }
    return null;
}

interface JsonFilterResult<T> {
    items: T[];
    droppedCount: number;
    keptCount: number;
}

function filterJsonScopeLogs(scopeLog: unknown, cutoffNs: bigint): {
    value: unknown | null;
    droppedCount: number;
    keptCount: number;
} {
    if (!isRecord(scopeLog) || !Array.isArray(scopeLog.logRecords)) {
        return { value: scopeLog, droppedCount: 0, keptCount: 0 };
    }
    const keptRecords: unknown[] = [];
    let droppedCount = 0;
    for (const rec of scopeLog.logRecords) {
        const tsNs = extractJsonLogRecordTimeNs(rec);
        if (tsNs !== null && tsNs < cutoffNs) {
            droppedCount++;
        } else {
            keptRecords.push(rec);
        }
    }
    if (droppedCount === 0) {
        return { value: scopeLog, droppedCount: 0, keptCount: keptRecords.length };
    }
    if (keptRecords.length === 0) {
        return { value: null, droppedCount, keptCount: 0 };
    }
    return { value: { ...scopeLog, logRecords: keptRecords }, droppedCount, keptCount: keptRecords.length };
}

function filterJsonResourceLogs(resourceLog: unknown, cutoffNs: bigint): {
    value: unknown | null;
    droppedCount: number;
    keptCount: number;
} {
    if (!isRecord(resourceLog) || !Array.isArray(resourceLog.scopeLogs)) {
        return { value: resourceLog, droppedCount: 0, keptCount: 0 };
    }
    const result = filterJsonContainer(resourceLog.scopeLogs, (sl) => filterJsonScopeLogs(sl, cutoffNs));
    if (result.droppedCount === 0) {
        return { value: resourceLog, droppedCount: 0, keptCount: result.keptCount };
    }
    if (result.items.length === 0) {
        return { value: null, droppedCount: result.droppedCount, keptCount: 0 };
    }
    return {
        value: { ...resourceLog, scopeLogs: result.items },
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

/**
 * Filters stale records out of an OTLP JSON `ExportLogsServiceRequest`.
 * Missing/zero/unparseable timestamps pass through unchanged (never re-stamped).
 * When no records are dropped, returns the original raw buffer untouched.
 */
export function filterStaleJsonLogs(body: Buffer, nowMs: number): StaleLogFilterResult {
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
    if (!isRecord(parsed) || !Array.isArray(parsed.resourceLogs)) {
        return passthrough(body);
    }

    const cutoffNs = cutoffUnixNano(nowMs);
    const result = filterJsonContainer(parsed.resourceLogs, (rl) => filterJsonResourceLogs(rl, cutoffNs));
    if (result.droppedCount === 0) {
        return passthrough(body, result.keptCount);
    }
    return {
        body: Buffer.from(JSON.stringify({ ...parsed, resourceLogs: result.items }), 'utf8'),
        droppedCount: result.droppedCount,
        keptCount: result.keptCount,
        isEmpty: result.items.length === 0,
    };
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

function extractProtobufLogRecordTimeNs(buf: Buffer, start: number, end: number): bigint | null {
    let timeUnixNano: bigint | null = null;
    let observedTimeUnixNano: bigint | null = null;
    let pos = start;
    while (pos < end) {
        const field = readFieldRange(buf, pos, end);
        pos = field.valueEnd;
        if (field.fieldNumber === 1) {
            if (field.wireType !== 1) {
                throw new MalformedProtobufError();
            }
            timeUnixNano = buf.readBigUInt64LE(field.valueStart);
        } else if (field.fieldNumber === 11) {
            if (field.wireType !== 1) {
                throw new MalformedProtobufError();
            }
            observedTimeUnixNano = buf.readBigUInt64LE(field.valueStart);
        }
    }
    if (timeUnixNano !== null && timeUnixNano > ZERO) {
        return timeUnixNano;
    }
    if (observedTimeUnixNano !== null && observedTimeUnixNano > ZERO) {
        return observedTimeUnixNano;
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
export function filterStaleProtobufLogs(body: Buffer, nowMs: number): StaleLogFilterResult {
    const cutoffNs = cutoffUnixNano(nowMs);
    const filterLogRecord = (buf: Buffer, start: number, end: number): ProtoElementResult => {
        const tsNs = extractProtobufLogRecordTimeNs(buf, start, end);
        if (tsNs !== null && tsNs < cutoffNs) {
            return { action: 'drop', droppedCount: 1 };
        }
        return { action: 'keep', droppedCount: 0, keptCount: 1 };
    };
    const filterScopeLogs = (buf: Buffer, start: number, end: number): ProtoElementResult =>
        filterProtobufContainer(buf, start, end, 2, filterLogRecord);
    const filterResourceLogs = (buf: Buffer, start: number, end: number): ProtoElementResult =>
        filterProtobufContainer(buf, start, end, 2, filterScopeLogs);

    try {
        const result = filterRepeatedMessageField(body, 0, body.byteLength, 1, filterResourceLogs);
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
export function buildProxyDropCounterPayload(snapshot: ProxyDropCounterSnapshot): Buffer {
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
                                                    value: { stringValue: OUTBOX_DROP_REASON_STALE_PAST_LOKI_HORIZON },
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
