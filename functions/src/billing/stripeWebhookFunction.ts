import { logger } from 'firebase-functions';
import { defineSecret } from 'firebase-functions/params';
import { onRequest } from 'firebase-functions/v2/https';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import {
    BillingRepository,
    createFirestoreBillingRepository,
    createStripeClient,
    StripeClient,
    verifyAndHandleWebhook,
} from './billing';

export const stripeWebhookSecretKey = defineSecret('STRIPE_SECRET_KEY');
export const stripeWebhookSigningSecret = defineSecret('STRIPE_WEBHOOK_SECRET');

export const stripeWebhookOptions = {
    region: 'us-central1',
    serviceAccount: CORE_FUNCTIONS_SERVICE_ACCOUNT,
    invoker: 'public',
    secrets: [stripeWebhookSecretKey, stripeWebhookSigningSecret],
};

export interface StripeWebhookRequestLike {
    headers: Record<string, string | string[] | undefined>;
    rawBody?: Buffer;
}

export interface StripeWebhookDeps {
    repo: BillingRepository;
    createStripeClient: (secretKey: string) => StripeClient;
    stripeSecretKey: string;
    webhookSecret: string;
    nowMs: number;
}

export interface StripeWebhookResponse {
    status: number;
    body: string;
}

function defaultStripeWebhookDeps(): StripeWebhookDeps {
    return {
        repo: createFirestoreBillingRepository(),
        createStripeClient,
        stripeSecretKey: stripeWebhookSecretKey.value(),
        webhookSecret: stripeWebhookSigningSecret.value(),
        nowMs: Date.now(),
    };
}

/**
 * Stripe webhook receiver. Verifies the `stripe-signature` header against the
 * webhook secret before any Firestore write; bad/missing signatures return 400
 * with zero writes. Unresolvable or unknown events return 200 without writes
 * to avoid retry storms. Unexpected errors return 500.
 */
export async function runStripeWebhookRequest(
    req: StripeWebhookRequestLike,
    deps: StripeWebhookDeps,
): Promise<StripeWebhookResponse> {
    if (!deps.webhookSecret) {
        logger.error('stripe webhook: webhook secret is not configured');
        return { status: 500, body: 'Stripe webhook is not configured.' };
    }
    const signature = req.headers['stripe-signature'];
    try {
        const result = await verifyAndHandleWebhook(
            req.rawBody ?? Buffer.alloc(0),
            typeof signature === 'string' ? signature : undefined,
            deps.webhookSecret,
            {
                repo: deps.repo,
                stripe: deps.createStripeClient(deps.stripeSecretKey),
                nowMs: deps.nowMs,
            },
        );
        return { status: result.httpStatus, body: result.outcome };
    } catch (error) {
        logger.error('stripe webhook: handler failed', error);
        return { status: 500, body: 'Stripe webhook handler failed.' };
    }
}

export const stripeWebhook = onRequest(stripeWebhookOptions, async (req, res) => {
    const response = await runStripeWebhookRequest(req, defaultStripeWebhookDeps());
    res.status(response.status).send(response.body);
});
