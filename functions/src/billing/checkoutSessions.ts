import * as functions from 'firebase-functions/v1';
import {
    CHECKOUT_SESSION_RATE_LIMIT,
    PORTAL_SESSION_RATE_LIMIT,
    requireGuardedCaller,
} from '../security/callableGuard';
import {
    CheckoutConfig,
    createFirestoreBillingRepository,
    createStripeClient,
    DEFAULT_CHECKOUT_CANCEL_URL,
    DEFAULT_CHECKOUT_SUCCESS_URL,
    DEFAULT_SUBSCRIBE_URL,
    handleCreateCheckoutSession,
    handleCreatePortalSession,
    PortalConfig,
} from './billing';

const STRIPE_SECRET = ['STRIPE_SECRET_KEY'];

function readCheckoutConfig(): CheckoutConfig {
    return {
        priceId: process.env.STRIPE_PRICE_ID ?? '',
        successUrl: process.env.ENCLAVE_CHECKOUT_SUCCESS_URL || DEFAULT_CHECKOUT_SUCCESS_URL,
        cancelUrl: process.env.ENCLAVE_CHECKOUT_CANCEL_URL || DEFAULT_CHECKOUT_CANCEL_URL,
    };
}

function readPortalConfig(): PortalConfig {
    return {
        returnUrl: process.env.ENCLAVE_PORTAL_RETURN_URL || DEFAULT_SUBSCRIBE_URL,
    };
}

function readStripeSecretKey(): string {
    const key = process.env.STRIPE_SECRET_KEY;
    if (!key) {
        throw new functions.https.HttpsError(
            'failed-precondition',
            'Stripe is not configured.',
        );
    }
    return key;
}

export const createCheckoutSession = functions
    .runWith({ secrets: STRIPE_SECRET })
    .https.onCall(async (_data, context) => {
        const uid = await requireGuardedCaller(context, {
            unauthenticatedMessage: 'User must be logged in to start checkout.',
            rateLimitPolicy: CHECKOUT_SESSION_RATE_LIMIT,
        });
        return handleCreateCheckoutSession(
            uid,
            createFirestoreBillingRepository(),
            createStripeClient(readStripeSecretKey()),
            readCheckoutConfig(),
        );
    });

export const createPortalSession = functions
    .runWith({ secrets: STRIPE_SECRET })
    .https.onCall(async (_data, context) => {
        const uid = await requireGuardedCaller(context, {
            unauthenticatedMessage: 'User must be logged in to manage billing.',
            rateLimitPolicy: PORTAL_SESSION_RATE_LIMIT,
        });
        return handleCreatePortalSession(
            uid,
            createFirestoreBillingRepository(),
            createStripeClient(readStripeSecretKey()),
            readPortalConfig(),
        );
    });
