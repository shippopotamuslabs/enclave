import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { assertUserEntitled } from '../entitlement/assertEntitled';
import {
    CallableRateLimiter,
    enforceCallableRateLimit,
    FAL_MODEL_CATALOG_RATE_LIMIT,
} from '../security/callableGuard';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
    sendError,
    verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
import { KmsEnvelopeClient, openByokApiKey } from './byokKms';
import { byokMediaAuthHeader } from './byokProviderMatrix';
import {
    getDefaultByokKms,
    getDefaultByokStore,
    isRecord,
    nonNegativeFiniteNumber,
    parseRequestJson,
    runByokGate,
    trimmedValidByokApiKey,
} from './byokShared';
import { ByokVaultStore } from './byokVaultStore';
import { isValidCredentialId } from './credentialId';
import { FAL_API_KEY_SECRET, isValidFalModelId, readBoundedErrorSnippet } from './falMediaShared';
import { secretValue } from './providedPipeline';
import { LEDGER_API_SERVICE_ACCOUNT } from './usageLedgerApi';

/**
 * ENC-1027 / ENC-1328: Producer for fal.ai model discovery and single-model
 * OpenAPI descriptors backed by fal's Platform API (`GET https://api.fal.ai/v1/models`).
 *
 * Interactive modes:
 * - Browse (no `modelId`, no `query`): one metadata-only trending page
 *   (`sort=relevant`, no OpenAPI expansion, no cursor pagination).
 * - Search (`query` present, no `modelId`): one bounded metadata-only page.
 *   Provided (`server_secret`) searches the published catalog blob for
 *   `status=active`; BYOK branches and `status=deprecated` use Fal search mode.
 * - Schema (`modelId` present): the only interactive call that sets
 *   `expand=openapi-3.0`, returning full input/output schemas.
 *
 * Key selection (Sean's ENC-1027 direction):
 * - BYOK vaulted (`credentialId` present): unwrap the caller's `fal`
 *   vault credential in-process and query fal with it.
 * - BYOK just-typed (`apiKey` present, pre-enrollment): validate and
 *   query fal with it in memory only.
 * - Provided (neither present): query fal with the server-held
 *   `FAL_API_KEY` secret (503 `catalog_not_configured` when unset).
 *
 * Uses its own `FAL_MODEL_CATALOG_RATE_LIMIT` bucket (never `inferenceProxy`).
 * Both own-bucket and upstream 429 responses mark `X-Enclave-Rate-Limit-Source`
 * and log which limiter fired.
 */

export const FAL_MODELS_API_URL = 'https://api.fal.ai/v1/models';
const FAL_CATALOG_TIMEOUT_MS = 30_000;
// Interactive browse/search requests are metadata-only (no OpenAPI expansion),
// so they are not constrained to Fal's limit=10 cap for expanded queries.
const DEFAULT_LIST_LIMIT = 20;
const MAX_LIST_LIMIT = 50;
const MAX_CATEGORY_CHARS = 64;
const MAX_QUERY_CHARS = 256;
const CATEGORY_PATTERN = /^[a-z0-9-]+$/;
const ALLOWED_FAL_STATUSES = new Set<FalModelStatus>(['active', 'deprecated']);
// ASCII control characters.
const CONTROL_CHAR_PATTERN = /[\u0000-\u001f\u007f]/;

export type FalModelStatus = 'active' | 'deprecated';

const REFERENCE_IMAGE_FIELD_CANDIDATES = [
    'image_url',
    'image_urls',
    'image',
    'reference_image',
    'reference_image_url',
    'reference_image_urls',
    'start_image_url',
    'input_image',
] as const;

export type FalImageInputRequirement = 'NONE' | 'OPTIONAL' | 'REQUIRED';
export type FalOutputMediaKind = 'VIDEO' | 'IMAGE' | 'AUDIO' | 'ANY';
export type FalMediaTask = 'TEXT_TO_IMAGE' | 'EDIT_IMAGE' | 'TEXT_TO_VIDEO' | 'IMAGE_TO_VIDEO';

export interface FalReferenceImageField {
    name: string;
    nestedUrlObject: boolean;
    isArray: boolean;
}

export interface FalIntRange {
    min: number;
    max: number;
}

export interface FalModelInputSchema {
    aspectRatioOptions: string[];
    resolutionOptions: string[];
    videoDurationSeconds: number[];
    videoDurationTokens: string[];
    numImagesRange?: FalIntRange;
    musicDurationRange?: FalIntRange;
    musicTempoRange?: FalIntRange;
    imageInput: FalImageInputRequirement;
    referenceImageField?: FalReferenceImageField;
}

export interface FalOutputMediaUrlPath {
    segments: string[];
    kind: FalOutputMediaKind;
    priority: number;
}

export interface FalModelOutputSchema {
    mediaUrlPaths: FalOutputMediaUrlPath[];
}

export interface FalModelSummary {
    id: string;
    name: string;
    category?: string;
    status?: string;
    isImageGenerationCapable: boolean;
    isVideoGenerationCapable: boolean;
    isAudioGenerationCapable: boolean;
    tasks: FalMediaTask[];
}

export interface FalModelDescriptor extends FalModelSummary {
    inputSchema: FalModelInputSchema;
    outputSchema: FalModelOutputSchema;
}

export interface FalModelCatalogDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    getProviderApiKey: () => string | undefined;
    byokStore?: ByokVaultStore;
    byokKms?: KmsEnvelopeClient;
    upstreamFetch: typeof fetch;
    nowMs: () => number;
    /**
     * Published Provided media catalog reader (ENC-1315). Consulted
     * only on the Provided (`server_secret`) branch for list requests;
     * `undefined` result (missing/corrupt/empty blob) falls back to
     * the live fetch. Absent entirely in contexts that never wired it.
     */
    readPublishedCatalog?: () => Promise<FalModelDescriptor[] | undefined>;
}

let publishedCatalogReader: FalModelCatalogDeps['readPublishedCatalog'];

/**
 * Registers the process-wide published-catalog reader used by the
 * default handler wiring. Called once at module load by
 * `providedFalMediaCatalog.ts`; the one-way registration keeps this
 * module free of a static import cycle with that module.
 */
export function setPublishedFalCatalogReader(
    reader: NonNullable<FalModelCatalogDeps['readPublishedCatalog']>,
): void {
    publishedCatalogReader = reader;
}

type JsonObject = Record<string, unknown>;

function nonEmptyString(value: unknown): string | undefined {
    return typeof value === 'string' && value.trim().length > 0 ? value.trim() : undefined;
}

function resolveRef(
    schemas: JsonObject,
    ref: string,
    visited: Set<string>,
): JsonObject | undefined {
    const prefix = '#/components/schemas/';
    if (!ref.startsWith(prefix)) {
        return undefined;
    }
    const name = ref.slice(prefix.length);
    if (!name || visited.has(name)) {
        return undefined;
    }
    const target = schemas[name];
    if (!isRecord(target)) {
        return undefined;
    }
    visited.add(name);
    return resolveSchema(target, schemas, visited);
}

function isNullBranch(schema: unknown): boolean {
    return isRecord(schema) && schema.type === 'null';
}

function resolveSchema(
    schema: unknown,
    schemas: JsonObject,
    visited: Set<string> = new Set(),
): JsonObject | undefined {
    if (!isRecord(schema)) {
        return undefined;
    }
    if (typeof schema.$ref === 'string') {
        const refTarget = resolveRef(schemas, schema.$ref, new Set(visited));
        if (refTarget) {
            return refTarget;
        }
    }
    for (const combinator of ['anyOf', 'oneOf'] as const) {
        const branches = schema[combinator];
        if (Array.isArray(branches)) {
            const nonNull = branches.filter((b) => !isNullBranch(b));
            if (nonNull.length > 0) {
                const resolved = resolveSchema(nonNull[0], schemas, new Set(visited));
                if (resolved) {
                    return {
                        ...resolved,
                        ...(schema.required !== undefined ? { required: schema.required } : {}),
                        ...(schema.properties !== undefined && resolved.properties === undefined
                            ? { properties: schema.properties }
                            : {}),
                    };
                }
            }
        }
    }
    if (Array.isArray(schema.allOf)) {
        const mergedProperties: JsonObject = {};
        const mergedRequired = new Set<string>();
        for (const branch of schema.allOf) {
            const resolved = resolveSchema(branch, schemas, new Set(visited));
            if (!resolved) continue;
            if (isRecord(resolved.properties)) {
                Object.assign(mergedProperties, resolved.properties);
            }
            if (Array.isArray(resolved.required)) {
                for (const item of resolved.required) {
                    if (typeof item === 'string') mergedRequired.add(item);
                }
            }
        }
        if (isRecord(schema.properties)) {
            Object.assign(mergedProperties, schema.properties);
        }
        if (Array.isArray(schema.required)) {
            for (const item of schema.required) {
                if (typeof item === 'string') mergedRequired.add(item);
            }
        }
        if (Object.keys(mergedProperties).length > 0) {
            return {
                ...schema,
                type: 'object',
                properties: mergedProperties,
                required: Array.from(mergedRequired),
            };
        }
    }
    return schema;
}

function enumValues(
    properties: JsonObject,
    schemas: JsonObject,
    key: string,
): unknown[] {
    const resolved = resolveSchema(properties[key], schemas);
    if (!resolved) {
        return [];
    }
    if (Array.isArray(resolved.enum)) {
        return resolved.enum;
    }
    if (resolved.const !== undefined) {
        return [resolved.const];
    }
    return [];
}

function stringEnumOptions(
    properties: JsonObject,
    schemas: JsonObject,
    key: string,
): string[] {
    return enumValues(properties, schemas, key)
        .filter((v): v is string => typeof v === 'string' && v.length > 0);
}

function intEnumOptions(
    properties: JsonObject,
    schemas: JsonObject,
    key: string,
): number[] {
    const out: number[] = [];
    for (const value of enumValues(properties, schemas, key)) {
        if (typeof value === 'number' && Number.isInteger(value)) {
            out.push(value);
        } else if (typeof value === 'string' && /^-?\d+$/.test(value)) {
            out.push(Number.parseInt(value, 10));
        }
    }
    return out;
}

function intRange(
    properties: JsonObject,
    schemas: JsonObject,
    ...keys: string[]
): FalIntRange | undefined {
    for (const key of keys) {
        const resolved = resolveSchema(properties[key], schemas);
        if (!resolved) continue;
        const min = resolved.minimum;
        const max = resolved.maximum;
        if (
            typeof min === 'number' &&
            typeof max === 'number' &&
            Number.isFinite(min) &&
            Number.isFinite(max) &&
            min <= max
        ) {
            return { min: Math.ceil(min), max: Math.floor(max) };
        }
        const ints = intEnumOptions(properties, schemas, key);
        if (ints.length > 0) {
            return { min: Math.min(...ints), max: Math.max(...ints) };
        }
    }
    return undefined;
}

function hasUrlProperty(schema: JsonObject | undefined): boolean {
    if (!schema || !isRecord(schema.properties)) {
        return false;
    }
    return Object.prototype.hasOwnProperty.call(schema.properties, 'url');
}

function describeReferenceImageField(
    key: string,
    rawProperty: unknown,
    schemas: JsonObject,
): FalReferenceImageField | undefined {
    const resolved = resolveSchema(rawProperty, schemas);
    if (!resolved) {
        return undefined;
    }
    if (resolved.type === 'array') {
        const itemSchema = resolveSchema(resolved.items, schemas);
        if (!itemSchema) {
            return undefined;
        }
        if (hasUrlProperty(itemSchema)) {
            return { name: key, nestedUrlObject: true, isArray: true };
        }
        if (itemSchema.type === 'string') {
            return { name: key, nestedUrlObject: false, isArray: true };
        }
        return undefined;
    }
    if (hasUrlProperty(resolved)) {
        return { name: key, nestedUrlObject: true, isArray: false };
    }
    if (resolved.type === 'string') {
        return { name: key, nestedUrlObject: false, isArray: false };
    }
    return undefined;
}

function findReferenceImageField(
    properties: JsonObject,
    schemas: JsonObject,
): FalReferenceImageField | undefined {
    for (const candidate of REFERENCE_IMAGE_FIELD_CANDIDATES) {
        if (!Object.prototype.hasOwnProperty.call(properties, candidate)) {
            continue;
        }
        const descriptor = describeReferenceImageField(candidate, properties[candidate], schemas);
        if (descriptor) {
            return descriptor;
        }
    }
    return undefined;
}

function findSchemaRefFromPaths(
    openapi: JsonObject,
    method: 'post' | 'get',
    kind: 'request' | 'response',
): string | undefined {
    const paths = openapi.paths;
    if (!isRecord(paths)) {
        return undefined;
    }
    for (const pathItem of Object.values(paths)) {
        if (!isRecord(pathItem)) continue;
        const operation = pathItem[method];
        if (!isRecord(operation)) continue;
        const schemaObj =
            kind === 'request'
                ? (isRecord(operation.requestBody) &&
                    isRecord(operation.requestBody.content) &&
                    isRecord(operation.requestBody.content['application/json']) &&
                    isRecord(operation.requestBody.content['application/json'].schema)
                    ? operation.requestBody.content['application/json'].schema
                    : undefined)
                : (isRecord(operation.responses) &&
                    isRecord(operation.responses['200']) &&
                    isRecord(operation.responses['200'].content) &&
                    isRecord(operation.responses['200'].content['application/json']) &&
                    isRecord(operation.responses['200'].content['application/json'].schema)
                    ? operation.responses['200'].content['application/json'].schema
                    : undefined);
        const ref = schemaObj?.$ref;
        if (typeof ref === 'string' && !ref.endsWith('/QueueStatus')) {
            return ref;
        }
    }
    return undefined;
}

function findInputSchema(openapi: JsonObject, schemas: JsonObject): JsonObject | undefined {
    const postRef = findSchemaRefFromPaths(openapi, 'post', 'request');
    if (postRef) {
        const resolved = resolveRef(schemas, postRef, new Set());
        if (resolved && isRecord(resolved.properties)) {
            return resolved;
        }
    }
    for (const [key, value] of Object.entries(schemas)) {
        if (key === 'QueueStatus' || !key.endsWith('Input')) continue;
        const resolved = resolveSchema(value, schemas);
        if (resolved && isRecord(resolved.properties)) {
            return resolved;
        }
    }
    for (const [key, value] of Object.entries(schemas)) {
        if (key === 'QueueStatus') continue;
        const resolved = resolveSchema(value, schemas);
        if (
            resolved &&
            isRecord(resolved.properties) &&
            (Object.prototype.hasOwnProperty.call(resolved.properties, 'prompt') ||
                Object.prototype.hasOwnProperty.call(resolved.properties, 'text'))
        ) {
            return resolved;
        }
    }
    return undefined;
}

function findOutputSchema(openapi: JsonObject, schemas: JsonObject): JsonObject | undefined {
    const getRef = findSchemaRefFromPaths(openapi, 'get', 'response');
    if (getRef) {
        const resolved = resolveRef(schemas, getRef, new Set());
        if (resolved && isRecord(resolved.properties)) {
            return resolved;
        }
    }
    for (const [key, value] of Object.entries(schemas)) {
        if (key === 'QueueStatus' || !key.endsWith('Output')) continue;
        const resolved = resolveSchema(value, schemas);
        if (resolved && isRecord(resolved.properties)) {
            return resolved;
        }
    }
    return undefined;
}

function outputMediaKindForKey(key: string): FalOutputMediaKind {
    const lower = key.toLowerCase();
    if (lower.includes('video')) return 'VIDEO';
    if (lower.includes('image')) return 'IMAGE';
    if (lower.includes('audio') || lower.includes('music')) return 'AUDIO';
    return 'ANY';
}

function isMediaPropertyName(key: string): boolean {
    const lower = key.toLowerCase();
    return (
        lower.endsWith('_url') ||
        lower === 'video' ||
        lower === 'videos' ||
        lower === 'image' ||
        lower === 'images' ||
        lower === 'audio' ||
        lower === 'file' ||
        lower === 'output'
    );
}

function collectOutputMediaPaths(
    schema: JsonObject,
    schemas: JsonObject,
    parentSegments: string[] = [],
): FalOutputMediaUrlPath[] {
    if (!isRecord(schema.properties)) {
        return [];
    }
    const paths: FalOutputMediaUrlPath[] = [];
    for (const [key, rawProp] of Object.entries(schema.properties)) {
        if (parentSegments.length === 0 && !isMediaPropertyName(key)) {
            continue;
        }
        const resolved = resolveSchema(rawProp, schemas);
        if (!resolved) continue;
        const prefix = [...parentSegments, key];
        const kind = outputMediaKindForKey(key);
        if (key.toLowerCase().endsWith('_url') && resolved.type === 'string') {
            paths.push({ segments: prefix, kind, priority: 0 });
            continue;
        }
        if (resolved.type === 'array') {
            const itemSchema = resolveSchema(resolved.items, schemas);
            if (hasUrlProperty(itemSchema)) {
                paths.push({ segments: [...prefix, '*', 'url'], kind, priority: 0 });
            }
            continue;
        }
        if (hasUrlProperty(resolved)) {
            paths.push({ segments: [...prefix, 'url'], kind, priority: 0 });
            continue;
        }
        if (isRecord(resolved.properties) && parentSegments.length < 2) {
            paths.push(...collectOutputMediaPaths(resolved, schemas, prefix));
        }
    }
    return paths;
}

function hasOutputKind(outputSchema: FalModelOutputSchema, kind: FalOutputMediaKind): boolean {
    return outputSchema.mediaUrlPaths.some((p) => p.kind === kind);
}

function deriveCapabilitiesAndTasks(
    category: string | undefined,
    imageInput: FalImageInputRequirement,
    outputSchema: FalModelOutputSchema,
): {
    isImageGenerationCapable: boolean;
    isVideoGenerationCapable: boolean;
    isAudioGenerationCapable: boolean;
    tasks: FalMediaTask[];
} {
    const normalizedCat = category?.toLowerCase() ?? '';
    const isTtsOrSpeech =
        normalizedCat.includes('tts') || normalizedCat.includes('speech');
    const isImageGenerationCapable =
        normalizedCat.includes('image') && !normalizedCat.includes('image-to-video')
            ? true
            : hasOutputKind(outputSchema, 'IMAGE');
    const isVideoGenerationCapable =
        normalizedCat.includes('video') || hasOutputKind(outputSchema, 'VIDEO');
    const isAudioGenerationCapable =
        !isTtsOrSpeech &&
        (normalizedCat.includes('audio') ||
            normalizedCat.includes('music') ||
            hasOutputKind(outputSchema, 'AUDIO'));

    const tasks: FalMediaTask[] = [];
    if (isImageGenerationCapable) {
        if (imageInput !== 'REQUIRED') {
            tasks.push('TEXT_TO_IMAGE');
        }
        if (imageInput !== 'NONE' || normalizedCat === 'image-to-image') {
            tasks.push('EDIT_IMAGE');
        }
    }
    if (isVideoGenerationCapable) {
        if (imageInput !== 'REQUIRED') {
            tasks.push('TEXT_TO_VIDEO');
        }
        if (imageInput !== 'NONE' || normalizedCat === 'image-to-video') {
            tasks.push('IMAGE_TO_VIDEO');
        }
    }

    return {
        isImageGenerationCapable,
        isVideoGenerationCapable,
        isAudioGenerationCapable,
        tasks,
    };
}

/**
 * Pure descriptor derivation from one `GET /v1/models?expand=openapi-3.0`
 * model entry. Returns `undefined` when the entry lacks an `endpoint_id`,
 * `openapi` object, or resolvable input schema (the HTTP handler fails
 * closed on `undefined`; `fetchAllFalModelDescriptors` skips the entry
 * and fails only when no entry is derivable).
 */
export function deriveFalModelDescriptor(rawModel: unknown): FalModelDescriptor | undefined {
    if (!isRecord(rawModel)) {
        return undefined;
    }
    const id = nonEmptyString(rawModel.endpoint_id) ?? nonEmptyString(rawModel.id);
    if (!id) {
        return undefined;
    }
    const openapi = rawModel.openapi;
    if (!isRecord(openapi) || !isRecord(openapi.components) || !isRecord(openapi.components.schemas)) {
        return undefined;
    }
    const schemas = openapi.components.schemas;
    const inputObj = findInputSchema(openapi, schemas);
    if (!inputObj || !isRecord(inputObj.properties)) {
        return undefined;
    }
    const properties = inputObj.properties;
    const required = new Set<string>(
        Array.isArray(inputObj.required)
            ? inputObj.required.filter((item): item is string => typeof item === 'string')
            : [],
    );

    const referenceImageField = findReferenceImageField(properties, schemas);
    const imageInput: FalImageInputRequirement = !referenceImageField
        ? 'NONE'
        : required.has(referenceImageField.name)
            ? 'REQUIRED'
            : 'OPTIONAL';

    const numImagesRange = intRange(properties, schemas, 'num_images');
    const musicDurationRange = intRange(properties, schemas, 'duration', 'music_duration', 'length');
    const musicTempoRange = intRange(properties, schemas, 'tempo', 'bpm');

    const inputSchema: FalModelInputSchema = {
        aspectRatioOptions: stringEnumOptions(properties, schemas, 'aspect_ratio'),
        resolutionOptions: stringEnumOptions(properties, schemas, 'resolution'),
        videoDurationSeconds: intEnumOptions(properties, schemas, 'duration'),
        videoDurationTokens: stringEnumOptions(properties, schemas, 'duration'),
        ...(numImagesRange ? { numImagesRange } : {}),
        ...(musicDurationRange ? { musicDurationRange } : {}),
        ...(musicTempoRange ? { musicTempoRange } : {}),
        imageInput,
        ...(referenceImageField ? { referenceImageField } : {}),
    };

    const outputObj = findOutputSchema(openapi, schemas);
    const outputSchema: FalModelOutputSchema = {
        mediaUrlPaths: outputObj ? collectOutputMediaPaths(outputObj, schemas) : [],
    };

    const metadata = isRecord(rawModel.metadata) ? rawModel.metadata : undefined;
    const category = nonEmptyString(metadata?.category) ?? nonEmptyString(rawModel.category);
    const name = nonEmptyString(metadata?.display_name) ?? nonEmptyString(rawModel.name) ?? id;
    const capabilities = deriveCapabilitiesAndTasks(category, imageInput, outputSchema);

    return {
        id,
        name,
        ...(category ? { category } : {}),
        ...capabilities,
        inputSchema,
        outputSchema,
    };
}

/**
 * Derives a metadata-only model summary from one unexpanded
 * `GET /v1/models` entry (ENC-1328). OpenAPI schema is fetched only
 * on the single-model `modelId` path.
 */
export function deriveFalModelSummary(rawModel: unknown): FalModelSummary | undefined {
    if (!isRecord(rawModel)) {
        return undefined;
    }
    const id = nonEmptyString(rawModel.endpoint_id) ?? nonEmptyString(rawModel.id);
    if (!id) {
        return undefined;
    }
    const metadata = isRecord(rawModel.metadata) ? rawModel.metadata : undefined;
    const category = nonEmptyString(metadata?.category) ?? nonEmptyString(rawModel.category);
    const status = nonEmptyString(metadata?.status) ?? nonEmptyString(rawModel.status);
    const name = nonEmptyString(metadata?.display_name) ?? nonEmptyString(rawModel.name) ?? id;
    const normalizedCat = category?.toLowerCase() ?? '';
    const isImageToImage = normalizedCat === 'image-to-image';
    const isImageToVideo = normalizedCat === 'image-to-video';
    const baseCaps = deriveCapabilitiesAndTasks(category, 'NONE', { mediaUrlPaths: [] });
    const tasks: FalMediaTask[] =
        isImageToImage
            ? ['EDIT_IMAGE']
            : isImageToVideo
              ? ['IMAGE_TO_VIDEO']
              : baseCaps.tasks;
    return {
        id,
        name,
        ...(category ? { category } : {}),
        ...(status ? { status } : {}),
        isImageGenerationCapable: baseCaps.isImageGenerationCapable,
        isVideoGenerationCapable: baseCaps.isVideoGenerationCapable,
        isAudioGenerationCapable: baseCaps.isAudioGenerationCapable,
        tasks,
    };
}

function toFalModelSummary(descriptor: FalModelDescriptor): FalModelSummary {
    return {
        id: descriptor.id,
        name: descriptor.name,
        ...(descriptor.category ? { category: descriptor.category } : {}),
        ...(descriptor.status ? { status: descriptor.status } : {}),
        isImageGenerationCapable: descriptor.isImageGenerationCapable,
        isVideoGenerationCapable: descriptor.isVideoGenerationCapable,
        isAudioGenerationCapable: descriptor.isAudioGenerationCapable,
        tasks: descriptor.tasks,
    };
}

interface ParsedCatalogRequest {
    credentialId?: string;
    typedApiKey?: string;
    modelId?: string;
    category?: string;
    query?: string;
    status: FalModelStatus;
    limit: number;
}

function parseCatalogRequest(body: Record<string, unknown> | undefined): ParsedCatalogRequest | undefined {
    if (!body) {
        return undefined;
    }
    // Present-but-malformed credentialId fails immediately with 400 —
    // never coerces to undefined or falls back to apiKey/FAL_API_KEY (ENC-1020).
    if (body.credentialId !== undefined && !isValidCredentialId(body.credentialId)) {
        return undefined;
    }
    const credentialId = isValidCredentialId(body.credentialId) ? body.credentialId : undefined;
    const hasTypedApiKey = body.apiKey !== undefined;
    if (hasTypedApiKey && typeof body.apiKey !== 'string') {
        return undefined;
    }
    const typedApiKey = hasTypedApiKey ? trimmedValidByokApiKey(body.apiKey) : undefined;
    if (hasTypedApiKey && typedApiKey === undefined) {
        return undefined;
    }
    if (credentialId !== undefined && typedApiKey !== undefined) {
        return undefined;
    }

    let modelId: string | undefined;
    if (body.modelId !== undefined) {
        if (typeof body.modelId !== 'string' || !isValidFalModelId(body.modelId.trim())) {
            return undefined;
        }
        modelId = body.modelId.trim();
    }

    let category: string | undefined;
    if (body.category !== undefined) {
        if (
            typeof body.category !== 'string' ||
            body.category.length === 0 ||
            body.category.length > MAX_CATEGORY_CHARS ||
            !CATEGORY_PATTERN.test(body.category)
        ) {
            return undefined;
        }
        category = body.category;
    }

    let query: string | undefined;
    if (body.query !== undefined) {
        if (
            typeof body.query !== 'string' ||
            body.query.length > MAX_QUERY_CHARS ||
            CONTROL_CHAR_PATTERN.test(body.query)
        ) {
            return undefined;
        }
        query = body.query.trim() || undefined;
    }

    let status: FalModelStatus = 'active';
    if (body.status !== undefined) {
        if (typeof body.status !== 'string' || !ALLOWED_FAL_STATUSES.has(body.status as FalModelStatus)) {
            return undefined;
        }
        status = body.status as FalModelStatus;
    }

    let limit = DEFAULT_LIST_LIMIT;
    if (body.limit !== undefined) {
        if (
            typeof body.limit !== 'number' ||
            !Number.isInteger(body.limit) ||
            body.limit < 1 ||
            body.limit > MAX_LIST_LIMIT
        ) {
            return undefined;
        }
        limit = body.limit;
    }

    return { credentialId, typedApiKey, modelId, category, query, status, limit };
}

export interface PublishedCatalogPage {
    models: FalModelSummary[];
    hasMore: false;
}

/**
 * Searches the published catalog blob and returns one bounded
 * metadata-only page (ENC-1328): exact category match and
 * case-insensitive substring over id + name. No cursor pagination.
 */
export function slicePublishedFalCatalog(
    models: FalModelDescriptor[],
    parsed: Pick<ParsedCatalogRequest, 'category' | 'query' | 'limit'>,
): PublishedCatalogPage {
    const query = parsed.query?.toLowerCase();
    const filtered = models.filter((model) => {
        if (parsed.category !== undefined && model.category !== parsed.category) {
            return false;
        }
        if (query !== undefined && !`${model.id} ${model.name}`.toLowerCase().includes(query)) {
            return false;
        }
        return true;
    });
    return {
        models: filtered.slice(0, parsed.limit).map(toFalModelSummary),
        hasMore: false,
    };
}

function buildFalModelsUrl(parsed: ParsedCatalogRequest): string {
    const url = new URL(FAL_MODELS_API_URL);
    if (parsed.modelId !== undefined) {
        url.searchParams.set('expand', 'openapi-3.0');
        url.searchParams.set('endpoint_id', parsed.modelId);
        return url.toString();
    }
    url.searchParams.set('sort', 'relevant');
    url.searchParams.set('status', parsed.status);
    url.searchParams.set('limit', String(parsed.limit));
    if (parsed.category !== undefined) {
        url.searchParams.set('category', parsed.category);
    }
    if (parsed.query !== undefined) {
        url.searchParams.set('q', parsed.query);
    }
    return url.toString();
}

/** Shared error shape for every Fal catalog fetch failure (ENC-1101 consolidation). */
export interface FalCatalogError {
    status: number;
    message: string;
    reason: string;
    retryAfter?: string;
    cause?: unknown;
}

export type FalCatalogFetchResult =
    | { kind: 'ok'; descriptors: FalModelDescriptor[]; skippedCount: number }
    | ({ kind: 'error' } & FalCatalogError);

// Population crawl page size: Fal caps the expanded (openapi-3.0)
// models query at limit 10 (live validation_error, 2026-12-25:
// "Requested limit 50 exceeds maximum of 10 for this query").
const FAL_CATALOG_POPULATION_PAGE_SIZE = 10;
const FAL_CATALOG_POPULATION_MAX_MODELS = 6000;
// Derived page bound for the headroom above; the crawl loop still
// stops at has_more false.
const FAL_CATALOG_MAX_PAGES = Math.ceil(
    FAL_CATALOG_POPULATION_MAX_MODELS / FAL_CATALOG_POPULATION_PAGE_SIZE,
);
const FAL_CATALOG_RETRY_BASE_MS = 250;
const FAL_CATALOG_RETRY_MAX_MS = 5_000;
const FAL_CATALOG_DEFAULT_MAX_RETRIES = 2;
const FAL_CATALOG_MAX_RETRIES_CAP = 5;

function falCatalogError(
    status: number,
    reason: string,
    extra?: { retryAfter?: string; cause?: unknown },
): FalCatalogError {
    return {
        status,
        message: 'Upstream provider error.',
        reason,
        ...(extra?.retryAfter !== undefined ? { retryAfter: extra.retryAfter } : {}),
        ...(extra?.cause !== undefined ? { cause: extra.cause } : {}),
    };
}

/**
 * Sanitizes a retry count so the retry loop always terminates:
 * NaN, non-finite, and negative values take the default (2);
 * large finite values cap at 5.
 */
function sanitizeFalCatalogMaxRetries(value: unknown): number {
    const parsed = nonNegativeFiniteNumber(value);
    const retries = parsed === undefined ? FAL_CATALOG_DEFAULT_MAX_RETRIES : Math.floor(parsed);
    return Math.min(retries, FAL_CATALOG_MAX_RETRIES_CAP);
}

function falCatalogRetryDelayMs(attempt: number, retryAfterHeader: string | null): number {
    if (retryAfterHeader) {
        const seconds = Number.parseFloat(retryAfterHeader);
        if (Number.isFinite(seconds) && seconds > 0) {
            return Math.min(Math.round(seconds * 1000), FAL_CATALOG_RETRY_MAX_MS);
        }
    }
    return Math.min(FAL_CATALOG_RETRY_BASE_MS * Math.pow(2, attempt), FAL_CATALOG_RETRY_MAX_MS);
}

async function cancelCatalogBodySafely(response: Response): Promise<void> {
    try {
        await response.body?.cancel();
    } catch {
        // Response body cancellation is best-effort connection cleanup.
    }
}

const FAL_CATALOG_ERROR_BODY_SNIPPET_MAX_CHARS = 1_000;

/** Typed upstream-error cause carried on `catalog_upstream_error` outcomes (ENC-1101). */
export interface FalCatalogUpstreamCause {
    status: number;
    body: string | undefined;
}

/**
 * Extracts the bounded body snippet from an unknown cause. The
 * producer (`readBoundedErrorSnippet` in `falMediaShared.ts`)
 * already bounds the read, so no second bound applies here.
 */
export function falCatalogUpstreamCauseSnippet(cause: unknown): string | undefined {
    if (isRecord(cause) && typeof cause.body === 'string' && cause.body.length > 0) {
        return cause.body;
    }
    return undefined;
}

type FalCatalogPageOutcome =
    | { kind: 'ok'; payload: JsonObject & { models: unknown[] } }
    | ({ kind: 'error' } & FalCatalogError);

/**
 * The one Fal catalog page fetch, shared by the HTTP handler
 * (`maxRetries: 0`) and the paginated fetcher: GET with the fal
 * key auth header, manual redirect, timeout, JSON parse, and
 * models-array validation, with bounded retry on transient
 * failures (network, 429/5xx, and any JSON parse rejection).
 * Errors ride in the outcome; this helper never logs.
 */
async function fetchFalCatalogPage(
    url: string,
    apiKey: string,
    upstreamFetch: typeof fetch,
    maxRetries: unknown,
    sleep: (ms: number) => Promise<void>,
): Promise<FalCatalogPageOutcome> {
    const retries = sanitizeFalCatalogMaxRetries(maxRetries);
    const headers = { Accept: 'application/json', ...byokMediaAuthHeader('fal', apiKey) };
    for (let attempt = 0; attempt <= retries; attempt++) {
        let upstream: Response;
        try {
            upstream = await upstreamFetch(url, {
                method: 'GET',
                headers,
                redirect: 'manual',
                signal: AbortSignal.timeout(FAL_CATALOG_TIMEOUT_MS),
            });
        } catch (error) {
            if (error instanceof Error && attempt < retries) {
                await sleep(falCatalogRetryDelayMs(attempt, null));
                continue;
            }
            return { kind: 'error', ...falCatalogError(502, 'catalog_fetch_failed', { cause: error }) };
        }
        let retryAfter: string | null = null;
        if (upstream.status === 429 || upstream.status >= 500) {
            retryAfter = upstream.headers.get('retry-after');
            if (attempt < retries) {
                await cancelCatalogBodySafely(upstream);
                await sleep(falCatalogRetryDelayMs(attempt, retryAfter));
                continue;
            }
            // Retries exhausted: fall through to the shared terminal
            // upstream-error return below (429/5xx are also >= 300).
        }
        if (upstream.status < 200 || upstream.status >= 300) {
            const snippet = await readBoundedErrorSnippet(upstream, FAL_CATALOG_ERROR_BODY_SNIPPET_MAX_CHARS);
            const cause: FalCatalogUpstreamCause = { status: upstream.status, body: snippet };
            return {
                kind: 'error',
                ...falCatalogError(upstream.status, 'catalog_upstream_error', {
                    ...(retryAfter ? { retryAfter } : {}),
                    cause,
                }),
            };
        }
        let payload: unknown;
        try {
            payload = await upstream.json();
        } catch (error) {
            if (attempt < retries) {
                await sleep(falCatalogRetryDelayMs(attempt, null));
                continue;
            }
            return { kind: 'error', ...falCatalogError(502, 'catalog_invalid_json', { cause: error }) };
        }
        if (!isRecord(payload) || !Array.isArray(payload.models)) {
            return { kind: 'error', ...falCatalogError(502, 'catalog_malformed_payload') };
        }
        return { kind: 'ok', payload: payload as JsonObject & { models: unknown[] } };
    }
    return { kind: 'error', ...falCatalogError(502, 'catalog_fetch_failed') };
}

/**
 * ENC-1101: fetches the full active Fal catalog (paginated
 * `GET /v1/models?expand=openapi-3.0&status=active`) and derives
 * one descriptor per model, reusing the exact fetch path of
 * `handleFalModelCatalogRequest`. An entry without a derivable
 * OpenAPI schema is skipped and counted in the returned
 * `skippedCount`: it stays absent from the pricing blob and
 * fails closed at media request time. Only a crawl with zero
 * derivable descriptors total fails closed with
 * `catalog_missing_schema`. Never logs; callers log once.
 */
export async function fetchAllFalModelDescriptors(params: {
    upstreamFetch: typeof fetch;
    apiKey?: string;
    sleep?: (ms: number) => Promise<void>;
    maxRetries?: number;
}): Promise<FalCatalogFetchResult> {
    const apiKey = params.apiKey?.trim();
    if (!apiKey) {
        return { kind: 'error', ...falCatalogError(503, 'catalog_not_configured') };
    }
    const sleep = params.sleep ?? ((ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms)));
    const descriptors: FalModelDescriptor[] = [];
    let skippedCount = 0;
    const seenCursors = new Set<string>();
    let cursor: string | undefined;

    for (let page = 0; page < FAL_CATALOG_MAX_PAGES; page++) {
        const url = new URL(FAL_MODELS_API_URL);
        url.searchParams.set('expand', 'openapi-3.0');
        url.searchParams.set('status', 'active');
        url.searchParams.set('limit', String(FAL_CATALOG_POPULATION_PAGE_SIZE));
        if (cursor !== undefined) {
            url.searchParams.set('cursor', cursor);
        }
        const outcome = await fetchFalCatalogPage(url.toString(), apiKey, params.upstreamFetch, params.maxRetries, sleep);
        if (outcome.kind === 'error') {
            return outcome;
        }
        const models = outcome.payload.models as unknown[];
        if (models.length === 0 && page === 0) {
            return { kind: 'error', ...falCatalogError(502, 'catalog_malformed_payload') };
        }
        for (const entry of models) {
            const descriptor = deriveFalModelDescriptor(entry);
            if (!descriptor) {
                skippedCount += 1;
                continue;
            }
            descriptors.push(descriptor);
        }
        const nextCursor = nonEmptyString(outcome.payload.next_cursor);
        const hasMore = outcome.payload.has_more === true || nextCursor !== undefined;
        if (!hasMore) {
            if (descriptors.length === 0) {
                return { kind: 'error', ...falCatalogError(502, 'catalog_missing_schema') };
            }
            return { kind: 'ok', descriptors, skippedCount };
        }
        if (!nextCursor || seenCursors.has(nextCursor)) {
            return { kind: 'error', ...falCatalogError(502, 'catalog_pagination_stalled') };
        }
        seenCursors.add(nextCursor);
        cursor = nextCursor;
    }
    return { kind: 'error', ...falCatalogError(502, 'catalog_pagination_limit') };
}

export type FalCatalogKeyBranch = 'credential_id' | 'api_key' | 'server_secret';

export async function handleFalModelCatalogRequest(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: FalModelCatalogDeps,
): Promise<void> {
    if (req.method !== 'POST') {
        sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
        return;
    }
    const uid = await runByokGate(
        req,
        res,
        deps,
        {
            unauthenticated: 'User must be logged in to fetch fal model schemas.',
            rateLimited: 'Model catalog rate limit exceeded. Please try again later.',
        },
        {
            rateLimitPolicy: FAL_MODEL_CATALOG_RATE_LIMIT,
            onRateLimited: (bucket) => {
                logger.warn('fal model catalog: rate limited', {
                    limiter: 'own_bucket',
                    bucket,
                });
            },
        },
    );
    if (uid === undefined) {
        return;
    }
    const parsed = parseCatalogRequest(parseRequestJson(req));
    if (!parsed) {
        sendError(res, 400, 'invalid_request', 'Invalid fal model catalog request.');
        return;
    }

    const keyBranch: FalCatalogKeyBranch =
        parsed.credentialId !== undefined
            ? 'credential_id'
            : parsed.typedApiKey !== undefined
              ? 'api_key'
              : 'server_secret';
    try {
        // ENC-1328: On Provided search (`query` present, `status=active`),
        // search the published catalog blob in one bounded metadata-only page.
        // Browse (no `query`) fetches Fal live with `sort=relevant` for true
        // trending order; single-model (`modelId`) fetches live with
        // `expand=openapi-3.0`. Any blob miss or read failure falls back live.
        if (
            keyBranch === 'server_secret' &&
            parsed.modelId === undefined &&
            parsed.query !== undefined &&
            parsed.status === 'active' &&
            deps.readPublishedCatalog
        ) {
            let published: FalModelDescriptor[] | undefined;
            try {
                published = await deps.readPublishedCatalog();
            } catch (error) {
                logger.warn('fal model catalog: published catalog read failed; falling back live', {
                    uid,
                    message: error instanceof Error ? error.message : String(error),
                });
            }
            if (published) {
                const page = slicePublishedFalCatalog(published, parsed);
                res.status(200).json({
                    models: page.models,
                    hasMore: false,
                });
                return;
            }
        }

        let apiKey: string | undefined;
        if (parsed.credentialId !== undefined) {
            if (!deps.byokStore || !deps.byokKms) {
                logger.error('fal model catalog: BYOK vault unwired', { uid, keyBranch });
                sendError(res, 500, 'internal', 'Internal error.');
                return;
            }
            const record = await deps.byokStore.get(uid, parsed.credentialId);
            if (!record || record.provider !== 'fal') {
                sendError(res, 404, 'credential_not_found', 'BYOK credential not found.');
                return;
            }
            apiKey = await openByokApiKey(deps.byokKms, record);
        } else if (parsed.typedApiKey !== undefined) {
            apiKey = parsed.typedApiKey;
        } else {
            apiKey = deps.getProviderApiKey()?.trim();
            if (!apiKey) {
                sendError(res, 503, 'catalog_not_configured', 'fal model catalog is not configured.');
                return;
            }
        }

        // One shared page fetch (ENC-1101 consolidation): the handler
        // stays single-attempt and keeps its exact log/sendError
        // mapping — upstream-status and malformed outcomes answer
        // here; network/JSON failures throw into the outer catch,
        // exactly as the inline fetch threw before.
        const pageOutcome = await fetchFalCatalogPage(
            buildFalModelsUrl(parsed),
            apiKey,
            deps.upstreamFetch,
            0,
            async () => undefined,
        );
        if (pageOutcome.kind === 'error') {
            if (pageOutcome.reason === 'catalog_upstream_error') {
                if (pageOutcome.status === 429) {
                    res.setHeader?.('X-Enclave-Rate-Limit-Source', 'upstream');
                    if (pageOutcome.retryAfter !== undefined) {
                        res.setHeader?.('Retry-After', pageOutcome.retryAfter);
                    }
                    logger.warn('fal model catalog: upstream error', {
                        uid,
                        status: 429,
                        keyBranch,
                        limiter: 'upstream',
                    });
                    sendError(res, 429, 'rate_limited', 'Upstream rate limit exceeded. Please try again later.');
                    return;
                }
                logger.warn('fal model catalog: upstream error', {
                    uid,
                    status: pageOutcome.status,
                    keyBranch,
                });
                const isByokBranch = keyBranch === 'credential_id' || keyBranch === 'api_key';
                const isKeyRejected = pageOutcome.status === 401 || pageOutcome.status === 403;
                if (isByokBranch && isKeyRejected) {
                    sendError(res, pageOutcome.status, 'byok_key_rejected', 'Your Fal API key was rejected.');
                    return;
                }
                sendError(res, pageOutcome.status, 'upstream_error', 'Upstream provider error.');
                return;
            }
            if (pageOutcome.reason === 'catalog_malformed_payload') {
                logger.warn('fal model catalog: malformed upstream payload', { uid, keyBranch });
                sendError(res, 502, 'upstream_error', 'fal model catalog returned an invalid payload.');
                return;
            }
            throw pageOutcome.cause;
        }
        const payload = pageOutcome.payload;

        if (parsed.modelId !== undefined) {
            const match = payload.models.find(
                (entry) =>
                    isRecord(entry) &&
                    (nonEmptyString(entry.endpoint_id) ?? nonEmptyString(entry.id)) === parsed.modelId,
            );
            if (!match) {
                sendError(res, 502, 'upstream_error', `fal did not return model '${parsed.modelId}'.`);
                return;
            }
            const descriptor = deriveFalModelDescriptor(match);
            if (!descriptor) {
                logger.warn('fal model catalog: missing OpenAPI schema', {
                    uid,
                    modelId: parsed.modelId,
                    keyBranch,
                });
                sendError(res, 502, 'upstream_error', `fal returned no usable OpenAPI schema for '${parsed.modelId}'.`);
                return;
            }
            res.status(200).json({ models: [descriptor] });
            return;
        }

        const models: FalModelSummary[] = [];
        for (const entry of payload.models) {
            const summary = deriveFalModelSummary(entry);
            if (summary) {
                models.push(summary);
            }
        }
        res.status(200).json({
            models,
            hasMore: false,
        });
    } catch {
        if (res.headersSent) {
            return;
        }
        logger.error('fal model catalog: unexpected error', { uid, keyBranch });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

function defaultFalModelCatalogDeps(): FalModelCatalogDeps {
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: assertUserEntitled,
        rateLimiter: {
            assertAndRecord: (uid, policy, nowMs) => enforceCallableRateLimit(uid, policy, nowMs),
        },
        getProviderApiKey: () => secretValue(FAL_API_KEY_SECRET),
        byokStore: getDefaultByokStore(),
        byokKms: {
            wrapDek: (dek) => getDefaultByokKms().wrapDek(dek),
            unwrapDek: (wrapped) => getDefaultByokKms().unwrapDek(wrapped),
        },
        upstreamFetch: fetch,
        nowMs: () => Date.now(),
        readPublishedCatalog: async () => publishedCatalogReader?.(),
    };
}

export const providedFalModelCatalog = onRequest(
    {
        region: 'us-central1',
        invoker: 'public',
        serviceAccount: LEDGER_API_SERVICE_ACCOUNT,
        secrets: [FAL_API_KEY_SECRET],
    },
    async (req, res) => {
        await handleFalModelCatalogRequest(
            req as unknown as HttpProxyRequestLike,
            res as unknown as HttpProxyResponseLike,
            defaultFalModelCatalogDeps(),
        );
    },
);
