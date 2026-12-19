import { expect } from 'chai';
import 'mocha';
import Stripe from 'stripe';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import { BillingRepository, createStripeClient, InMemoryBillingRepository } from './billing';
import { stripeSecretKey, stripeWebhookSigningSecret } from './stripeSecrets';
import {
    runStripeWebhookRequest,
    stripeWebhook,
    stripeWebhookOptions,
    StripeWebhookDeps,
} from './stripeWebhookFunction';

const NOW_MS = 1_700_000_000_000;
const PERIOD_END_SEC = 1_800_000_000;
const TEST_WEBHOOK_SECRET = 'whsec_test_slice6';
const TEST_STRIPE_SECRET_KEY = 'sk_test_slice6';

function makeDeps(repo: BillingRepository): StripeWebhookDeps {
    return {
        repo,
        createStripeClient,
        stripeSecretKey: TEST_STRIPE_SECRET_KEY,
        webhookSecret: TEST_WEBHOOK_SECRET,
        nowMs: NOW_MS,
    };
}

function subscriptionUpdatedPayload(): string {
    return JSON.stringify({
        id: 'evt_slice6',
        type: 'customer.subscription.updated',
        data: {
            object: {
                id: 'sub_123',
                customer: 'cus_123',
                status: 'active',
                metadata: { uid: 'alice' },
                current_period_end: PERIOD_END_SEC,
            },
        },
    });
}

describe('stripeWebhookFunction wrapper (Gen 2, ENC-1036 slice 6)', () => {
    it('pins the core service account, region, public invoker, and both secrets in the options', () => {
        expect(CORE_FUNCTIONS_SERVICE_ACCOUNT).to.equal(
            'enclave-functions-core@enclave-497101.iam.gserviceaccount.com',
        );
        expect(stripeWebhookOptions.serviceAccount).to.equal(CORE_FUNCTIONS_SERVICE_ACCOUNT);
        expect(stripeWebhookOptions.region).to.equal('us-central1');
        expect(stripeWebhookOptions.invoker).to.equal('public');
        expect(stripeWebhookOptions.secrets).to.deep.equal([
            stripeSecretKey,
            stripeWebhookSigningSecret,
        ]);
        expect((stripeSecretKey as unknown as { name: string }).name).to.equal(
            'STRIPE_SECRET_KEY',
        );
        expect((stripeWebhookSigningSecret as unknown as { name: string }).name).to.equal(
            'STRIPE_WEBHOOK_SECRET',
        );
        expect(stripeWebhook).to.be.a('function');
    });

    it('returns 400 with zero writes for a missing stripe-signature header', async () => {
        const repo = new InMemoryBillingRepository();

        const res = await runStripeWebhookRequest(
            { headers: {}, rawBody: Buffer.from(subscriptionUpdatedPayload()) },
            makeDeps(repo),
        );

        expect(res.status).to.equal(400);
        expect(res.body).to.equal('invalid-signature');
        expect(repo.writes).to.equal(0);
    });

    it('returns 400 with zero writes for an invalid stripe-signature header', async () => {
        const repo = new InMemoryBillingRepository();
        const payload = subscriptionUpdatedPayload();
        const header = new Stripe(TEST_STRIPE_SECRET_KEY).webhooks.generateTestHeaderString({
            payload,
            secret: 'whsec_wrong_secret',
        });

        const res = await runStripeWebhookRequest(
            { headers: { 'stripe-signature': header }, rawBody: Buffer.from(payload) },
            makeDeps(repo),
        );

        expect(res.status).to.equal(400);
        expect(res.body).to.equal('invalid-signature');
        expect(repo.writes).to.equal(0);
    });

    it('verifies a valid signed payload against rawBody and reaches the handler', async () => {
        const repo = new InMemoryBillingRepository();
        const payload = subscriptionUpdatedPayload();
        const header = new Stripe(TEST_STRIPE_SECRET_KEY).webhooks.generateTestHeaderString({
            payload,
            secret: TEST_WEBHOOK_SECRET,
        });

        const res = await runStripeWebhookRequest(
            { headers: { 'stripe-signature': header }, rawBody: Buffer.from(payload) },
            makeDeps(repo),
        );

        expect(res.status).to.equal(200);
        expect(res.body).to.equal('applied');
        expect(repo.entitlements.get('alice')).to.include({
            active: true,
            stripeCustomerId: 'cus_123',
            stripeSubscriptionId: 'sub_123',
        });
        expect(repo.mappings.get('cus_123')).to.deep.equal({
            uid: 'alice',
            updatedAt: NOW_MS,
        });
        expect(repo.writes).to.equal(2);
    });
});
