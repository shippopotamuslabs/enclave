import { expect } from 'chai';
import 'mocha';
import {
    BillingEvent,
    BillingRepository,
    CheckoutSessionCreateParams,
    CheckoutSessionObject,
    entitlementFieldsFor,
    handleCreateCheckoutSession,
    handleCreatePortalSession,
    handleStripeWebhookEvent,
    InMemoryBillingRepository,
    StripeClient,
    SubscriptionObject,
    subscriptionPriceId,
    verifyAndHandleWebhook,
} from './billing';
import { isEntitledFromDocs } from '../entitlement/assertEntitled';

const NOW_MS = 1_700_000_000_000;
const PERIOD_END_SEC = 1_800_000_000;

class FakeStripeClient implements StripeClient {
    constructCalls: Array<{ signature: string }> = [];
    nextEvent?: BillingEvent;
    signatureValid = true;
    subscriptionsById = new Map<string, SubscriptionObject>();
    checkoutParams: CheckoutSessionCreateParams[] = [];
    checkoutUrl: string | null = 'https://checkout.stripe.test/session-1';
    portalParams: Array<{ customer: string; return_url: string }> = [];
    portalUrl: string | null = 'https://billing.stripe.test/portal-1';

    constructEvent(payload: string | Buffer, signature: string, secret: string): BillingEvent {
        this.constructCalls.push({ signature });
        void payload;
        void secret;
        if (!this.signatureValid) {
            throw new Error('Invalid signature');
        }
        if (!this.nextEvent) {
            throw new Error('No event staged');
        }
        return this.nextEvent;
    }

    subscriptions = {
        retrieve: async (id: string): Promise<SubscriptionObject> => {
            const sub = this.subscriptionsById.get(id);
            if (!sub) {
                throw new Error(`Unknown subscription ${id}`);
            }
            return sub;
        },
    };

    checkout = {
        sessions: {
            create: async (
                params: CheckoutSessionCreateParams,
            ): Promise<{ url: string | null }> => {
                this.checkoutParams.push(params);
                return { url: this.checkoutUrl };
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
                return { url: this.portalUrl };
            },
        },
    };
}

function checkoutCompletedEvent(session: CheckoutSessionObject): BillingEvent {
    return { type: 'checkout.session.completed', data: { object: session } };
}

function subscriptionEvent(type: string, sub: SubscriptionObject): BillingEvent {
    return { type, data: { object: sub } };
}

function liveSubscription(overrides: Partial<SubscriptionObject> = {}): SubscriptionObject {
    return {
        id: 'sub_123',
        customer: 'cus_123',
        status: 'active',
        metadata: { uid: 'alice' },
        current_period_end: PERIOD_END_SEC,
        ...overrides,
    };
}

describe('verifyAndHandleWebhook signature verification', () => {
    it('rejects a bad signature with 400 and zero repo writes', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();
        stripe.signatureValid = false;

        const result = await verifyAndHandleWebhook(Buffer.from('raw-body'), 'bad-sig', 'secret', {
            repo,
            stripe,
            nowMs: NOW_MS,
        });

        expect(result.httpStatus).to.equal(400);
        expect(result.outcome).to.equal('invalid-signature');
        expect(repo.entitlements.size).to.equal(0);
        expect(repo.mappings.size).to.equal(0);
    });

    it('rejects a missing signature with 400 and zero repo writes', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();

        const result = await verifyAndHandleWebhook(Buffer.from('raw-body'), undefined, 'secret', {
            repo,
            stripe,
            nowMs: NOW_MS,
        });

        expect(result.httpStatus).to.equal(400);
        expect(repo.entitlements.size).to.equal(0);
        expect(stripe.constructCalls).to.have.length(0);
    });
});

describe('handleStripeWebhookEvent checkout.session.completed', () => {
    it('writes the exact stripe doc shape plus the customer mapping', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();
        stripe.subscriptionsById.set('sub_123', liveSubscription());

        const result = await handleStripeWebhookEvent(
            checkoutCompletedEvent({
                client_reference_id: 'alice',
                subscription: 'sub_123',
                customer: 'cus_123',
            }),
            repo,
            stripe,
            NOW_MS,
        );

        expect(result).to.deep.equal({ httpStatus: 200, outcome: 'applied' });
        expect(repo.entitlements.get('alice')).to.deep.equal({
            active: true,
            expiryTimeMillis: PERIOD_END_SEC * 1000,
            stripeCustomerId: 'cus_123',
            stripeSubscriptionId: 'sub_123',
            planKey: 'standard',
            updatedAt: NOW_MS,
        });
        expect(repo.mappings.get('cus_123')).to.deep.equal({ uid: 'alice', updatedAt: NOW_MS });
    });

    it('handles an expanded subscription object on the session', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();
        stripe.subscriptionsById.set('sub_123', liveSubscription());

        const result = await handleStripeWebhookEvent(
            checkoutCompletedEvent({ client_reference_id: 'alice', subscription: { id: 'sub_123' } }),
            repo,
            stripe,
            NOW_MS,
        );

        expect(result.outcome).to.equal('applied');
        expect(repo.entitlements.get('alice')).to.include({ stripeSubscriptionId: 'sub_123' });
    });

    it('derives expiry from subscription items when the top-level period end is absent', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();
        stripe.subscriptionsById.set(
            'sub_123',
            liveSubscription({
                current_period_end: null,
                items: { data: [{ current_period_end: 10 }, { current_period_end: 42 }] },
            }),
        );

        await handleStripeWebhookEvent(
            checkoutCompletedEvent({ client_reference_id: 'alice', subscription: 'sub_123' }),
            repo,
            stripe,
            NOW_MS,
        );

        expect(repo.entitlements.get('alice')).to.include({ expiryTimeMillis: 42 * 1000 });
    });

    it('writes nothing when client_reference_id is missing', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();

        const result = await handleStripeWebhookEvent(
            checkoutCompletedEvent({ subscription: 'sub_123' }),
            repo,
            stripe,
            NOW_MS,
        );

        expect(result).to.deep.equal({ httpStatus: 200, outcome: 'unresolvable' });
        expect(repo.entitlements.size).to.equal(0);
        expect(repo.mappings.size).to.equal(0);
    });

    it('converges on duplicate delivery of the same event', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();
        stripe.subscriptionsById.set('sub_123', liveSubscription());
        const event = checkoutCompletedEvent({
            client_reference_id: 'alice',
            subscription: 'sub_123',
            customer: 'cus_123',
        });

        await handleStripeWebhookEvent(event, repo, stripe, NOW_MS);
        const afterFirst = {
            entitlements: [...repo.entitlements.entries()],
            mappings: [...repo.mappings.entries()],
        };
        await handleStripeWebhookEvent(event, repo, stripe, NOW_MS);

        expect([...repo.entitlements.entries()]).to.deep.equal(afterFirst.entitlements);
        expect([...repo.mappings.entries()]).to.deep.equal(afterFirst.mappings);
    });

    it('produces an entitlement doc that passes isEntitledFromDocs', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();
        stripe.subscriptionsById.set('sub_123', liveSubscription());

        await handleStripeWebhookEvent(
            checkoutCompletedEvent({ client_reference_id: 'alice', subscription: 'sub_123' }),
            repo,
            stripe,
            NOW_MS,
        );

        const doc = repo.entitlements.get('alice');
        expect(isEntitledFromDocs({ stripe: doc }, NOW_MS)).to.equal(true);
    });

    it('writes active:false for an incomplete subscription on checkout', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();
        stripe.subscriptionsById.set('sub_123', liveSubscription({ status: 'incomplete' }));

        const result = await handleStripeWebhookEvent(
            checkoutCompletedEvent({ client_reference_id: 'alice', subscription: 'sub_123' }),
            repo,
            stripe,
            NOW_MS,
        );

        expect(result).to.deep.equal({ httpStatus: 200, outcome: 'applied' });
        expect(repo.entitlements.get('alice')).to.include({ active: false });
        expect(isEntitledFromDocs({ stripe: repo.entitlements.get('alice') }, NOW_MS)).to.equal(
            false,
        );
    });

    it('writes active:false for an unpaid subscription on checkout', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();
        stripe.subscriptionsById.set('sub_123', liveSubscription({ status: 'unpaid' }));

        const result = await handleStripeWebhookEvent(
            checkoutCompletedEvent({ client_reference_id: 'alice', subscription: 'sub_123' }),
            repo,
            stripe,
            NOW_MS,
        );

        expect(result).to.deep.equal({ httpStatus: 200, outcome: 'applied' });
        expect(repo.entitlements.get('alice')).to.include({ active: false });
    });

    it('writes active:false with no expiry when an active subscription has no period end', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();
        stripe.subscriptionsById.set(
            'sub_123',
            liveSubscription({ current_period_end: null, items: { data: [] } }),
        );

        const result = await handleStripeWebhookEvent(
            checkoutCompletedEvent({ client_reference_id: 'alice', subscription: 'sub_123' }),
            repo,
            stripe,
            NOW_MS,
        );

        expect(result).to.deep.equal({ httpStatus: 200, outcome: 'applied' });
        expect(repo.entitlements.get('alice')).to.deep.equal({
            active: false,
            stripeCustomerId: 'cus_123',
            stripeSubscriptionId: 'sub_123',
            planKey: 'standard',
            updatedAt: NOW_MS,
        });
        expect(repo.entitlements.get('alice')).to.not.have.property('expiryTimeMillis');
    });

    it('writes active:false when checkout payment_status is unpaid', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();
        stripe.subscriptionsById.set('sub_123', liveSubscription());

        const result = await handleStripeWebhookEvent(
            checkoutCompletedEvent({
                client_reference_id: 'alice',
                subscription: 'sub_123',
                payment_status: 'unpaid',
            }),
            repo,
            stripe,
            NOW_MS,
        );

        expect(result).to.deep.equal({ httpStatus: 200, outcome: 'applied' });
        expect(repo.entitlements.get('alice')).to.include({ active: false });
    });

    it('writes active:true with expiry for a trialing subscription on checkout', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();
        stripe.subscriptionsById.set('sub_123', liveSubscription({ status: 'trialing' }));

        const result = await handleStripeWebhookEvent(
            checkoutCompletedEvent({
                client_reference_id: 'alice',
                subscription: 'sub_123',
                payment_status: 'no_payment_required',
            }),
            repo,
            stripe,
            NOW_MS,
        );

        expect(result).to.deep.equal({ httpStatus: 200, outcome: 'applied' });
        expect(repo.entitlements.get('alice')).to.include({
            active: true,
            expiryTimeMillis: PERIOD_END_SEC * 1000,
        });
    });

    it('writes active:true with expiry for a past_due subscription on checkout', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();
        stripe.subscriptionsById.set('sub_123', liveSubscription({ status: 'past_due' }));

        const result = await handleStripeWebhookEvent(
            checkoutCompletedEvent({ client_reference_id: 'alice', subscription: 'sub_123' }),
            repo,
            stripe,
            NOW_MS,
        );

        expect(result).to.deep.equal({ httpStatus: 200, outcome: 'applied' });
        expect(repo.entitlements.get('alice')).to.include({
            active: true,
            expiryTimeMillis: PERIOD_END_SEC * 1000,
        });
    });
});

describe('handleStripeWebhookEvent subscription lifecycle', () => {
    it('keeps past_due subscriptions active', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();

        const result = await handleStripeWebhookEvent(
            subscriptionEvent(
                'customer.subscription.updated',
                liveSubscription({ status: 'past_due' }),
            ),
            repo,
            stripe,
            NOW_MS,
        );

        expect(result.outcome).to.equal('applied');
        expect(repo.entitlements.get('alice')).to.include({
            active: true,
            expiryTimeMillis: PERIOD_END_SEC * 1000,
        });
    });

    it('drops subscription events for a deleted account instead of recreating its entitlement doc (ENC-1043)', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();
        await repo.markAccountDeleted('alice', NOW_MS);

        const result = await handleStripeWebhookEvent(
            subscriptionEvent(
                'customer.subscription.updated',
                liveSubscription({ status: 'active' }),
            ),
            repo,
            stripe,
            NOW_MS,
        );

        expect(result.outcome).to.equal('unresolvable');
        expect(repo.entitlements.has('alice')).to.equal(false);
        expect(repo.mappings.size).to.equal(0);
    });

    it('deleteCustomerMappingsByUid removes only that user\u2019s mappings (ENC-1043)', async () => {
        const repo = new InMemoryBillingRepository();
        await repo.writeStripeCustomerMapping('cus_alice', 'alice', NOW_MS);
        await repo.writeStripeCustomerMapping('cus_bob', 'bob', NOW_MS);

        await repo.deleteCustomerMappingsByUid('alice');

        expect(await repo.findUidByCustomerId('cus_alice')).to.equal(undefined);
        expect(await repo.findUidByCustomerId('cus_bob')).to.equal('bob');
    });

    it('marks trialing subscriptions active', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();

        await handleStripeWebhookEvent(
            subscriptionEvent(
                'customer.subscription.updated',
                liveSubscription({ status: 'trialing' }),
            ),
            repo,
            stripe,
            NOW_MS,
        );

        expect(repo.entitlements.get('alice')).to.include({ active: true });
    });

    it('marks canceled subscriptions inactive', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();

        await handleStripeWebhookEvent(
            subscriptionEvent(
                'customer.subscription.updated',
                liveSubscription({ status: 'canceled' }),
            ),
            repo,
            stripe,
            NOW_MS,
        );

        expect(repo.entitlements.get('alice')).to.include({ active: false });
    });

    it('marks incomplete subscriptions inactive on subscription.updated', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();

        const result = await handleStripeWebhookEvent(
            subscriptionEvent(
                'customer.subscription.updated',
                liveSubscription({ status: 'incomplete' }),
            ),
            repo,
            stripe,
            NOW_MS,
        );

        expect(result).to.deep.equal({ httpStatus: 200, outcome: 'applied' });
        expect(repo.entitlements.get('alice')).to.include({ active: false });
    });

    it('marks active subscriptions with no period end inactive on subscription.updated', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();

        const result = await handleStripeWebhookEvent(
            subscriptionEvent(
                'customer.subscription.updated',
                liveSubscription({ current_period_end: null, items: undefined }),
            ),
            repo,
            stripe,
            NOW_MS,
        );

        expect(result).to.deep.equal({ httpStatus: 200, outcome: 'applied' });
        expect(repo.entitlements.get('alice')).to.deep.equal({
            active: false,
            stripeCustomerId: 'cus_123',
            stripeSubscriptionId: 'sub_123',
            planKey: 'standard',
            updatedAt: NOW_MS,
        });
        expect(repo.entitlements.get('alice')).to.not.have.property('expiryTimeMillis');
    });

    it('marks deleted subscriptions inactive while keeping ids and prior expiry', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();
        stripe.subscriptionsById.set('sub_123', liveSubscription());
        await handleStripeWebhookEvent(
            checkoutCompletedEvent({ client_reference_id: 'alice', subscription: 'sub_123' }),
            repo,
            stripe,
            NOW_MS,
        );

        const result = await handleStripeWebhookEvent(
            subscriptionEvent('customer.subscription.deleted', liveSubscription()),
            repo,
            stripe,
            NOW_MS + 1000,
        );

        expect(result.outcome).to.equal('applied');
        expect(repo.entitlements.get('alice')).to.deep.equal({
            active: false,
            expiryTimeMillis: PERIOD_END_SEC * 1000,
            stripeCustomerId: 'cus_123',
            stripeSubscriptionId: 'sub_123',
            updatedAt: NOW_MS + 1000,
        });
    });

    it('resolves uid via the customer mapping when metadata is absent', async () => {
        const repo = new InMemoryBillingRepository();
        await repo.writeStripeCustomerMapping('cus_123', 'alice', NOW_MS);
        const stripe = new FakeStripeClient();

        const result = await handleStripeWebhookEvent(
            subscriptionEvent(
                'customer.subscription.updated',
                liveSubscription({ metadata: null }),
            ),
            repo,
            stripe,
            NOW_MS,
        );

        expect(result.outcome).to.equal('applied');
        expect(repo.entitlements.get('alice')).to.include({ active: true });
    });

    it('writes nothing when uid is unresolvable', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();

        const result = await handleStripeWebhookEvent(
            subscriptionEvent(
                'customer.subscription.updated',
                liveSubscription({ metadata: null, customer: 'cus_unknown' }),
            ),
            repo,
            stripe,
            NOW_MS,
        );

        expect(result).to.deep.equal({ httpStatus: 200, outcome: 'unresolvable' });
        expect(repo.entitlements.size).to.equal(0);
        expect(repo.mappings.size).to.equal(0);
    });
});

describe('handleStripeWebhookEvent non-write events', () => {
    it('logs invoice.payment_failed with no writes', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();

        const result = await handleStripeWebhookEvent(
            { type: 'invoice.payment_failed', data: { object: { id: 'in_1' } } },
            repo,
            stripe,
            NOW_MS,
        );

        expect(result).to.deep.equal({ httpStatus: 200, outcome: 'noop' });
        expect(repo.entitlements.size).to.equal(0);
        expect(repo.mappings.size).to.equal(0);
    });

    it('ignores unknown event types with 200 and no writes', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();

        const result = await handleStripeWebhookEvent(
            { type: 'charge.refunded', data: { object: {} } },
            repo,
            stripe,
            NOW_MS,
        );

        expect(result).to.deep.equal({ httpStatus: 200, outcome: 'noop' });
        expect(repo.entitlements.size).to.equal(0);
    });
});

describe('handleCreateCheckoutSession', () => {
    const config = {
        priceId: 'price_123',
        successUrl: 'https://example.test/success',
        cancelUrl: 'https://example.test/cancel',
    };

    it('passes price, client_reference_id, and uid metadata on session and subscription', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();

        const result = await handleCreateCheckoutSession('alice', repo, stripe, config);

        expect(result).to.deep.equal({ url: 'https://checkout.stripe.test/session-1' });
        expect(stripe.checkoutParams).to.have.length(1);
        expect(stripe.checkoutParams[0]).to.deep.equal({
            mode: 'subscription',
            client_reference_id: 'alice',
            line_items: [{ price: 'price_123', quantity: 1 }],
            metadata: { uid: 'alice' },
            subscription_data: { metadata: { uid: 'alice' } },
            success_url: 'https://example.test/success',
            cancel_url: 'https://example.test/cancel',
        });
    });

    it('reuses the stored stripe customer when present', async () => {
        const repo: BillingRepository = new InMemoryBillingRepository();
        await repo.writeStripeEntitlement('alice', {
            active: true,
            stripeCustomerId: 'cus_123',
            stripeSubscriptionId: 'sub_123',
            updatedAt: NOW_MS,
        });
        const stripe = new FakeStripeClient();

        await handleCreateCheckoutSession('alice', repo, stripe, config);

        expect(stripe.checkoutParams[0].customer).to.equal('cus_123');
    });

    it('fails failed-precondition when the price id is missing', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();

        try {
            await handleCreateCheckoutSession('alice', repo, stripe, { ...config, priceId: '' });
            expect.fail('Should have thrown');
        } catch (e: unknown) {
            const error = e as { code?: string };
            expect(error.code).to.equal('failed-precondition');
        }
        expect(stripe.checkoutParams).to.have.length(0);
    });
});

describe('handleCreatePortalSession', () => {
    const config = { returnUrl: 'https://example.test/subscribe' };

    it('fails failed-precondition when no stripe customer exists', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();

        try {
            await handleCreatePortalSession('alice', repo, stripe, config);
            expect.fail('Should have thrown');
        } catch (e: unknown) {
            const error = e as { code?: string; message?: string };
            expect(error.code).to.equal('failed-precondition');
            expect(error.message).to.include('No Stripe customer for this account.');
        }
        expect(stripe.portalParams).to.have.length(0);
    });

    it('creates a portal session for the stored customer', async () => {
        const repo: BillingRepository = new InMemoryBillingRepository();
        await repo.writeStripeEntitlement('alice', {
            active: true,
            stripeCustomerId: 'cus_123',
            stripeSubscriptionId: 'sub_123',
            updatedAt: NOW_MS,
        });
        const stripe = new FakeStripeClient();

        const result = await handleCreatePortalSession('alice', repo, stripe, config);

        expect(result).to.deep.equal({ url: 'https://billing.stripe.test/portal-1' });
        expect(stripe.portalParams).to.deep.equal([
            { customer: 'cus_123', return_url: 'https://example.test/subscribe' },
        ]);
    });
});

describe('entitlementFieldsFor plan identity', () => {
    it('records stripePriceId and standard planKey when items carry a price id', () => {
        const sub = liveSubscription({
            items: { data: [{ current_period_end: PERIOD_END_SEC, price: { id: 'price_123' } }] },
        });

        const write = entitlementFieldsFor(sub, 'cus_123', NOW_MS);

        expect(subscriptionPriceId(sub)).to.equal('price_123');
        expect(write).to.include({ stripePriceId: 'price_123', planKey: 'standard' });
    });

    it('records an unknown price id with the standard planKey fallback', () => {
        const sub = liveSubscription({
            items: { data: [{ price: { id: 'price_unknown' } }] },
        });

        const write = entitlementFieldsFor(sub, 'cus_123', NOW_MS);

        expect(write).to.include({ stripePriceId: 'price_unknown', planKey: 'standard' });
    });

    it('omits stripePriceId but records the standard planKey when no items or price are present', () => {
        const write = entitlementFieldsFor(liveSubscription(), 'cus_123', NOW_MS);

        expect(write).to.not.have.property('stripePriceId');
        expect(write.planKey).to.equal('standard');
    });

    it('records price identity regardless of active', () => {
        const sub = liveSubscription({
            status: 'canceled',
            items: { data: [{ price: { id: 'price_123' } }] },
        });

        const write = entitlementFieldsFor(sub, 'cus_123', NOW_MS);

        expect(write).to.include({
            active: false,
            stripePriceId: 'price_123',
            planKey: 'standard',
        });
    });

    it('picks the price from the item with the maximum period end', () => {
        const sub = liveSubscription({
            items: {
                data: [
                    { current_period_end: 10, price: { id: 'price_early' } },
                    { current_period_end: 42, price: { id: 'price_late' } },
                ],
            },
        });

        expect(subscriptionPriceId(sub)).to.equal('price_late');
        expect(entitlementFieldsFor(sub, 'cus_123', NOW_MS).stripePriceId).to.equal('price_late');
    });

    it('falls back to a later priced item when the first item has no price', () => {
        const sub = liveSubscription({
            items: {
                data: [{ current_period_end: 10 }, { price: { id: 'price_second' } }],
            },
        });

        expect(subscriptionPriceId(sub)).to.equal('price_second');
        expect(entitlementFieldsFor(sub, 'cus_123', NOW_MS).stripePriceId).to.equal('price_second');
    });

    it('clears a stored stripePriceId when a price-less write follows a priced write', async () => {
        const repo = new InMemoryBillingRepository();
        const priced = liveSubscription({
            items: { data: [{ current_period_end: PERIOD_END_SEC, price: { id: 'price_123' } }] },
        });

        await repo.writeStripeEntitlement('alice', entitlementFieldsFor(priced, 'cus_123', NOW_MS));
        expect(repo.entitlements.get('alice')).to.include({
            stripePriceId: 'price_123',
            planKey: 'standard',
        });

        await repo.writeStripeEntitlement(
            'alice',
            entitlementFieldsFor(liveSubscription(), 'cus_123', NOW_MS + 1000),
        );

        const stored = repo.entitlements.get('alice');
        expect(stored).to.not.have.property('stripePriceId');
        expect(stored?.planKey).to.equal('standard');
    });

    it('clears stripePriceId and planKey when a subscription is deleted after a priced write', async () => {
        const repo = new InMemoryBillingRepository();
        const stripe = new FakeStripeClient();
        stripe.subscriptionsById.set(
            'sub_123',
            liveSubscription({
                items: { data: [{ current_period_end: PERIOD_END_SEC, price: { id: 'price_123' } }] },
            }),
        );
        await handleStripeWebhookEvent(
            checkoutCompletedEvent({ client_reference_id: 'alice', subscription: 'sub_123' }),
            repo,
            stripe,
            NOW_MS,
        );
        expect(repo.entitlements.get('alice')).to.include({
            stripePriceId: 'price_123',
            planKey: 'standard',
        });

        const result = await handleStripeWebhookEvent(
            subscriptionEvent('customer.subscription.deleted', liveSubscription()),
            repo,
            stripe,
            NOW_MS + 1000,
        );

        expect(result.outcome).to.equal('applied');
        const stored = repo.entitlements.get('alice');
        expect(stored).to.not.have.property('stripePriceId');
        expect(stored).to.not.have.property('planKey');
    });
});
