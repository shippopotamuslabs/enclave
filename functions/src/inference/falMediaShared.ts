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
