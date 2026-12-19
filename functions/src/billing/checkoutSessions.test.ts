import { expect } from 'chai';
import 'mocha';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import {
    InMemoryCallableRateLimiter,
    resetCallableRateLimiterFactory,
    setCallableRateLimiterFactory,
} from '../security/callableGuard';
import { expectHttpsError, makeCallableRequest } from '../sharedChatTestHelpers';
import {
    BillingEvent,
    CheckoutSessionCreateParams,
    InMemoryBillingRepository,
    StripeClient,
    SubscriptionObject,
} from './billing';
import {
    checkoutSessionsCallOptions,
    CreateCheckoutSessionCallableDeps,
    CreatePortalSessionCallableDeps,
    createCheckoutSession,
    createPortalSession,
    runCreateCheckoutSession,
    runCreatePortalSession,
} from './checkoutSessions';
import { stripeSecretKey } from './stripeSecrets';

const FAKE_SECRET = 'sk_test_fake_secret_value';
const CHECKOUT_URL = 'https://checkout.stripe.test/session-1';
const PORTAL_URL = 'https://billing.stripe.test/portal-1';

class FakeStripeClient implements StripeClient {
    checkoutParams: CheckoutSessionCreateParams[] = [];
    portalParams: Array<{ customer: string; return_url: string }> = [];

    constructEvent(): BillingEvent {
        throw new Error('not used by checkout/portal callables');
    }

    subscriptions = {
        retrieve: async (_id: string): Promise<SubscriptionObject> => {
            throw new Error('not used by checkout/portal callables');
        },
    };

    checkout = {
        sessions: {
            create: async (
                params: CheckoutSessionCreateParams,
            ): Promise<{ url: string | null }> => {
                this.checkoutParams.push(params);
                return { url: CHECKOUT_URL };
            },
        },
    };

    billingPortal = {
        sessions: {
            create: async (params: {
                customer: string;
                return_url: string;
            }): Promise<{ url: string | null }> => {
                this.portalParams.push(params);
                return { url: PORTAL_URL };
            },
        },
    };
}

function makeCheckoutDeps(
    overrides: Partial<CreateCheckoutSessionCallableDeps> = {},
): {
    deps: CreateCheckoutSessionCallableDeps;
    stripe: FakeStripeClient;
    factoryKeys: string[];
} {
    const stripe = new FakeStripeClient();
    const factoryKeys: string[] = [];
    const deps: CreateCheckoutSessionCallableDeps = {
        repository: new InMemoryBillingRepository(),
        createStripeClient: (secretKey: string) => {
            factoryKeys.push(secretKey);
            return stripe;
        },
        stripeSecretKey: FAKE_SECRET,
        checkoutConfig: {
            priceId: 'price_123',
            successUrl: 'https://example.test/success',
            cancelUrl: 'https://example.test/cancel',
        },
        ...overrides,
    };
    return { deps, stripe, factoryKeys };
}

function makePortalDeps(
    overrides: Partial<CreatePortalSessionCallableDeps> = {},
): {
    deps: CreatePortalSessionCallableDeps;
    stripe: FakeStripeClient;
    factoryKeys: string[];
    repository: InMemoryBillingRepository;
} {
    const stripe = new FakeStripeClient();
    const factoryKeys: string[] = [];
    const repository = new InMemoryBillingRepository();
    const deps: CreatePortalSessionCallableDeps = {
        repository,
        createStripeClient: (secretKey: string) => {
            factoryKeys.push(secretKey);
            return stripe;
        },
        stripeSecretKey: FAKE_SECRET,
        portalConfig: { returnUrl: 'https://example.test/subscribe' },
        ...overrides,
    };
    return { deps, stripe, factoryKeys, repository };
}

describe('checkoutSessions callable boundary (Gen 2, ENC-1036 slice 4)', () => {
    beforeEach(() => {
        const limiter = new InMemoryCallableRateLimiter();
        setCallableRateLimiterFactory(() => limiter);
    });

    afterEach(() => {
        resetCallableRateLimiterFactory();
    });

    it('pins the core service account, region, and STRIPE_SECRET_KEY secret in the callable options', () => {
        expect(CORE_FUNCTIONS_SERVICE_ACCOUNT).to.equal(
            'enclave-functions-core@enclave-497101.iam.gserviceaccount.com',
        );
        expect(checkoutSessionsCallOptions.serviceAccount).to.equal(
            CORE_FUNCTIONS_SERVICE_ACCOUNT,
        );
        expect(checkoutSessionsCallOptions.region).to.equal('us-central1');
        expect(checkoutSessionsCallOptions.secrets).to.deep.equal([stripeSecretKey]);
        expect((stripeSecretKey as unknown as { name: string }).name).to.equal(
            'STRIPE_SECRET_KEY',
        );
        expect(createCheckoutSession).to.be.a('function');
        expect(createPortalSession).to.be.a('function');
    });

    it('checkout rejects unauthenticated callers and never builds a Stripe client', async () => {
        const { deps, stripe, factoryKeys } = makeCheckoutDeps();
        await expectHttpsError(
            () => runCreateCheckoutSession(makeCallableRequest<unknown>(null, {}), deps),
            'unauthenticated',
            'User must be logged in to start checkout.',
        );
        expect(factoryKeys).to.have.length(0);
        expect(stripe.checkoutParams).to.have.length(0);
    });

    it('portal rejects unauthenticated callers and never builds a Stripe client', async () => {
        const { deps, stripe, factoryKeys } = makePortalDeps();
        await expectHttpsError(
            () => runCreatePortalSession(makeCallableRequest<unknown>(null, {}), deps),
            'unauthenticated',
            'User must be logged in to manage billing.',
        );
        expect(factoryKeys).to.have.length(0);
        expect(stripe.portalParams).to.have.length(0);
    });

    it('checkout creates a session for the authenticated caller uid with fakes', async () => {
        const { deps, stripe, factoryKeys } = makeCheckoutDeps();
        const result = await runCreateCheckoutSession(
            makeCallableRequest<unknown>('alice', {}),
            deps,
        );
        expect(result).to.deep.equal({ url: CHECKOUT_URL });
        expect(factoryKeys).to.deep.equal([FAKE_SECRET]);
        expect(stripe.checkoutParams).to.have.length(1);
        expect(stripe.checkoutParams[0].client_reference_id).to.equal('alice');
        expect(stripe.checkoutParams[0].line_items).to.deep.equal([
            { price: 'price_123', quantity: 1 },
        ]);
    });

    it('portal creates a session for the stored customer with fakes', async () => {
        const { deps, stripe, factoryKeys, repository } = makePortalDeps();
        await repository.writeStripeEntitlement('alice', {
            active: true,
            stripeCustomerId: 'cus_123',
            stripeSubscriptionId: 'sub_123',
            updatedAt: 1_700_000_000_000,
        });
        const result = await runCreatePortalSession(
            makeCallableRequest<unknown>('alice', {}),
            deps,
        );
        expect(result).to.deep.equal({ url: PORTAL_URL });
        expect(factoryKeys).to.deep.equal([FAKE_SECRET]);
        expect(stripe.portalParams).to.deep.equal([
            { customer: 'cus_123', return_url: 'https://example.test/subscribe' },
        ]);
    });

    it('checkout fails failed-precondition on an empty secret with no Stripe call', async () => {
        const { deps, stripe, factoryKeys } = makeCheckoutDeps({ stripeSecretKey: '' });
        await expectHttpsError(
            () => runCreateCheckoutSession(makeCallableRequest<unknown>('alice', {}), deps),
            'failed-precondition',
            'Stripe is not configured.',
        );
        expect(factoryKeys).to.have.length(0);
        expect(stripe.checkoutParams).to.have.length(0);
    });

    it('portal fails failed-precondition on an empty secret with no Stripe call', async () => {
        const { deps, stripe, factoryKeys } = makePortalDeps({ stripeSecretKey: '' });
        await expectHttpsError(
            () => runCreatePortalSession(makeCallableRequest<unknown>('alice', {}), deps),
            'failed-precondition',
            'Stripe is not configured.',
        );
        expect(factoryKeys).to.have.length(0);
        expect(stripe.portalParams).to.have.length(0);
    });
});
