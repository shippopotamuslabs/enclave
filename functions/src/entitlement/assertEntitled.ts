import * as admin from 'firebase-admin';
import * as functions from 'firebase-functions/v1';
import { ENTITLEMENT_REQUIRED_MESSAGE } from '../security/httpProxyGuard';

export { ENTITLEMENT_REQUIRED_MESSAGE };

export const STRIPE_ENTITLEMENT_DOC_ID = 'stripe';
export const OVERRIDE_ENTITLEMENT_DOC_ID = 'override';
export const ENTITLEMENT_REQUIRED_CODE = 'entitlement_required';

export function createEntitlementRequiredError(): functions.https.HttpsError {
    return new functions.https.HttpsError('permission-denied', ENTITLEMENT_REQUIRED_MESSAGE, {
        code: ENTITLEMENT_REQUIRED_CODE,
    });
}

export function entitlementDocPath(uid: string, docId: string): string {
    return `users/${uid}/entitlement/${docId}`;
}

export interface StripeEntitlementDoc {
    active?: unknown;
    expiryTimeMillis?: unknown;
    stripeCustomerId?: unknown;
    stripeSubscriptionId?: unknown;
    stripePriceId?: unknown;
    planKey?: unknown;
    updatedAt?: unknown;
}

export interface OverrideEntitlementDoc {
    freeAccess?: unknown;
}

export interface EntitlementDocs {
    stripe?: StripeEntitlementDoc | undefined;
    override?: OverrideEntitlementDoc | undefined;
}

export type EntitlementSource = 'override' | 'stripe' | 'none';

export interface EntitlementVerdict {
    entitled: boolean;
    expiryTimeMillis: number | null;
    planKey: string | null;
    source: EntitlementSource;
}

const NOT_ENTITLED_VERDICT: EntitlementVerdict = Object.freeze({
    entitled: false,
    expiryTimeMillis: null,
    planKey: null,
    source: 'none',
});

/** Single server-side mapping shared by `checkEntitlement` and `isEntitledFromDocs`. */
export function resolveEntitlementVerdict(docs: EntitlementDocs, nowMs: number): EntitlementVerdict {
    if (docs.override?.freeAccess === true) {
        return {
            entitled: true,
            expiryTimeMillis: null,
            planKey: 'freeAccess',
            source: 'override',
        };
    }
    const stripe = docs.stripe;
    if (!stripe || stripe.active !== true) {
        return NOT_ENTITLED_VERDICT;
    }
    const planKey =
        typeof stripe.planKey === 'string' && stripe.planKey.length > 0 ? stripe.planKey : null;
    const expiry = stripe.expiryTimeMillis;
    if (expiry === undefined) {
        return { entitled: true, expiryTimeMillis: null, planKey, source: 'stripe' };
    }
    if (typeof expiry === 'number' && Number.isFinite(expiry) && expiry > nowMs) {
        return { entitled: true, expiryTimeMillis: expiry, planKey, source: 'stripe' };
    }
    return NOT_ENTITLED_VERDICT;
}

export function isEntitledFromDocs(docs: EntitlementDocs, nowMs: number): boolean {
    return resolveEntitlementVerdict(docs, nowMs).entitled;
}

export type EntitlementDocGetter = (
    uid: string,
    docId: string,
) => Promise<StripeEntitlementDoc | OverrideEntitlementDoc | undefined>;

async function defaultEntitlementDocGetter(
    uid: string,
    docId: string,
): Promise<StripeEntitlementDoc | OverrideEntitlementDoc | undefined> {
    const snapshot = await admin.firestore().doc(entitlementDocPath(uid, docId)).get();
    return snapshot.data() as StripeEntitlementDoc | OverrideEntitlementDoc | undefined;
}

let entitlementFirestoreGetter: EntitlementDocGetter = defaultEntitlementDocGetter;

export function setEntitlementFirestoreGetter(getter: EntitlementDocGetter): void {
    entitlementFirestoreGetter = getter;
}

export function resetEntitlementFirestoreGetter(): void {
    entitlementFirestoreGetter = defaultEntitlementDocGetter;
}

export async function getEntitlementDocs(uid: string): Promise<EntitlementDocs> {
    const [stripe, override] = await Promise.all([
        entitlementFirestoreGetter(uid, STRIPE_ENTITLEMENT_DOC_ID),
        entitlementFirestoreGetter(uid, OVERRIDE_ENTITLEMENT_DOC_ID),
    ]);
    return {
        stripe: stripe as StripeEntitlementDoc | undefined,
        override: override as OverrideEntitlementDoc | undefined,
    };
}

export async function isUserEntitled(uid: string, nowMs: number = Date.now()): Promise<boolean> {
    return isEntitledFromDocs(await getEntitlementDocs(uid), nowMs);
}

export async function assertUserEntitled(
    uid: string,
    nowMs: number = Date.now(),
): Promise<void> {
    if (!(await isUserEntitled(uid, nowMs))) {
        throw createEntitlementRequiredError();
    }
}

export async function isOverrideEntitled(
    uid: string,
    // Accepted for call-site symmetry with isUserEntitled; the override doc
    // carries no expiry, so the timestamp is intentionally unused.
    nowMs: number = Date.now(),
): Promise<boolean> {
    void nowMs;
    const override = (await entitlementFirestoreGetter(
        uid,
        OVERRIDE_ENTITLEMENT_DOC_ID,
    )) as OverrideEntitlementDoc | undefined;
    return override?.freeAccess === true;
}

export async function assertOverrideEntitled(
    uid: string,
    nowMs: number = Date.now(),
): Promise<void> {
    if (!(await isOverrideEntitled(uid, nowMs))) {
        throw createEntitlementRequiredError();
    }
}
