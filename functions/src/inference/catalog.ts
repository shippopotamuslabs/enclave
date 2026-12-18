// Seeded from https://openrouter.ai/api/v1/models (fetched 2026-12-18).
// Pricing converted from USD-per-token to USD-per-million (x1e6);
// contextLength/maxOutputTokens/capabilities taken from the live payload.

export interface CatalogModel {
    modelId: string;
    upstreamId: string;
    displayName: string;
    enabled: boolean;
    contextLength: number;
    maxOutputTokens: number;
    capabilities: {
        vision: boolean;
        reasoning: boolean;
        tools: boolean;
    };
    pricing: {
        promptUsdPerMillion: number;
        completionUsdPerMillion: number;
    };
}

export const INFERENCE_CATALOG: Readonly<Record<string, CatalogModel>> = {
    'google/gemini-3-flash-preview': {
        modelId: 'google/gemini-3-flash-preview',
        upstreamId: 'google/gemini-3-flash-preview',
        displayName: 'Google: Gemini 3 Flash Preview',
        enabled: true,
        contextLength: 1048576,
        maxOutputTokens: 65536,
        capabilities: { vision: true, reasoning: true, tools: true },
        pricing: { promptUsdPerMillion: 0.5, completionUsdPerMillion: 3.0 },
    },
    'google/gemini-3.1-pro-preview': {
        modelId: 'google/gemini-3.1-pro-preview',
        upstreamId: 'google/gemini-3.1-pro-preview',
        displayName: 'Google: Gemini 3.1 Pro Preview',
        enabled: true,
        contextLength: 1048576,
        maxOutputTokens: 65536,
        capabilities: { vision: true, reasoning: true, tools: true },
        pricing: { promptUsdPerMillion: 2.0, completionUsdPerMillion: 12.0 },
    },
    'anthropic/claude-sonnet-4.5': {
        modelId: 'anthropic/claude-sonnet-4.5',
        upstreamId: 'anthropic/claude-sonnet-4.5',
        displayName: 'Anthropic: Claude Sonnet 4.5',
        enabled: true,
        contextLength: 1000000,
        maxOutputTokens: 64000,
        capabilities: { vision: true, reasoning: true, tools: true },
        pricing: { promptUsdPerMillion: 3.0, completionUsdPerMillion: 15.0 },
    },
    'openai/gpt-5': {
        modelId: 'openai/gpt-5',
        upstreamId: 'openai/gpt-5',
        displayName: 'OpenAI: GPT-5',
        enabled: true,
        contextLength: 400000,
        maxOutputTokens: 128000,
        capabilities: { vision: true, reasoning: true, tools: true },
        pricing: { promptUsdPerMillion: 1.25, completionUsdPerMillion: 10.0 },
    },
    'deepseek/deepseek-chat-v3.1': {
        modelId: 'deepseek/deepseek-chat-v3.1',
        upstreamId: 'deepseek/deepseek-chat-v3.1',
        displayName: 'DeepSeek: DeepSeek V3.1',
        enabled: true,
        contextLength: 163840,
        maxOutputTokens: 147456,
        capabilities: { vision: false, reasoning: true, tools: true },
        pricing: { promptUsdPerMillion: 0.25, completionUsdPerMillion: 0.95 },
    },
    'x-ai/grok-4.20': {
        modelId: 'x-ai/grok-4.20',
        upstreamId: 'x-ai/grok-4.20',
        displayName: 'SpaceXSI: Grok 4.20',
        enabled: true,
        contextLength: 2000000,
        maxOutputTokens: 1800000,
        capabilities: { vision: true, reasoning: true, tools: true },
        pricing: { promptUsdPerMillion: 1.25, completionUsdPerMillion: 2.5 },
    },
};

export function resolveCatalogModel(modelId: string): CatalogModel | undefined {
    const model = INFERENCE_CATALOG[modelId];
    return model && model.enabled ? model : undefined;
}
