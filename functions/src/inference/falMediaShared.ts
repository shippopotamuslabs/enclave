import { defineSecret } from 'firebase-functions/params';

/**
 * ENC-1101 slice 6: leaf home for the shared Fal media facts — the
 * single server-held `FAL_API_KEY` secret instance and the Fal
 * model-id validator. This module imports nothing from other
 * inference modules, so `providedMedia.ts`, `falModelCatalog.ts`,
 * and `providedFalPricing.ts` can all depend on it without an
 * import cycle. The secret value is a placeholder until it is
 * created and filled in GCP Secret Manager (Sean, 2026-12-22).
 */

export const FAL_API_KEY_SECRET = defineSecret('FAL_API_KEY');

const MAX_MODEL_CHARS = 256;
// fal model ids are slash-separated paths (`fal-ai/flux-pro/kontext`,
// `bytedance/seedance-2.0`). The server builds the queue-submit URL
// from the model id, so the shape is validated strictly: no scheme,
// query, traversal, or empty segments can reach the URL join.
const MODEL_ID_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._~/-]*$/;

/**
 * Best-effort bounded read of a final upstream-error body for
 * diagnostics (ENC-1101): a Fal-side rejection is otherwise
 * invisible in logs. The read itself is bounded: chunks decode
 * incrementally only up to `maxChars`, then reading stops and the
 * reader is cancelled. Any failure (including an unavailable
 * reader) yields `undefined` and the caller still returns its
 * clean error outcome.
 */
export async function readBoundedErrorSnippet(
    response: Response,
    maxChars: number,
): Promise<string | undefined> {
    const body = response.body;
    if (!body || typeof body.getReader !== 'function') {
        return undefined;
    }
    const cap = Number.isFinite(maxChars) && maxChars > 0 ? Math.floor(maxChars) : 0;
    let reader: ReadableStreamDefaultReader<Uint8Array> | undefined;
    try {
        reader = body.getReader();
        const decoder = new TextDecoder();
        let snippet = '';
        let exhausted = false;
        while (snippet.length < cap) {
            const { done, value } = await reader.read();
            if (done) {
                exhausted = true;
                break;
            }
            if (value && value.byteLength > 0) {
                snippet += decoder.decode(value, { stream: true });
                if (snippet.length >= cap) {
                    snippet = snippet.slice(0, cap);
                    break;
                }
            }
        }
        if (exhausted) {
            snippet += decoder.decode();
        }
        return snippet.length > 0 ? snippet.slice(0, cap) : undefined;
    } catch {
        return undefined;
    } finally {
        try {
            await reader?.cancel();
        } catch {
            // Reader cancellation is best-effort connection cleanup.
        }
        try {
            reader?.releaseLock();
        } catch {
            // Lock release is best-effort connection cleanup.
        }
    }
}

export function isValidFalModelId(model: string): boolean {
    if (model.length === 0 || model.length > MAX_MODEL_CHARS) {
        return false;
    }
    if (!MODEL_ID_PATTERN.test(model)) {
        return false;
    }
    return model
        .split('/')
        .every((segment) => segment.length > 0 && segment !== '.' && segment !== '..');
}
