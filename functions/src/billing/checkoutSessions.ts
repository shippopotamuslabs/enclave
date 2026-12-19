import { defineSecret } from 'firebase-functions/params';
import { CallableRequest, HttpsError, onCall } from 'firebase-functions/v2/https';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import {
    CHECKOUT_SESSION_RATE_LIMIT,
    PORTAL_SESSION_RATE_LIMIT,
    requireGuardedCallerV2,
} from '../security/callableGuard';
import {
    BillingRepository,
    CheckoutConfig,
    createFirestoreBillingRepository,
    createStripeClient,
    DEFAULT_CHECKOUT_CANCEL_URL,
    DEFAULT_CHECKOUT_SUCCESS_URL,
    DEFAULT_SUBSCRIBE_URL,
    handleCreateCheckoutSession,
    handleCreatePortalSession,
    PortalConfig,
    StripeClient,
} from './billing';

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

function requireStripeSecretKeyValue(raw: string): string {
    if (!raw) {
        throw new HttpsError(
            'failed-precondition',
            'Stripe is not configured.',
        );
    }
    return raw;
}

export const stripeSecretKey = defineSecret('STRIPE_SECRET_KEY');

export const checkoutSessionsCallOptions = {
    region: 'us-central1',
    serviceAccount: CORE_FUNCTIONS_SERVICE_ACCOUNT,
    secrets: [stripeSecretKey],
};

export interface CreateCheckoutSessionCallableDeps {
    repository: BillingRepository;
    createStripeClient: (secretKey: string) => StripeClient;
    stripeSecretKey: string;
    checkoutConfig: CheckoutConfig;
}

export interface CreatePortalSessionCallableDeps {
    repository: BillingRepository;
    createStripeClient: (secretKey: string) => StripeClient;
    stripeSecretKey: string;
    portalConfig: PortalConfig;
}

function defaultCreateCheckoutSessionCallableDeps(): CreateCheckoutSessionCallableDeps {
    return {
        repository: createFirestoreBillingRepository(),
        createStripeClient,
        stripeSecretKey: stripeSecretKey.value(),
        checkoutConfig: readCheckoutConfig(),
    };
}

function defaultCreatePortalSessionCallableDeps(): CreatePortalSessionCallableDeps {
    return {
        repository: createFirestoreBillingRepository(),
        createStripeClient,
        stripeSecretKey: stripeSecretKey.value(),
        portalConfig: readPortalConfig(),
    };
}

export async function runCreateCheckoutSession(
    req: CallableRequest<unknown>,
    deps: CreateCheckoutSessionCallableDeps,
): Promise<{ url: string }> {
    const uid = await requireGuardedCallerV2(req, {
        unauthenticatedMessage: 'User must be logged in to start checkout.',
        rateLimitPolicy: CHECKOUT_SESSION_RATE_LIMIT,
    });
    const secretKey = requireStripeSecretKeyValue(deps.stripeSecretKey);
    return handleCreateCheckoutSession(
        uid,
        deps.repository,
        deps.createStripeClient(secretKey),
        deps.checkoutConfig,
    );
}

export async function runCreatePortalSession(
    req: CallableRequest<unknown>,
    deps: CreatePortalSessionCallableDeps,
): Promise<{ url: string }> {
    const uid = await requireGuardedCallerV2(req, {
        unauthenticatedMessage: 'User must be logged in to manage billing.',
        rateLimitPolicy: PORTAL_SESSION_RATE_LIMIT,
    });
    const secretKey = requireStripeSecretKeyValue(deps.stripeSecretKey);
    return handleCreatePortalSession(
        uid,
        deps.repository,
        deps.createStripeClient(secretKey),
        deps.portalConfig,
    );
}

export const createCheckoutSession = onCall<unknown>(
    checkoutSessionsCallOptions,
    (req) => runCreateCheckoutSession(req, defaultCreateCheckoutSessionCallableDeps()),
);

export const createPortalSession = onCall<unknown>(
    checkoutSessionsCallOptions,
    (req) => runCreatePortalSession(req, defaultCreatePortalSessionCallableDeps()),
);
