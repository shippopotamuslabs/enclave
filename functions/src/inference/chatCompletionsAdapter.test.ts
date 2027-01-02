import { expect } from 'chai';
import 'mocha';
import {
    buildChatCompletionsBody,
    createChatCompletionsAdapter,
    GatewayUpstreamAttempt,
    GatewayUpstreamHttpError,
} from './chatCompletionsAdapter';
import { normalizeUpstreamUsage } from './adapterShared';

const CHAT_USAGE_KEYS = {
    input: ['prompt_tokens', 'input_tokens'],
    output: ['completion_tokens', 'output_tokens'],
    reasoningDetails: ['completion_tokens_details', 'output_tokens_details'],
};
import { parseEnclaveTurnRequestOrThrow, toServerTurnRequest } from './gatewayBoundary';
import { jsonResponse, sseResponse } from './httpTestFakes';

function attempt(response: Response): GatewayUpstreamAttempt {
    return { response, redact: (text) => text };
}

describe('ChatCompletions adapter body (ENC-1500)', () => {
    it('builds system, volatile, parts, tools, sampling, and routing', () => {
        const boundary = parseEnclaveTurnRequestOrThrow({
            model: 'gpt-5',
            systemPrompt: 'Be helpful.',
            volatileContext: 'Today is Tuesday.',
            messages: [
                { role: 'user', content: 'earlier' },
                {
                    role: 'assistant',
                    content: 'checking',
                    reasoningContent: 'hidden reasoning',
                    toolCalls: [{ id: 'call-1', name: 'web_search', arguments: '{"q":"cats"}' }],
                },
                { role: 'tool', toolCallId: 'call-1', content: '{"results":[]}' },
                {
                    role: 'user',
                    parts: [
                        { type: 'text', text: 'What is this?' },
                        { type: 'image', url: 'https://example.com/cat.png' },
                        { type: 'image', data: 'aGVsbG8=', mimeType: 'image/jpeg' },
                    ],
                },
            ],
            tools: [
                { name: 'z_tool', parameters: { type: 'object' } },
                { name: 'web_search', description: 'Search.', parameters: { type: 'object' } },
            ],
            toolChoice: { type: 'function', name: 'web_search' },
            temperature: 0.7,
            topP: 0.9,
            topK: 40,
            maxTokens: 2048,
            reasoningEffort: 'high',
            includeReasoningContent: true,
            openRouterRouting: { order: ['openai'], allowFallbacks: false, dataCollection: 'deny', sort: 'price' },
            stream: true,
        });
        const body = buildChatCompletionsBody(toServerTurnRequest(boundary), {
            includeProviderRouting: true,
            endpointKind: 'openrouter',
        });
        const messages = body.messages as Record<string, unknown>[];
        expect(messages[0]).to.deep.equal({ role: 'system', content: 'Be helpful.' });
        expect(messages[2]).to.deep.include({ role: 'assistant', reasoning_content: 'hidden reasoning' });
        expect(messages[3]).to.deep.equal({
            role: 'tool',
            tool_call_id: 'call-1',
            content: '{"results":[]}',
        });
        const lastUserContent = messages[4].content as Record<string, unknown>[];
        expect(lastUserContent[0]).to.deep.equal({ type: 'text', text: 'Today is Tuesday.' });
        expect(lastUserContent[1]).to.deep.equal({ type: 'text', text: 'What is this?' });
        expect(lastUserContent[2]).to.deep.equal({
            type: 'image_url',
            image_url: { url: 'https://example.com/cat.png' },
        });
        expect(lastUserContent[3]).to.deep.equal({
            type: 'image_url',
            image_url: { url: 'data:image/jpeg;base64,aGVsbG8=' },
        });
        const tools = body.tools as { function: { name: string } }[];
        expect(tools.map((tool) => tool.function.name)).to.deep.equal(['web_search', 'z_tool']);
        expect(body.tool_choice).to.deep.equal({
            type: 'function',
            function: { name: 'web_search' },
        });
        expect(body).to.deep.include({
            temperature: 0.7,
            top_p: 0.9,
            top_k: 40,
            max_tokens: 2048,
            reasoning_effort: 'high',
            stream: true,
        });
        expect(body.provider).to.deep.equal({
            order: ['openai'],
            allow_fallbacks: false,
            data_collection: 'deny',
            sort: 'price',
        });
        expect(body.stream_options).to.deep.equal({ include_usage: true });
    });

    it('prepends volatile text to a string user message and gates reasoning replay', () => {
        const noReasoning = toServerTurnRequest(
            parseEnclaveTurnRequestOrThrow({
                model: 'gpt-5',
                volatileContext: '  volatile note  ',
                messages: [
                    { role: 'assistant', content: 'x', reasoningContent: 'secret chain' },
                    { role: 'user', content: 'live question' },
                ],
            }),
        );
        const body = buildChatCompletionsBody(noReasoning);
        const messages = body.messages as Record<string, unknown>[];
        expect(messages[0]).to.not.have.property('reasoning_content');
        expect(messages[1].content).to.equal('volatile note\n\nlive question');
        expect(body).to.not.have.property('reasoning_effort');
    });

    it('emits top_k only for openrouter endpoints', () => {
        const request = toServerTurnRequest(
            parseEnclaveTurnRequestOrThrow({
                model: 'gpt-5',
                messages: [{ role: 'user', content: 'hi' }],
                topK: 40,
            }),
        );
        expect(buildChatCompletionsBody(request)).to.not.have.property('top_k');
        expect(
            buildChatCompletionsBody(request, { endpointKind: 'canonical' }),
        ).to.not.have.property('top_k');
        expect(
            buildChatCompletionsBody(request, { endpointKind: 'openrouter' }).top_k,
        ).to.equal(40);
    });

    it('omits tool_choice when no tools are declared', () => {
        const request = toServerTurnRequest(
            parseEnclaveTurnRequestOrThrow({
                model: 'gpt-5',
                messages: [{ role: 'user', content: 'hi' }],
                toolChoice: 'auto',
            }),
        );
        expect(buildChatCompletionsBody(request, { endpointKind: 'openrouter' })).to.not.have.property(
            'tool_choice',
        );
    });

    it('omits reasoning_effort none', () => {
        const request = toServerTurnRequest(
            parseEnclaveTurnRequestOrThrow({
                model: 'gpt-5',
                messages: [{ role: 'user', content: 'hi' }],
                reasoningEffort: 'none',
            }),
        );
        expect(buildChatCompletionsBody(request)).to.not.have.property('reasoning_effort');
    });
});

describe('ChatCompletions adapter stream (ENC-1500)', () => {
    function serverRequest() {
        return toServerTurnRequest(
            parseEnclaveTurnRequestOrThrow({
                model: 'gpt-5',
                messages: [{ role: 'user', content: 'hi' }],
                stream: true,
            }),
        );
    }

    it('normalizes finish reasons', async () => {
        const cases: [string, string][] = [
            ['stop', 'stop'],
            ['tool_calls', 'tool_use'],
            ['length', 'max_tokens'],
            ['content_filter', 'other'],
        ];
        for (const [raw, expected] of cases) {
            const adapter = createChatCompletionsAdapter({
                callUpstream: async () => attempt(sseResponse([
                        { choices: [{ delta: { content: 'x' }, finish_reason: raw }] },
                        '[DONE]',
                    ])),
                inStreamErrorCode: 'byok_upstream_error',
            });
            const events: unknown[] = [];
            for await (const event of adapter.streamTurn(serverRequest())) {
                events.push(event);
            }
            expect(events.at(-1)).to.deep.include({ type: 'done', finishReason: expected });
        }
    });

    it('normalizes usage including cached and reasoning tokens', async () => {
        const adapter = createChatCompletionsAdapter({
            callUpstream: async () => attempt(sseResponse([
                    {
                        choices: [{ delta: { reasoning: 'hmm' } }],
                        usage: {
                            prompt_tokens: 10,
                            completion_tokens: 5,
                            prompt_tokens_details: { cached_tokens: 3 },
                            completion_tokens_details: { reasoning_tokens: 2 },
                            cost: 0.002,
                        },
                    },
                    '[DONE]',
                ])),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = [];
        for await (const event of adapter.streamTurn(serverRequest())) {
            events.push(event);
        }
        expect(events[0]).to.deep.equal({ type: 'thinking_delta', text: 'hmm' });
        expect(events[1]).to.deep.equal({
            type: 'usage',
            usage: { inputTokens: 10, outputTokens: 5, cachedTokens: 3, reasoningTokens: 2, costUsd: 0.002 },
        });
    });

    it('throws GatewayUpstreamHttpError on a non-2xx response', async () => {
        const adapter = createChatCompletionsAdapter({
            callUpstream: async () => attempt(jsonResponse(502, { error: { message: 'no' } })),
            inStreamErrorCode: 'byok_upstream_error',
        });
        let caught: unknown;
        try {
            for await (const _event of adapter.streamTurn(serverRequest())) {
            }
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(GatewayUpstreamHttpError);
        expect((caught as GatewayUpstreamHttpError).response.status).to.equal(502);
    });

    it('yields a terminal error event for an in-stream error chunk', async () => {
        const adapter = createChatCompletionsAdapter({
            callUpstream: async () => attempt(sseResponse([
                    { choices: [{ delta: { content: 'before' } }] },
                    { error: { message: 'provider blew up' } },
                    '[DONE]',
                ])),
            inStreamErrorCode: 'provided_upstream_error',
        });
        const events = [];
        for await (const event of adapter.streamTurn(serverRequest())) {
            events.push(event);
        }
        expect(events.at(-1)).to.deep.equal({
            type: 'error',
            code: 'provided_upstream_error',
            message: 'provider blew up',
        });
    });
});

describe('ChatCompletions adapter truncated streams (ENC-1500 chomp)', () => {
    function serverRequest() {
        return toServerTurnRequest(
            parseEnclaveTurnRequestOrThrow({
                model: 'gpt-5',
                messages: [{ role: 'user', content: 'hi' }],
                stream: true,
            }),
        );
    }

    async function collect(adapter: ReturnType<typeof createChatCompletionsAdapter>) {
        const events: unknown[] = [];
        for await (const event of adapter.streamTurn(serverRequest())) {
            events.push(event);
        }
        return events;
    }

    it('yields a terminal error instead of done when the stream just ends', async () => {
        const adapter = createChatCompletionsAdapter({
            callUpstream: async () =>
                attempt(sseResponse([{ choices: [{ delta: { content: 'partial' } }] }])),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events).to.deep.equal([
            { type: 'text_delta', text: 'partial' },
            { type: 'error', code: 'byok_upstream_error', message: 'Upstream provider error.' },
        ]);
    });

    it('yields a terminal error for a body-less upstream response', async () => {
        const adapter = createChatCompletionsAdapter({
            callUpstream: async () =>
                attempt(new Response(null, { status: 200 })),
            inStreamErrorCode: 'provided_upstream_error',
        });
        const events = await collect(adapter);
        expect(events).to.deep.equal([
            { type: 'error', code: 'provided_upstream_error', message: 'Upstream provider error.' },
        ]);
    });

    it('emits nothing extra for lines after the first error chunk', async () => {
        const raw =
            'data: {"error":{"message":"first failure"}}\n\n' +
            'data: {"choices":[{"delta":{"content":"late"}}]}\n\n' +
            'data: {"error":{"message":"second failure"}}\n\n';
        const adapter = createChatCompletionsAdapter({
            callUpstream: async () =>
                attempt(
                    new Response(raw, {
                        status: 200,
                        headers: { 'Content-Type': 'text/event-stream' },
                    }),
                ),
            inStreamErrorCode: 'provided_upstream_error',
        });
        const events = await collect(adapter);
        expect(events).to.deep.equal([
            { type: 'error', code: 'provided_upstream_error', message: 'first failure' },
        ]);
    });

    it('does not treat an empty finish_reason as terminal', async () => {
        const truncated = createChatCompletionsAdapter({
            callUpstream: async () =>
                attempt(sseResponse([{ choices: [{ delta: { content: 'x' }, finish_reason: '' }] }])),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const truncatedEvents = await collect(truncated);
        expect(truncatedEvents.at(-1)).to.deep.include({ type: 'error' });

        const completed = createChatCompletionsAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        { choices: [{ delta: { content: 'x' }, finish_reason: '' }] },
                        { choices: [{ delta: {}, finish_reason: 'stop' }] },
                        '[DONE]',
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const completedEvents = await collect(completed);
        expect(completedEvents.at(-1)).to.deep.include({ type: 'done', finishReason: 'stop' });
    });

    it('keeps missing usage counts undefined and ignores empty usage chunks', async () => {
        expect(normalizeUpstreamUsage({ prompt_tokens: 10 }, CHAT_USAGE_KEYS)).to.deep.equal({ inputTokens: 10 });
        expect(normalizeUpstreamUsage({ completion_tokens: 5 }, CHAT_USAGE_KEYS)).to.deep.equal({ outputTokens: 5 });
        expect(normalizeUpstreamUsage({}, CHAT_USAGE_KEYS)).to.equal(undefined);
        expect(normalizeUpstreamUsage({ prompt_tokens: '10' }, CHAT_USAGE_KEYS)).to.equal(undefined);

        const adapter = createChatCompletionsAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        {
                            choices: [{ delta: { content: 'x' }, finish_reason: 'stop' }],
                            usage: { prompt_tokens: 10, completion_tokens: 5 },
                        },
                        { choices: [], usage: {} },
                        '[DONE]',
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events.find((event) => (event as { type: string }).type === 'usage')).to.deep.equal({
            type: 'usage',
            usage: { inputTokens: 10, outputTokens: 5 },
        });
    });

    it('routes index-less tool deltas by id across all tracked calls and ignores negative indexes', async () => {
        const adapter = createChatCompletionsAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        {
                            choices: [{
                                delta: {
                                    tool_calls: [
                                        { index: 0, id: 'call-1', function: { name: 'a_tool', arguments: '1' } },
                                        { index: 1, id: 'call-2', function: { name: 'b_tool', arguments: '2' } },
                                    ],
                                },
                            }],
                        },
                        {
                            choices: [{
                                delta: {
                                    tool_calls: [
                                        { id: 'call-1', function: { arguments: '3' } },
                                        { index: -1, id: 'call-2', function: { arguments: '4' } },
                                    ],
                                },
                            }],
                        },
                        { choices: [{ delta: {}, finish_reason: 'tool_calls' }] },
                        '[DONE]',
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        const deltas = events.filter(
            (event) => (event as { type: string }).type === 'tool_call_delta',
        ) as { index: number }[];
        expect(deltas.map((delta) => delta.index)).to.deep.equal([0, 1, 0, 1]);
        const calls = events.filter((event) => (event as { type: string }).type === 'tool_call');
        expect(calls).to.deep.equal([
            { type: 'tool_call', id: 'call-1', name: 'a_tool', arguments: '13' },
            { type: 'tool_call', id: 'call-2', name: 'b_tool', arguments: '24' },
        ]);
    });

    it('strips the provider routing block unless explicitly included', () => {
        const request = toServerTurnRequest(
            parseEnclaveTurnRequestOrThrow({
                model: 'gpt-5',
                messages: [{ role: 'user', content: 'hi' }],
                openRouterRouting: { order: ['openai'], dataCollection: 'deny' },
            }),
        );
        expect(buildChatCompletionsBody(request)).to.not.have.property('provider');
        expect(
            buildChatCompletionsBody(request, { includeProviderRouting: true }).provider,
        ).to.deep.equal({ order: ['openai'], data_collection: 'deny' });
    });
});
