import { defineSecret } from 'firebase-functions/params';

export const stripeSecretKey = defineSecret('STRIPE_SECRET_KEY');
export const stripeWebhookSigningSecret = defineSecret('STRIPE_WEBHOOK_SECRET');
