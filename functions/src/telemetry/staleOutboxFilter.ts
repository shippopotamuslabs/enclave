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

export interface StaleLogFilterResult {
    body: Buffer;
    droppedCount: number;
    keptCount: number;
    modified: boolean;
}

function cutoffUnixNano(nowMs: number): bigint {
    return BigInt(nowMs - STALE_RECORD_MAX_AGE_MS) * NANOS_PER_MS;
}

function passthrough(body: Buffer, keptCount = 0): StaleLogFilterResult {
    return { body, droppedCount: 0, keptCount, modified: false };
}

function parseJsonUnixNano(value: unknown): bigint | null {
    if (typeof value === 'string') {
        const trimmed = value.trim();
        if (!UNSIGNED_INT_PATTERN.test(trimmed)) {
            return null;
        }
        return BigInt(trimmed);
    }
    if (typeof value === 'number' && Number.isFinite(value) && Number.isInteger(value) && value >= 0) {
        return BigInt(value);
    }
    return null;
}

function extractJsonLogRecordTimeNs(record: unknown): bigint | null {
    if (record === null || typeof record !== 'object') {
        return null;
    }
    const obj = record as Record<string, unknown>;
    const timeNs = parseJsonUnixNano(obj.timeUnixNano);
    if (timeNs !== null && timeNs > ZERO) {
        return timeNs;
    }
    const observedNs = parseJsonUnixNano(obj.observedTimeUnixNano);
    if (observedNs !== null && observedNs > ZERO) {
        return observedNs;
    }
    return null;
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
    } catch {
        return passthrough(body);
    }
    if (parsed === null || typeof parsed !== 'object' || Array.isArray(parsed)) {
        return passthrough(body);
    }
    const root = parsed as Record<string, unknown>;
    if (!Array.isArray(root.resourceLogs)) {
        return passthrough(body);
    }

    const cutoffNs = cutoffUnixNano(nowMs);
    let droppedCount = 0;
    let keptCount = 0;
    const keptResourceLogs: unknown[] = [];

    for (const rl of root.resourceLogs) {
        if (rl === null || typeof rl !== 'object' || Array.isArray(rl)) {
            keptResourceLogs.push(rl);
            continue;
        }
        const rlObj = rl as Record<string, unknown>;
        if (!Array.isArray(rlObj.scopeLogs)) {
            keptResourceLogs.push(rl);
            continue;
        }

        let droppedInResource = 0;
        let keptInResource = 0;
        const keptScopeLogs: unknown[] = [];

        for (const sl of rlObj.scopeLogs) {
            if (sl === null || typeof sl !== 'object' || Array.isArray(sl)) {
                keptScopeLogs.push(sl);
                continue;
            }
            const slObj = sl as Record<string, unknown>;
            if (!Array.isArray(slObj.logRecords)) {
                keptScopeLogs.push(sl);
                continue;
            }

            let droppedInScope = 0;
            const keptRecords: unknown[] = [];
            for (const rec of slObj.logRecords) {
                const tsNs = extractJsonLogRecordTimeNs(rec);
                if (tsNs !== null && tsNs < cutoffNs) {
                    droppedInScope++;
                } else {
                    keptRecords.push(rec);
                }
            }

            droppedInResource += droppedInScope;
            keptInResource += keptRecords.length;
            if (droppedInScope > 0) {
                if (keptRecords.length > 0) {
                    keptScopeLogs.push({ ...slObj, logRecords: keptRecords });
                }
            } else {
                keptScopeLogs.push(sl);
            }
        }

        droppedCount += droppedInResource;
        keptCount += keptInResource;
        if (droppedInResource > 0) {
            if (keptScopeLogs.length > 0) {
                keptResourceLogs.push({ ...rlObj, scopeLogs: keptScopeLogs });
            }
        } else {
            keptResourceLogs.push(rl);
        }
    }

    if (droppedCount === 0) {
        return passthrough(body, keptCount);
    }

    return {
        body: Buffer.from(JSON.stringify({ ...root, resourceLogs: keptResourceLogs }), 'utf8'),
        droppedCount,
        keptCount,
        modified: true,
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
    nextPos: number;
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

    switch (wireType) {
        case 0: {
            const varint = readVarint(buf, tagEnd, end);
            return {
                fieldNumber,
                wireType,
                fieldStart,
                tagEnd,
                valueStart: tagEnd,
                valueEnd: varint.nextPos,
                nextPos: varint.nextPos,
            };
        }
        case 1: {
            const valueEnd = tagEnd + 8;
            if (valueEnd > end) {
                throw new MalformedProtobufError();
            }
            return {
                fieldNumber,
                wireType,
                fieldStart,
                tagEnd,
                valueStart: tagEnd,
                valueEnd,
                nextPos: valueEnd,
            };
        }
        case 2: {
            const lenVarint = readVarint(buf, tagEnd, end);
            const valueStart = lenVarint.nextPos;
            const len = lenVarint.value;
            if (len < ZERO || BigInt(valueStart) + len > BigInt(end)) {
                throw new MalformedProtobufError();
            }
            const valueEnd = valueStart + Number(len);
            return {
                fieldNumber,
                wireType,
                fieldStart,
                tagEnd,
                valueStart,
                valueEnd,
                nextPos: valueEnd,
            };
        }
        case 5: {
            const valueEnd = tagEnd + 4;
            if (valueEnd > end) {
                throw new MalformedProtobufError();
            }
            return {
                fieldNumber,
                wireType,
                fieldStart,
                tagEnd,
                valueStart: tagEnd,
                valueEnd,
                nextPos: valueEnd,
            };
        }
        default:
            throw new MalformedProtobufError();
    }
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
        pos = field.nextPos;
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

interface ProtoFilterSlice {
    payload: Buffer;
    droppedCount: number;
    keptCount: number;
    modified: boolean;
}

function filterScopeLogs(buf: Buffer, start: number, end: number, cutoffNs: bigint): ProtoFilterSlice {
    const chunks: Buffer[] = [];
    let droppedCount = 0;
    let keptCount = 0;
    let pos = start;
    while (pos < end) {
        const field = readFieldRange(buf, pos, end);
        pos = field.nextPos;
        if (field.fieldNumber === 2) {
            if (field.wireType !== 2) {
                throw new MalformedProtobufError();
            }
            const tsNs = extractProtobufLogRecordTimeNs(buf, field.valueStart, field.valueEnd);
            if (tsNs !== null && tsNs < cutoffNs) {
                droppedCount++;
                continue;
            }
            keptCount++;
        }
        chunks.push(buf.subarray(field.fieldStart, field.nextPos));
    }
    if (droppedCount === 0) {
        return { payload: buf.subarray(start, end), droppedCount: 0, keptCount, modified: false };
    }
    return { payload: Buffer.concat(chunks), droppedCount, keptCount, modified: true };
}

function filterResourceLogs(buf: Buffer, start: number, end: number, cutoffNs: bigint): ProtoFilterSlice {
    const chunks: Buffer[] = [];
    let droppedCount = 0;
    let keptCount = 0;
    let pos = start;
    while (pos < end) {
        const field = readFieldRange(buf, pos, end);
        pos = field.nextPos;
        if (field.fieldNumber === 2) {
            if (field.wireType !== 2) {
                throw new MalformedProtobufError();
            }
            const scopeRes = filterScopeLogs(buf, field.valueStart, field.valueEnd, cutoffNs);
            droppedCount += scopeRes.droppedCount;
            keptCount += scopeRes.keptCount;
            if (scopeRes.droppedCount > 0) {
                if (scopeRes.keptCount > 0) {
                    chunks.push(wrapLengthDelimited(buf.subarray(field.fieldStart, field.tagEnd), scopeRes.payload));
                }
                continue;
            }
        }
        chunks.push(buf.subarray(field.fieldStart, field.nextPos));
    }
    if (droppedCount === 0) {
        return { payload: buf.subarray(start, end), droppedCount: 0, keptCount, modified: false };
    }
    return { payload: Buffer.concat(chunks), droppedCount, keptCount, modified: true };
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
    try {
        const chunks: Buffer[] = [];
        let droppedCount = 0;
        let keptCount = 0;
        let pos = 0;
        while (pos < body.byteLength) {
            const field = readFieldRange(body, pos, body.byteLength);
            pos = field.nextPos;
            if (field.fieldNumber === 1) {
                if (field.wireType !== 2) {
                    throw new MalformedProtobufError();
                }
                const resourceRes = filterResourceLogs(body, field.valueStart, field.valueEnd, cutoffNs);
                droppedCount += resourceRes.droppedCount;
                keptCount += resourceRes.keptCount;
                if (resourceRes.droppedCount > 0) {
                    if (resourceRes.keptCount > 0) {
                        chunks.push(
                            wrapLengthDelimited(body.subarray(field.fieldStart, field.tagEnd), resourceRes.payload),
                        );
                    }
                    continue;
                }
            }
            chunks.push(body.subarray(field.fieldStart, field.nextPos));
        }
        if (droppedCount === 0) {
            return passthrough(body, keptCount);
        }
        return {
            body: Buffer.concat(chunks),
            droppedCount,
            keptCount,
            modified: true,
        };
    } catch {
        return passthrough(body);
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
 * Builds an OTLP/HTTP JSON `ExportMetricsServiceRequest` recording dropped
 * stale outbox records with strictly bounded enum attributes. The counter
 * timestamp is `nowMs` (when the drop itself occurred).
 */
export function buildProxyDropCounterPayload(droppedCount: number, nowMs: number): Buffer {
    const nowNs = (BigInt(nowMs) * NANOS_PER_MS).toString();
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
                                    aggregationTemporality: 1, // DELTA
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
                                            startTimeUnixNano: nowNs,
                                            timeUnixNano: nowNs,
                                            asInt: String(droppedCount),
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
