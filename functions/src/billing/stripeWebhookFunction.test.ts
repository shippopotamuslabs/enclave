import { expect } from 'chai';
import 'mocha';
import Stripe from 'stripe';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import {
    BillingRepository,
    createStripeClient,
    InMemoryBillingRepository,
    StoredStripeEntitlement,
    StripeEntitlementWrite,
} from './billing';
import {
    runStripeWebhookRequest,
    stripeWebhook,
    stripeWebhookOptions,
    StripeWebhookDeps,
    stripeWebhookSecretKey,
    stripeWebhookSigningSecret,
} from './stripeWebhookFunction';

const NOW_MS = 1_700_000_000_000;
const PERIOD_END_SEC = 1_800_000_000;
const TEST_WEBHOOK_SECRET = 'whsec_test_slice6';
const TEST_STRIPE_SECRET_KEY = 'sk_test_slice6';

class WriteCountingRepository implements BillingRepository {
    readonly inner = new InMemoryBillingRepository();
    writes = 0;

    async writeStripeEntitlement(uid: string, doc: StripeEntitlementWrite): Promise<void> {
        this.writes += 1;
        return this.inner.writeStripeEntitlement(uid, doc);
    }

    async writeStripeCustomerMapping(
        customerId: string,
        uid: string,
        nowMs: number,
    ): Promise<void> {
        this.writes += 1;
        return this.inner.writeStripeCustomerMapping(customerId, uid, nowMs);
    }

    async findUidByCustomerId(customerId: string): Promise<string | undefined> {
        return this.inner.findUidByCustomerId(customerId);
    }

    async getStripeEntitlement(uid: string): Promise<StoredStripeEntitlement | undefined> {
        return this.inner.getStripeEntitlement(uid);
    }

    async deleteCustomerMappingsByUid(uid: string): Promise<void> {
        this.writes += 1;
        return this.inner.deleteCustomerMappingsByUid(uid);
    }

    async markAccountDeleted(uid: string, nowMs: number): Promise<void> {
        this.writes += 1;
        return this.inner.markAccountDeleted(uid, nowMs);
    }

    async isAccountDeleted(uid: string): Promise<boolean> {
        return this.inner.isAccountDeleted(uid);
    }
}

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
            stripeWebhookSecretKey,
            stripeWebhookSigningSecret,
        ]);
        expect((stripeWebhookSecretKey as unknown as { name: string }).name).to.equal(
            'STRIPE_SECRET_KEY',
        );
        expect((stripeWebhookSigningSecret as unknown as { name: string }).name).to.equal(
            'STRIPE_WEBHOOK_SECRET',
        );
        expect(stripeWebhook).to.be.a('function');
    });

    it('returns 400 with zero writes for a missing stripe-signature header', async () => {
        const repo = new WriteCountingRepository();

        const res = await runStripeWebhookRequest(
            { headers: {}, rawBody: Buffer.from(subscriptionUpdatedPayload()) },
            makeDeps(repo),
        );

        expect(res.status).to.equal(400);
        expect(res.body).to.equal('invalid-signature');
        expect(repo.writes).to.equal(0);
    });

    it('returns 400 with zero writes for an invalid stripe-signature header', async () => {
        const repo = new WriteCountingRepository();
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
        const repo = new WriteCountingRepository();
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
        expect(repo.inner.entitlements.get('alice')).to.include({
            active: true,
            stripeCustomerId: 'cus_123',
            stripeSubscriptionId: 'sub_123',
        });
        expect(repo.inner.mappings.get('cus_123')).to.deep.equal({
            uid: 'alice',
            updatedAt: NOW_MS,
        });
        expect(repo.writes).to.equal(2);
    });
});
