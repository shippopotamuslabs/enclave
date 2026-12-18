import { logger } from 'firebase-functions';
import { InferenceUsageEvent } from './inferenceProxyContract';

export function defaultOnUsage(event: InferenceUsageEvent): void {
    const fields: Record<string, unknown> = {
        uid: event.uid,
        model: event.model,
        latencyMs: event.latencyMs,
        outcome: event.outcome,
    };
    if (event.usage) {
        if (typeof event.usage.prompt_tokens === 'number') {
            fields.promptTokens = event.usage.prompt_tokens;
        }
        if (typeof event.usage.completion_tokens === 'number') {
            fields.completionTokens = event.usage.completion_tokens;
        }
        if (typeof event.usage.total_tokens === 'number') {
            fields.totalTokens = event.usage.total_tokens;
        }
        if (typeof event.usage.cost === 'number') {
            fields.cost = event.usage.cost;
        }
    }
    logger.info('inference proxy: usage', fields);
}
