/**
 * ENC-1063: curated per-model pricing source for Provided media.
 *
 * The live fal catalog (`falModelCatalog.ts`) carries no unit-cost
 * field today: `FalModelDescriptor` exposes id, category, capability
 * flags, tasks, and input/output schemas only, and the raw Platform
 * API fixtures in `falModelCatalog.test.ts` carry no price either.
 * This module is therefore the successor pricing source the ticket
 * allows: a small server-side table keyed by model id.
 *
 * Model set and kind classification come from models already present
 * in this repo: the catalog fixtures (`fal-ai/flux-pro/kontext`,
 * `fal-ai/nano-banana/edit`, `fal-ai/nano-banana-pro` as image models;
 * `fal-ai/kling-video/v2.1/master/image-to-video` as a video model)
 * and the Provided-media tests (`fal-ai/recraft/v3` image,
 * `fal-ai/minimax/video-01` video).
 *
 * Prices carry over the former flat placeholder rates per kind
 * (`FAL_IMAGE_COST_MICRO_USD` / `FAL_VIDEO_COST_MICRO_USD`, described
 * there as placeholder values near current list pricing). The repo
 * carries no per-model price data, so no new price is invented here;
 * retune each row when real fal list pricing is confirmed. A $20
 * monthly allowance therefore still covers roughly 800 single-image
 * generations (80 video generations) at the carried-over rates.
 *
 * Fail-closed contract: a model with no row, or a row whose kind
 * does not match the operation, has no pricing. The Provided branch
 * must reject such requests with 400 before any reserve or upstream
 * call; it must never fall back to a flat rate. The BYOK branch does
 * not consult this table at all (free-form, unmetered).
 *
 * This module stands alone on purpose: `falModelCatalog.ts` imports
 * `providedMedia.ts`, so `providedMedia.ts` cannot import the catalog
 * without an import cycle at module init.
 */

export type FalMediaPricingKind = 'image' | 'video';

interface FalMediaModelPricing {
    kind: FalMediaPricingKind;
    /** Per-unit charge in micro-USD (1 USD = 1_000_000), kind `compute`. */
    unitCostMicroUsd: number;
}

const FAL_MEDIA_MODEL_PRICING: Readonly<Record<string, FalMediaModelPricing>> = {
    'fal-ai/flux-pro/kontext': { kind: 'image', unitCostMicroUsd: 25_000 },
    'fal-ai/nano-banana/edit': { kind: 'image', unitCostMicroUsd: 25_000 },
    'fal-ai/nano-banana-pro': { kind: 'image', unitCostMicroUsd: 25_000 },
    'fal-ai/recraft/v3': { kind: 'image', unitCostMicroUsd: 25_000 },
    'fal-ai/kling-video/v2.1/master/image-to-video': {
        kind: 'video',
        unitCostMicroUsd: 250_000,
    },
    'fal-ai/minimax/video-01': { kind: 'video', unitCostMicroUsd: 250_000 },
};

/**
 * Resolves the Provided-branch per-unit cost (micro-USD) for `model`
 * when the model has a pricing row of the operation's `kind`.
 * Returns `undefined` for unpriced models and for cross-operation
 * mismatches (an image model resolved for `video`, or a video model
 * resolved for `image`); callers must fail closed on `undefined`.
 * The pricing table itself stays module-private: only the resolved
 * unit cost ever leaves this module.
 */
export function resolveFalMediaPricing(
    model: string,
    kind: FalMediaPricingKind,
): number | undefined {
    const pricing = FAL_MEDIA_MODEL_PRICING[model];
    return pricing !== undefined && pricing.kind === kind ? pricing.unitCostMicroUsd : undefined;
}
